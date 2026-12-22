from __future__ import annotations

import asyncio
import contextlib
import logging
import time
from collections.abc import Callable
from dataclasses import dataclass
from typing import Any

from app.core.db import db
from app.services import (
    archive_answers as answers,
    archive_retrieval as retrieval,
    paid_ai_allowance,
    transcript_pipeline as pipeline,
    transcript_store,
)
from app.transcription.contract import ApiKey
from app.transcription.transcript import archive, gemini
from app.transcription.transcript.errors import PipelineRefused

logger = logging.getLogger(__name__)

KIND_ARCHIVE_ASK = "ARCHIVE_ASK"
ATTEMPTS_MAX = 3
STALE_RUN_SECONDS = 20 * 60
IDLE_SECONDS = 5.0
RECOVER_EVERY_SECONDS = 60.0
SECTION_QUESTION = "What did people say about {title}?"


class ArchiveRefused(Exception):
    def __init__(
        self, code: str, message: str, status: int, *, retry_after: int | None = None
    ) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.status = status
        self.retry_after = retry_after


@dataclass(frozen=True)
class Focus:
    section_id: str | None = None
    text: str | None = None
    preferred: tuple[str, ...] = ()


@dataclass
class Composed:
    gathered: retrieval.Gathered
    plan: archive.Plan
    result: archive.ArchiveResult


def _refused(exc: PipelineRefused) -> ArchiveRefused:
    return ArchiveRefused(exc.code, exc.message, exc.status)


async def _keys() -> list[ApiKey]:
    try:
        return await pipeline.spend_gate()
    except PipelineRefused as exc:
        raise _refused(exc) from None


async def _take(viewer: Any) -> None:
    try:
        await paid_ai_allowance.take(paid_ai_allowance.TRANSCRIPT, getattr(viewer, "id", None))
    except paid_ai_allowance.AllowanceSpent as exc:
        raise ArchiveRefused(
            "RATE_LIMITED", exc.message, 429, retry_after=exc.retry_after
        ) from None


async def _refund(viewer: Any) -> None:
    await paid_ai_allowance.refund(paid_ai_allowance.TRANSCRIPT, getattr(viewer, "id", None))


def _scope(scope: retrieval.Scope) -> retrieval.Scope:
    try:
        return retrieval.checked(scope)
    except retrieval.UnknownScope:
        raise ArchiveRefused("VALIDATION_FAILED", "Choose what to ask about.", 422) from None


async def _label(scope: retrieval.Scope) -> str:
    try:
        return await retrieval.scope_label(scope)
    except retrieval.UnknownScope:
        raise ArchiveRefused("NOT_FOUND", "Not found", 404) from None


async def _section(section_id: str, prompt: str | None) -> tuple[str, Focus]:
    try:
        title, text, targeted = await retrieval.section_focus(section_id)
    except retrieval.UnknownScope:
        raise ArchiveRefused("NOT_FOUND", "Not found", 404) from None
    question = archive.clean_question(prompt or "") or SECTION_QUESTION.format(
        title=title or "this section"
    )
    return question, Focus(section_id, f"{question} {text}", tuple(targeted))


async def gather(
    viewer: Any, scope: retrieval.Scope, question: str, focus: Focus
) -> tuple[retrieval.Gathered, archive.Plan]:
    gathered = await retrieval.gather(
        scope, focus.text or question, viewer, preferred=list(focus.preferred)
    )
    return gathered, archive.pack(gathered.passages)


async def answer(
    question: str, plan: archive.Plan, *, keys: list[ApiKey], post: Callable[..., Any] | None = None
) -> archive.ArchiveResult:
    if not plan.batches:
        return archive.ArchiveResult(False, archive.NOT_COVERED)
    try:
        return await asyncio.to_thread(archive.answer, question, plan, keys=keys, post=post)
    except gemini.GeminiError as exc:
        raise ArchiveRefused("AI_UNAVAILABLE", str(exc), 503) from None


async def compose(
    viewer: Any,
    scope: retrieval.Scope,
    question: str,
    *,
    keys: list[ApiKey],
    focus: Focus | None = None,
    post: Callable[..., Any] | None = None,
) -> Composed:
    gathered, plan = await gather(viewer, _scope(scope), question, focus or Focus())
    return Composed(gathered, plan, await answer(question, plan, keys=keys, post=post))


async def _record(result: archive.ArchiveResult) -> None:
    if not result.calls:
        return
    await transcript_store.record_spend(
        media_id=None,
        kind=KIND_ARCHIVE_ASK,
        model=result.model,
        key_ref=None,
        input_tokens=result.input_tokens,
        output_tokens=result.output_tokens,
        cost_usd=result.cost_usd,
    )
    await pipeline.check_budget()


async def _settle(
    viewer: Any,
    row: Any,
    question: str,
    gathered: retrieval.Gathered,
    plan: archive.Plan,
    keys: list[ApiKey],
) -> Any:
    try:
        result = await answer(question, plan, keys=keys)
    except ArchiveRefused:
        await _refund(viewer)
        await answers.remove(row.id)
        raise
    if not result.calls:
        await _refund(viewer)
    await _record(result)
    return await answers.finish(row.id, gathered, plan, result)


async def _start(viewer: Any, scope: retrieval.Scope) -> tuple[retrieval.Scope, str, list[ApiKey]]:
    scope = _scope(scope)
    label = await _label(scope)
    keys = await _keys()
    await _take(viewer)
    return scope, label, keys


async def _prepare(
    viewer: Any, scope: retrieval.Scope, label: str, question: str, focus: Focus, *, queue: bool
) -> tuple[Any, retrieval.Gathered, archive.Plan]:
    try:
        gathered, plan = await gather(viewer, scope, question, focus)
        status = answers.QUEUED if queue and len(plan.batches) > 1 else answers.RUNNING
        row = await answers.create(
            asker=viewer,
            scope=scope,
            label=label,
            question=question,
            section_id=focus.section_id,
            status=status,
        )
    except BaseException:
        await _refund(viewer)
        raise
    return row, gathered, plan


async def ask(
    viewer: Any, scope: retrieval.Scope, question: str, *, focus: Focus | None = None
) -> tuple[int, dict[str, Any]]:
    focus = focus or Focus()
    question = archive.clean_question(question)
    scope, label, keys = await _start(viewer, scope)
    row, gathered, plan = await _prepare(viewer, scope, label, question, focus, queue=True)
    if row.status == answers.QUEUED:
        return 202, await answers.view_of(row, viewer)
    done = await _settle(viewer, row, question, gathered, plan, keys)
    return 200, await answers.view_of(done, viewer)


async def ask_section(
    viewer: Any,
    *,
    workshop_id: str,
    section_id: str,
    prompt: str | None,
    workshop_kind: str = retrieval.WORKSHOP,
) -> tuple[int, dict[str, Any]]:
    question, focus = await _section(section_id, prompt)
    return await ask(viewer, retrieval.Scope(workshop_kind, workshop_id), question, focus=focus)


async def synthesise_section(
    *,
    viewer: Any,
    workshop_id: str,
    section_id: str,
    prompt: str | None = None,
    workshop_kind: str = retrieval.WORKSHOP,
) -> dict[str, Any]:
    question, focus = await _section(section_id, prompt)
    scope, label, keys = await _start(viewer, retrieval.Scope(workshop_kind, workshop_id))
    row, gathered, plan = await _prepare(viewer, scope, label, question, focus, queue=False)
    done = await _settle(viewer, row, question, gathered, plan, keys)
    return await answers.view_of(done, viewer)


_CLAIM_SQL = (
    'UPDATE "ArchiveAnswer" SET "status" = \'RUNNING\', "startedAt" = now(), "attempts" = "attempts" + 1, '
    '"updatedAt" = now() WHERE "id" = (SELECT "id" FROM "ArchiveAnswer" WHERE "status" = \'QUEUED\' '
    'ORDER BY "createdAt" FOR UPDATE SKIP LOCKED LIMIT 1) RETURNING "id"'
)
_RECOVER_SQL = (
    'UPDATE "ArchiveAnswer" SET "status" = CASE WHEN "attempts" >= $1 THEN \'FAILED\' ELSE \'QUEUED\' END, '
    '"error" = CASE WHEN "attempts" >= $1 THEN $2 ELSE "error" END, "updatedAt" = now() '
    'WHERE "status" = \'RUNNING\' AND "startedAt" < now() - make_interval(secs => $3::int)'
)
INTERRUPTED = "The answer was interrupted. Ask again."


async def recover() -> None:
    await db.execute_raw(_RECOVER_SQL, ATTEMPTS_MAX, INTERRUPTED, STALE_RUN_SECONDS)


async def _run(answer_id: str) -> None:
    row = await db.archiveanswer.find_unique(where={"id": answer_id})
    viewer = await db.user.find_unique(where={"id": row.askedById}) if row is not None else None
    if row is None or viewer is None:
        if row is not None:
            await answers.remove(row.id)
        return
    scope = retrieval.Scope(row.scopeKind, row.scopeId, tuple(row.scopeIds or ()))
    focus = Focus()
    if row.sectionId:
        _question, focus = await _section(row.sectionId, row.question)
    keys = await _keys()
    gathered, plan = await gather(viewer, scope, row.question, focus)
    result = await answer(row.question, plan, keys=keys)
    await _record(result)
    await answers.finish(row.id, gathered, plan, result)


async def run_next() -> bool:
    claimed = await db.query_raw(_CLAIM_SQL)
    if not claimed:
        return False
    answer_id = str(claimed[0]["id"])
    try:
        await _run(answer_id)
    except ArchiveRefused as exc:
        row = await db.archiveanswer.find_unique(where={"id": answer_id})
        if row is not None and exc.code == "AI_UNAVAILABLE" and row.attempts < ATTEMPTS_MAX:
            await db.archiveanswer.update(where={"id": answer_id}, data={"status": answers.QUEUED})
        else:
            await answers.fail(answer_id, exc.message)
    return True


async def run_lane(stop: asyncio.Event) -> None:
    last_recovery = float("-inf")
    while not stop.is_set():
        busy = False
        try:
            if time.monotonic() - last_recovery >= RECOVER_EVERY_SECONDS:
                last_recovery = time.monotonic()
                await recover()
            busy = await run_next()
        except Exception:
            logger.exception("Archive answer lane pass failed; backing off")
        if not busy:
            with contextlib.suppress(TimeoutError):
                await asyncio.wait_for(stop.wait(), timeout=IDLE_SECONDS)
