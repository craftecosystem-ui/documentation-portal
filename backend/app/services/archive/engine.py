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
ATTEMPTS_MAX = 3
CONSENT_CHANGED = "CONSENT_CHANGED"
WITHDRAWN = "Some of these recordings can no longer be used. Ask again."
BACKOFF_SECONDS = 120
STALE_RUN_SECONDS = 20 * 60
PASS_SECONDS = 30.0
SECTION_QUESTION = "What did people say about {title}?"
BUDGET_SPENT = "This month's transcription budget is used up."
INTERRUPTED = "The answer was interrupted. Ask again."
GONE = "The asker's account is gone."
UNAVAILABLE = "Answers can't be found right now. Try again later."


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
        raise ArchiveRefused("AI_UNAVAILABLE", UNAVAILABLE, 503)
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


@dataclass(frozen=True)
class Focus:
    section_id: str | None = None
    text: str = ""
    only: tuple[str, ...] | None = None


async def _section_focus(section_id: str, prompt: str | None) -> tuple[str, Focus]:
    title, text, targeted = await _section(section_id)
    question = archive_prompt.clean_question(prompt or "") or SECTION_QUESTION.format(
        title=title or "this section"
    )
    return question, Focus(section_id, f"{question} {text}", tuple(targeted))


async def gather(
    viewer: Any, scope: Scope, text: str, *, only: tuple[str, ...] | list[str] | None = None
) -> tuple[retrieval.Gathered, archive_prompt.Plan]:
    gathered = await retrieval.gather(
        scope, text, viewer, only=list(only) if only is not None else None
    )
    return gathered, archive_prompt.pack(gathered.passages)


async def answer(
    question: str,
    plan: archive_prompt.Plan,
    *,
    keys: list[ApiKey],
    post: Callable[..., Any] | None = None,
    spent: list[archive_prompt.Call] | None = None,
) -> archive_prompt.ArchiveResult:
    if not plan.batches:
        return archive_prompt.ArchiveResult(False, archive_prompt.NOT_COVERED)
    try:
        return await asyncio.to_thread(
            archive_prompt.answer, question, plan, keys=keys, post=post, spent=spent
        )
    except gemini.GeminiError as exc:
        logger.warning("archive answer failed: %s", exc)
        raise ArchiveRefused("AI_UNAVAILABLE", UNAVAILABLE, 503) from None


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


def _cost(calls: list[archive_prompt.Call]) -> float:
    return round(sum(call.cost_usd for call in calls), 6)


async def _record(calls: list[archive_prompt.Call]) -> None:
    for call in calls:
        await transcript_store.record_spend(
            media_id=None,
            kind=KIND_ARCHIVE_ASK,
            model=call.model,
            key_ref=None,
            input_tokens=call.input_tokens,
            output_tokens=call.output_tokens,
            cost_usd=call.cost_usd,
        )
    if calls:
        await pipeline.check_budget()


async def _start(
    viewer: Any, scope: Scope, question: str, focus: Focus, *, queue: bool
) -> tuple[Any, retrieval.Gathered, archive_prompt.Plan, list[ApiKey]]:
    scope = _checked(scope)
    label = await _label(scope, viewer)
    await _require_readable(scope, viewer)
    keys = await spend_gate()
    await cap.ensure_room(viewer)
    await cap.take_allowance(viewer)
    try:
        gathered, plan = await gather(viewer, scope, focus.text or question, only=focus.only)
        status = answers.QUEUED if queue and not plan.inline else answers.RUNNING
        row = await answers.create(
            asker=viewer,
            scope=scope,
            label=label,
            question=question,
            section_id=focus.section_id,
            status=status,
        )
    except BaseException:
        await cap.refund_allowance(viewer)
        raise
    return row, gathered, plan, keys


async def _withdrawn(plan: archive_prompt.Plan) -> bool:
    sent = sorted(set(plan.media_ids))
    if not sent:
        return False
    allowed, _refused = await retrieval.consented(sent)
    return len(set(allowed)) < len(sent)


async def _answer_consented(
    viewer: Any,
    scope: Scope,
    question: str,
    focus: Focus,
    gathered: retrieval.Gathered,
    plan: archive_prompt.Plan,
    *,
    keys: list[ApiKey],
    calls: list[archive_prompt.Call],
) -> tuple[retrieval.Gathered, archive_prompt.Plan, archive_prompt.ArchiveResult]:
    result = await answer(question, plan, keys=keys, spent=calls)
    if not result.calls or not await _withdrawn(plan):
        return gathered, plan, result
    gathered, plan = await gather(viewer, scope, focus.text or question, only=focus.only)
    result = await answer(question, plan, keys=keys, spent=calls)
    if result.calls and await _withdrawn(plan):
        raise ArchiveRefused(CONSENT_CHANGED, WITHDRAWN, 409)
    return gathered, plan, result


async def _settle(
    viewer: Any,
    row: Any,
    scope: Scope,
    question: str,
    focus: Focus,
    gathered: retrieval.Gathered,
    plan: archive_prompt.Plan,
    keys: list[ApiKey],
) -> Any:
    calls: list[archive_prompt.Call] = []
    try:
        gathered, plan, result = await _answer_consented(
            viewer, _checked(scope), question, focus, gathered, plan, keys=keys, calls=calls
        )
    except ArchiveRefused as exc:
        charged = exc.code != CONSENT_CHANGED
        await answers.fail(row.id, exc.message, cost_usd=_cost(calls), charged=charged)
        if not calls or not charged:
            await cap.refund_allowance(viewer)
        raise
    finally:
        await _record(calls)
    if not result.calls:
        await cap.refund_allowance(viewer)
    await answers.finish(row.id, gathered, plan, result)
    return await db.archiveanswer.find_unique(where={"id": row.id})


async def ask(
    viewer: Any, scope: Scope, question: str, *, focus: Focus | None = None
) -> tuple[int, dict[str, Any]]:
    focus = focus or Focus()
    question = archive_prompt.clean_question(question)
    row, gathered, plan, keys = await _start(viewer, scope, question, focus, queue=True)
    if row.status == answers.QUEUED:
        return 202, await answers.view_of(row, viewer)
    try:
        done = await _settle(viewer, row, scope, question, focus, gathered, plan, keys)
    except ArchiveRefused:
        done = await db.archiveanswer.find_unique(where={"id": row.id})
    return 200, await answers.view_of(done, viewer)


async def ask_section(
    viewer: Any,
    *,
    workshop_id: str,
    section_id: str,
    prompt: str | None = None,
    workshop_kind: str = "WORKSHOP",
) -> tuple[int, dict[str, Any]]:
    question, focus = await _section_focus(section_id, prompt)
    return await ask(viewer, Scope(workshop_kind, workshop_id), question, focus=focus)


async def synthesise_section(
    *,
    viewer: Any,
    workshop_id: str,
    section_id: str,
    prompt: str | None = None,
    workshop_kind: str = "WORKSHOP",
) -> dict[str, Any]:
    question, focus = await _section_focus(section_id, prompt)
    scope = Scope(workshop_kind, workshop_id)
    row, gathered, plan, keys = await _start(viewer, scope, question, focus, queue=False)
    done = await _settle(viewer, row, scope, question, focus, gathered, plan, keys)
    return await answers.view_of(done, viewer)


_CLAIM_SQL = (
    'UPDATE "ArchiveAnswer" SET "status" = \'RUNNING\', "startedAt" = now(), "attempts" = "attempts" + 1, '
    '"updatedAt" = now() WHERE "id" = (SELECT "id" FROM "ArchiveAnswer" WHERE "status" = \'QUEUED\' '
    'AND "runAfter" <= now() ORDER BY "createdAt" FOR UPDATE SKIP LOCKED LIMIT 1) RETURNING "id", "askedById"'
)
_RECOVER_SQL = (
    'UPDATE "ArchiveAnswer" SET "status" = CASE WHEN "attempts" >= $1 THEN \'FAILED\' ELSE \'QUEUED\' END, '
    '"error" = CASE WHEN "attempts" >= $1 THEN $2 ELSE "error" END, '
    '"finishedAt" = CASE WHEN "attempts" >= $1 THEN now() ELSE "finishedAt" END, "updatedAt" = now() '
    'WHERE "status" = \'RUNNING\' AND "startedAt" < now() - make_interval(secs => $3::int) '
    'RETURNING "askedById", "status", "costUsd"'
)


async def recover() -> None:
    recovered = await db.query_raw(_RECOVER_SQL, ATTEMPTS_MAX, INTERRUPTED, STALE_RUN_SECONDS)
    for row in recovered:
        if row.get("status") == answers.FAILED and not float(row.get("costUsd") or 0):
            await cap.refund_allowance(str(row.get("askedById") or ""))
    await answers.purge_tombstones()


async def _run(answer_id: str, calls: list[archive_prompt.Call]) -> bool:
    row = await db.archiveanswer.find_unique(where={"id": answer_id})
    if row is None or row.status != answers.RUNNING:
        return False
    viewer = await db.user.find_unique(where={"id": row.askedById})
    if viewer is None:
        await answers.fail(row.id, GONE)
        return False
    focus = Focus()
    if row.sectionId:
        _question, focus = await _section_focus(row.sectionId, row.question)
    keys = await spend_gate()
    scope = _checked(Scope(row.scopeKind, row.scopeId, tuple(row.scopeIds or ())))
    gathered, plan = await gather(viewer, scope, focus.text or row.question, only=focus.only)
    gathered, plan, result = await _answer_consented(
        viewer, scope, row.question, focus, gathered, plan, keys=keys, calls=calls
    )
    await answers.finish(row.id, gathered, plan, result)
    return result.calls > 0


async def run_next() -> bool:
    claimed = await db.query_raw(_CLAIM_SQL)
    if not claimed:
        return False
    answer_id = str(claimed[0]["id"])
    asker = str(claimed[0].get("askedById") or "")
    calls: list[archive_prompt.Call] = []
    try:
        if not await _run(answer_id, calls):
            await cap.refund_allowance(asker)
    except ArchiveRefused as exc:
        row = await db.archiveanswer.find_unique(where={"id": answer_id})
        if row is not None and exc.code == "AI_UNAVAILABLE" and row.attempts < ATTEMPTS_MAX:
            await answers.requeue(answer_id, cost_usd=_cost(calls), after_seconds=BACKOFF_SECONDS)
        else:
            charged = exc.code != CONSENT_CHANGED
            await answers.fail(answer_id, exc.message, cost_usd=_cost(calls), charged=charged)
            if not charged or not (calls or (row is not None and row.costUsd)):
                await cap.refund_allowance(asker)
    finally:
        await _record(calls)
    return True


async def drain(*, recover_stale: bool) -> None:
    if recover_stale:
        await recover()
    started = time.monotonic()
    while time.monotonic() - started < PASS_SECONDS:
        if not await run_next():
            return
