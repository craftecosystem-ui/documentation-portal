from __future__ import annotations

import asyncio
import logging
import time
from collections.abc import Callable
from dataclasses import dataclass
from typing import Any

from app.core.db import db
from app.services import transcript_pipeline as pipeline, transcript_store
from app.services.archive import answers, cap, retrieval
from app.services.archive.scope import (
    ONE_ID_KINDS,
    RECORDINGS,
    Scope,
    UnknownScope,
    checked,
    kinds,
    label as scope_label,
)
from app.transcription.contract import ApiKey
from app.transcription.transcript import archive_prompt, gemini, insight

logger = logging.getLogger(__name__)

KIND_ARCHIVE_ASK = "ARCHIVE_ASK"
KIND_REPORT_SECTION = "REPORT_SECTION"
ATTEMPTS_MAX = 3
STALE_RUN_SECONDS = 10 * 60
PASS_SECONDS = 30.0
SECTION_QUESTION = "What did people say about {title}?"
BUDGET_SPENT = "This month's transcription budget is used up."
INTERRUPTED = "The answer was interrupted. Ask again."
GONE = "The asker's account is gone."


class ArchiveRefused(Exception):
    def __init__(self, code: str, message: str, status: int) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.status = status


@dataclass
class Composed:
    gathered: retrieval.Gathered
    plan: archive_prompt.Plan
    result: archive_prompt.ArchiveResult


def _not_found() -> ArchiveRefused:
    return ArchiveRefused("NOT_FOUND", "Not found", 404)


async def spend_gate() -> list[ApiKey]:
    if not pipeline.enabled():
        raise _not_found()
    budget = await pipeline.budget_view()
    if budget.get("pausedByBudget") or budget.get("state") == insight.PAUSED:
        raise ArchiveRefused("BUDGET_PAUSED", BUDGET_SPENT, 409)
    keys = await pipeline.gemini_keys()
    if not keys:
        raise ArchiveRefused("AI_UNAVAILABLE", gemini.MESSAGES[gemini.UNAVAILABLE], 503)
    return keys


def _checked(scope: Scope) -> Scope:
    if scope.kind in ONE_ID_KINDS and scope.kind not in kinds():
        raise _not_found()
    try:
        return checked(scope)
    except UnknownScope:
        raise ArchiveRefused("VALIDATION_FAILED", "Choose what to ask about.", 422) from None


async def _label(scope: Scope, viewer: Any) -> str:
    try:
        return await scope_label(scope, viewer)
    except UnknownScope:
        raise _not_found() from None


async def _require_readable(scope: Scope, viewer: Any) -> None:
    if scope.kind != RECORDINGS:
        return
    readable = await retrieval.readable_ids_of(list(scope.ids), viewer)
    if set(scope.ids) - readable:
        raise _not_found()


async def _section(section_id: str) -> tuple[str, str, list[str]]:
    try:
        return await retrieval.section_focus(section_id)
    except UnknownScope:
        raise _not_found() from None


async def gather(
    viewer: Any, scope: Scope, text: str, *, only: list[str] | None = None
) -> tuple[retrieval.Gathered, archive_prompt.Plan]:
    gathered = await retrieval.gather(scope, text, viewer, only=only)
    return gathered, archive_prompt.pack(gathered.passages)


async def answer(
    question: str,
    plan: archive_prompt.Plan,
    *,
    keys: list[ApiKey],
    post: Callable[..., Any] | None = None,
) -> archive_prompt.ArchiveResult:
    if not plan.passages:
        return archive_prompt.ArchiveResult(False, archive_prompt.NOT_COVERED)
    try:
        return await asyncio.to_thread(archive_prompt.answer, question, plan, keys=keys, post=post)
    except gemini.GeminiError as exc:
        raise ArchiveRefused("AI_UNAVAILABLE", str(exc), 503) from None


async def compose(
    viewer: Any,
    scope: Scope,
    question: str,
    *,
    keys: list[ApiKey],
    only: list[str] | None = None,
    post: Callable[..., Any] | None = None,
) -> Composed:
    gathered, plan = await gather(viewer, _checked(scope), question, only=only)
    return Composed(gathered, plan, await answer(question, plan, keys=keys, post=post))


async def _record(result: archive_prompt.ArchiveResult, kind: str) -> None:
    if not result.calls:
        return
    await transcript_store.record_spend(
        media_id=None,
        kind=kind,
        model=result.model,
        key_ref=None,
        input_tokens=result.input_tokens,
        output_tokens=result.output_tokens,
        cost_usd=result.cost_usd,
    )
    await pipeline.check_budget()


async def ask(
    viewer: Any, scope: Scope, question: str, *, section_id: str | None = None
) -> dict[str, Any]:
    question = archive_prompt.clean_question(question)
    scope = _checked(scope)
    label = await _label(scope, viewer)
    await _require_readable(scope, viewer)
    if section_id:
        await _section(section_id)
    await spend_gate()
    await cap.ensure_ask_room(viewer)
    await cap.take_allowance(viewer)
    try:
        row = await answers.create(
            asker=viewer, scope=scope, label=label, question=question, section_id=section_id
        )
    except BaseException:
        await cap.refund_allowance(viewer)
        raise
    return await answers.full_view(row, viewer)


async def synthesise_section(
    *,
    viewer: Any,
    workshop_id: str,
    section_id: str,
    prompt: str | None = None,
    workshop_kind: str = "WORKSHOP",
    keys: list[ApiKey] | None = None,
    post: Callable[..., Any] | None = None,
) -> dict[str, Any]:
    scope = _checked(Scope(workshop_kind, workshop_id))
    await _label(scope, viewer)
    title, focus, targeted = await _section(section_id)
    question = archive_prompt.clean_question(prompt or "") or SECTION_QUESTION.format(
        title=title or "this section"
    )
    keys = keys if keys is not None else await spend_gate()
    gathered, plan = await gather(viewer, scope, f"{question} {focus}", only=targeted)
    result = await answer(question, plan, keys=keys, post=post)
    await _record(result, KIND_REPORT_SECTION)
    return {
        "sectionId": section_id,
        "title": title,
        "question": question,
        "covered": result.covered,
        "answer": result.answer,
        "citations": [
            {k: v for k, v in c.as_json().items() if k != "endMs"} for c in result.citations
        ],
        "withheldCount": gathered.withheld,
        "truncated": gathered.truncated or plan.left_out > 0,
        "recordingCount": len(plan.media_ids),
        "passageCount": len(plan.passages),
        "retrieval": gathered.retrieval,
        "model": result.model,
        "costUsd": round(float(result.cost_usd or 0.0), 6),
        "inputTokens": result.input_tokens,
        "outputTokens": result.output_tokens,
    }


_CLAIM_SQL = (
    'UPDATE "ArchiveAnswer" SET "status" = \'RUNNING\', "startedAt" = now(), "attempts" = "attempts" + 1, '
    '"updatedAt" = now() WHERE "id" = (SELECT "id" FROM "ArchiveAnswer" WHERE "status" = \'QUEUED\' '
    'ORDER BY "createdAt" FOR UPDATE SKIP LOCKED LIMIT 1) RETURNING "id", "askedById"'
)
_RECOVER_SQL = (
    'UPDATE "ArchiveAnswer" SET "status" = CASE WHEN "attempts" >= $1 THEN \'FAILED\' ELSE \'QUEUED\' END, '
    '"error" = CASE WHEN "attempts" >= $1 THEN $2 ELSE "error" END, '
    '"finishedAt" = CASE WHEN "attempts" >= $1 THEN now() ELSE "finishedAt" END, "updatedAt" = now() '
    'WHERE "status" = \'RUNNING\' AND "startedAt" < now() - make_interval(secs => $3::int)'
)


async def recover() -> None:
    await db.execute_raw(_RECOVER_SQL, ATTEMPTS_MAX, INTERRUPTED, STALE_RUN_SECONDS)
    await answers.purge_tombstones()


async def _run(answer_id: str) -> bool:
    row = await db.archiveanswer.find_unique(where={"id": answer_id})
    if row is None or row.status != answers.RUNNING:
        return False
    viewer = await db.user.find_unique(where={"id": row.askedById})
    if viewer is None:
        await answers.fail(row.id, GONE)
        return False
    only = None
    if row.sectionId:
        _title, _focus, only = await _section(row.sectionId)
    keys = await spend_gate()
    scope = _checked(Scope(row.scopeKind, row.scopeId, tuple(row.scopeIds or ())))
    gathered, plan = await gather(viewer, scope, row.question, only=only)
    result = await answer(row.question, plan, keys=keys)
    await _record(result, KIND_ARCHIVE_ASK)
    await answers.finish(row.id, gathered, plan, result)
    return result.calls > 0


async def run_next() -> bool:
    claimed = await db.query_raw(_CLAIM_SQL)
    if not claimed:
        return False
    answer_id = str(claimed[0]["id"])
    asker = str(claimed[0].get("askedById") or "")
    try:
        if not await _run(answer_id):
            await cap.refund_allowance(asker)
    except ArchiveRefused as exc:
        row = await db.archiveanswer.find_unique(where={"id": answer_id})
        if row is not None and exc.code == "AI_UNAVAILABLE" and row.attempts < ATTEMPTS_MAX:
            await answers.requeue(answer_id)
        else:
            await answers.fail(answer_id, exc.message)
            await cap.refund_allowance(asker)
    return True


async def drain(*, recover_stale: bool) -> None:
    if recover_stale:
        await recover()
    started = time.monotonic()
    while time.monotonic() - started < PASS_SECONDS:
        if not await run_next():
            return
