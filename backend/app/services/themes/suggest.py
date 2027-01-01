from __future__ import annotations

import asyncio
import logging
import time
from typing import Any

from prisma.errors import UniqueViolationError

from app.core.db import db
from app.questionnaire.live import is_live
from app.services import transcript_pipeline as pipeline, transcript_portal, transcript_store
from app.services.themes import access, cap, codebooks, runs, scope as scopes, tags
from app.services.themes.errors import conflict, invalid, not_found, refusal
from app.services.themes.prompt import ThemeRef, suggest as ask_model
from app.services.themes.schemas import SuggestionCreate
from app.transcription.contract import ApiKey
from app.transcription.transcript import gemini, insight
from app.transcription.transcript.errors import PipelineRefused

logger = logging.getLogger(__name__)

KIND_THEME_SUGGEST = "THEME_SUGGEST"
ATTEMPTS_MAX = 3
STALE_RUN_SECONDS = 20 * 60
BACKOFF_SECONDS = 120
PASS_SECONDS = 30.0
WORKER_ID = "queue-service"
NO_THEMES = "Add a theme before asking for suggestions."
NO_TRANSCRIPT = "Choose recordings that have a transcript."
OUT_OF_SCOPE = "Choose recordings inside this codebook's scope."
BUDGET_SPENT = "This month's transcription budget is used up."
INTERRUPTED = "The suggestions were interrupted. Ask again."
GONE = "The account that asked is gone."


async def spend_gate() -> list[ApiKey]:
    if not runs.enabled():
        raise PipelineRefused("NOT_FOUND", "Not found", 404)
    budget = await pipeline.budget_view()
    if budget.get("pausedByBudget") or budget.get("state") == insight.PAUSED:
        raise PipelineRefused("BUDGET_PAUSED", BUDGET_SPENT, 409)
    keys = await pipeline.gemini_keys()
    if not keys:
        raise PipelineRefused("AI_UNAVAILABLE", gemini.MESSAGES[gemini.UNAVAILABLE], 503)
    return keys


async def _checked_media(codebook: Any, media_ids: list[str], viewer: Any) -> list[str]:
    wanted = list(dict.fromkeys(i.strip() for i in media_ids if i and i.strip()))
    if not wanted:
        raise invalid(NO_TRANSCRIPT)
    if set(wanted) - await access.readable_media_ids(wanted, viewer):
        raise not_found()
    bind = scopes.Bind()
    ids = bind(wanted)
    clause = scopes.media_clause(scopes.of(codebook), bind)
    rows = await db.query_raw(
        f'SELECT m."id", EXISTS (SELECT 1 FROM "TranscriptVersion" v WHERE v."mediaFileId" = m."id" '
        f'AND v."supersededAt" IS NULL AND v."turnCount" > 0) AS ready FROM "MediaFile" m '
        f'WHERE m."id" = ANY({ids}::text[]) AND {clause}',
        *bind.values,
    )
    if len(rows) != len(wanted):
        raise invalid(OUT_OF_SCOPE)
    if not all(r.get("ready") for r in rows):
        raise invalid(NO_TRANSCRIPT)
    return wanted


async def _existing(viewer: Any, client_key: str | None) -> Any | None:
    if not client_key:
        return None
    return await db.themesuggestionrun.find_first(
        where={"requestedById": access.user_id(viewer), "clientKey": client_key}
    )


async def _admit(codebook: Any, media_ids: list[str], body: SuggestionCreate, viewer: Any) -> tuple[Any, bool]:
    uid = access.user_id(viewer)
    await cap.ensure_room(uid)
    await spend_gate()
    try:
        run = await db.themesuggestionrun.create(
            data={
                "codebookId": codebook.id,
                "mediaFileIds": media_ids,
                "clientKey": body.clientKey,
                "requestedById": uid,
            }
        )
    except UniqueViolationError:
        found = await _existing(viewer, body.clientKey)
        if found is None:
            raise
        return found, False
    return run, True


async def create_run(codebook_id: str, body: SuggestionCreate, viewer: Any) -> dict[str, Any]:
    codebook, _label = await codebooks.load_readable(codebook_id, viewer)
    if codebook.archivedAt is not None:
        raise conflict("ARCHIVED", codebooks.ARCHIVED)
    if not [t for t in codebook.themes or [] if t.retiredAt is None]:
        raise invalid(NO_THEMES)
    media_ids = await _checked_media(codebook, body.mediaIds, viewer)
    found = await _existing(viewer, body.clientKey)
    if found is not None:
        return runs.run_view(found)
    if not runs.enabled():
        raise not_found()
    uid = access.user_id(viewer)
    await cap.take_allowance(uid)
    try:
        run, created = await _admit(codebook, media_ids, body, viewer)
    except PipelineRefused as exc:
        await cap.refund_allowance(uid)
        raise refusal(exc.code, exc.message, exc.status) from None
    except BaseException:
        await cap.refund_allowance(uid)
        raise
    if not created:
        await cap.refund_allowance(uid)
    return runs.run_view(run)


def _status(value: str) -> str:
    return f"'{value}'::\"QueuedJobStatus\""


_CLAIM_SQL = (
    f'UPDATE "ThemeSuggestionRun" SET "status" = {_status("RUNNING")}, "startedAt" = coalesce("startedAt", now()), '
    '"attempts" = "attempts" + 1, "lockedAt" = now(), "lockedBy" = $1, "updatedAt" = now() '
    'WHERE "id" = (SELECT "id" FROM "ThemeSuggestionRun" '
    f'WHERE "status" = {_status("QUEUED")} AND "runAfter" <= now() '
    'ORDER BY "createdAt" FOR UPDATE SKIP LOCKED LIMIT 1) RETURNING "id"'
)
_RECOVER_SQL = (
    'UPDATE "ThemeSuggestionRun" SET "status" = CASE WHEN "attempts" >= $1 '
    f'THEN {_status("FAILED")} ELSE {_status("QUEUED")} END, '
    '"error" = CASE WHEN "attempts" >= $1 THEN $2 ELSE "error" END, '
    '"finishedAt" = CASE WHEN "attempts" >= $1 THEN now() ELSE "finishedAt" END, '
    '"lockedAt" = NULL, "lockedBy" = NULL, "runAfter" = now(), "updatedAt" = now() '
    f'WHERE "status" = {_status("RUNNING")} AND "lockedAt" < now() - make_interval(secs => $3::int) '
    'RETURNING "id", "requestedById", "status"::text AS status, coalesce(cardinality("doneMediaIds"), 0) AS sent'
)


async def _finish(run_id: str, status: str, *, error: str | None = None) -> None:
    await db.execute_raw(
        f'UPDATE "ThemeSuggestionRun" SET "status" = {_status(status)}, "error" = $2, "finishedAt" = now(), '
        '"lockedAt" = NULL, "lockedBy" = NULL, "updatedAt" = now() WHERE "id" = $1',
        run_id,
        error,
    )


async def _requeue(run_id: str, seconds: int) -> None:
    await db.execute_raw(
        f'UPDATE "ThemeSuggestionRun" SET "status" = {_status("QUEUED")}, "lockedAt" = NULL, "lockedBy" = NULL, '
        '"runAfter" = now() + make_interval(secs => $2::int), "updatedAt" = now() WHERE "id" = $1',
        run_id,
        seconds,
    )


async def _progress(run_id: str, media_id: str, *, suggested: int, cost: float, model: str | None) -> None:
    await db.execute_raw(
        'UPDATE "ThemeSuggestionRun" SET "doneMediaIds" = array_append(coalesce("doneMediaIds", ARRAY[]::text[]), $2), '
        '"suggested" = "suggested" + $3, "costUsd" = "costUsd" + $4, "model" = coalesce($5, "model"), '
        '"lockedAt" = now(), "updatedAt" = now() WHERE "id" = $1',
        run_id,
        media_id,
        suggested,
        cost,
        model,
    )


async def _skip(run_id: str, media_id: str, *, cost: float = 0.0) -> None:
    await db.execute_raw(
        'UPDATE "ThemeSuggestionRun" SET "skippedMediaIds" = array_append(coalesce("skippedMediaIds", ARRAY[]::text[]), $2), '
        '"costUsd" = "costUsd" + $3, "lockedAt" = now(), "updatedAt" = now() '
        'WHERE "id" = $1 AND NOT ($2 = ANY(coalesce("skippedMediaIds", ARRAY[]::text[])))',
        run_id,
        media_id,
        cost,
    )


async def _withheld(run_id: str, count: int) -> None:
    await db.execute_raw(
        'UPDATE "ThemeSuggestionRun" SET "withheld" = $2, "updatedAt" = now() WHERE "id" = $1', run_id, count
    )


async def _store(run: Any, media_id: str, version_id: str, found: list[Any], turns: dict[str, Any]) -> int:
    if not found:
        return 0
    ends = await db.transcriptturn.find_many(where={"id": {"in": list({s.end_turn_id for s in found})}})
    end_ms = {t.id: t.endMs for t in ends}
    existing = await db.themetag.find_many(
        where={"mediaFileId": media_id, "themeId": {"in": list({s.theme_id for s in found})}}
    )
    taken = {(t.themeId, t.startTurnId, t.endTurnId) for t in existing}
    fresh = [s for s in found if (s.theme_id, s.start_turn_id, s.end_turn_id) not in taken]
    if not fresh:
        return 0
    return await db.themetag.create_many(
        skip_duplicates=True,
        data=[
            {
                "themeId": s.theme_id,
                "origin": "SUGGESTION",
                "status": "SUGGESTED",
                "mediaFileId": media_id,
                "versionId": version_id,
                "startTurnId": s.start_turn_id,
                "endTurnId": s.end_turn_id,
                "startMs": turns[s.start_turn_id].start_ms,
                "endMs": max(end_ms.get(s.end_turn_id) or 0, turns[s.start_turn_id].start_ms),
                "quote": s.quote,
                "confidence": s.confidence,
                "rationale": s.rationale,
                "suggestionRunId": run.id,
                "createdById": run.requestedById,
            }
            for s in fresh
        ],
    )


CONSENT_REFUSED = "CONSENT_REFUSED"
AI_UNAVAILABLE = "AI_UNAVAILABLE"
WITHHELD = "withheld"
SENT = "sent"
SKIPPED = "skipped"
REFUSED_KINDS = frozenset({gemini.DECLINED, gemini.REJECTED})


async def _still_allowed(media_id: str) -> bool:
    media = await db.mediafile.find_unique(where={"id": media_id})
    if media is None or not is_live(media):
        return False
    try:
        await pipeline._send_gate(media)
    except PipelineRefused as exc:
        return exc.code not in (CONSENT_REFUSED, "NOT_FOUND")
    return True


async def _one(run: Any, media_id: str, themes: list[ThemeRef], requester: Any) -> str:
    media = await db.mediafile.find_unique(where={"id": media_id})
    if media is None or not is_live(media):
        await _skip(run.id, media_id)
        return SKIPPED
    if str(media.id) not in await transcript_portal.readable_ids([media], requester):
        return WITHHELD
    try:
        keys = await pipeline._send_gate(media)
    except PipelineRefused as exc:
        if exc.code == CONSENT_REFUSED:
            return WITHHELD
        raise
    try:
        version, turns, _labels = await pipeline._cite_turns(media_id)
    except PipelineRefused:
        turns = []
    if not turns:
        await _skip(run.id, media_id)
        return SKIPPED
    try:
        result = await asyncio.to_thread(ask_model, themes, turns, keys=keys)
    except gemini.GeminiError as exc:
        if exc.kind in REFUSED_KINDS:
            await _skip(run.id, media_id)
            return SKIPPED
        raise PipelineRefused(AI_UNAVAILABLE if exc.retry else "AI_REFUSED", str(exc), 503) from None
    await transcript_store.record_spend(
        media_id=media_id,
        kind=KIND_THEME_SUGGEST,
        model=result.model,
        key_ref=None,
        input_tokens=result.input_tokens,
        output_tokens=result.output_tokens,
        cost_usd=result.cost_usd,
    )
    cost = float(result.cost_usd or 0.0)
    if not await _still_allowed(media_id):
        await _skip(run.id, media_id, cost=cost)
        return SKIPPED
    stored = await _store(run, media_id, version.id, result.suggestions, {t.id: t for t in turns})
    await _progress(run.id, media_id, suggested=stored, cost=cost, model=result.model)
    await pipeline.check_budget()
    return SENT


async def _sent_any(run_id: str) -> bool:
    run = await db.themesuggestionrun.find_unique(where={"id": run_id})
    return bool(run is not None and run.doneMediaIds)


async def _run(run_id: str) -> bool:
    run = await db.themesuggestionrun.find_unique(
        where={"id": run_id}, include={"codebook": {"include": {"themes": True}}}
    )
    if run is None:
        return False
    requester = await db.user.find_unique(where={"id": run.requestedById}) if run.requestedById else None
    if requester is None:
        await _finish(run.id, "FAILED", error=GONE)
        return False
    themes = [
        ThemeRef(t.id, t.name, t.description)
        for t in codebooks.ordered(list(run.codebook.themes or []))
        if t.retiredAt is None
    ]
    if not themes:
        await _finish(run.id, "FAILED", error=NO_THEMES)
        return False
    await spend_gate()
    settled = set(run.doneMediaIds or []) | set(run.skippedMediaIds or [])
    outcomes = [
        await _one(run, media_id, themes, requester)
        for media_id in run.mediaFileIds or []
        if media_id not in settled
    ]
    await _withheld(run.id, outcomes.count(WITHHELD))
    await _finish(run.id, "DONE")
    return SENT in outcomes or bool(run.doneMediaIds)


async def _fail(run_id: str, requester: str | None, message: str) -> None:
    await _finish(run_id, "FAILED", error=message)
    if not await _sent_any(run_id):
        await cap.refund_allowance(requester)


async def run_next() -> bool:
    claimed = await db.query_raw(_CLAIM_SQL, WORKER_ID)
    if not claimed:
        return False
    run_id = str(claimed[0]["id"])
    row = await db.themesuggestionrun.find_unique(where={"id": run_id})
    requester = row.requestedById if row is not None else None
    try:
        if not await _run(run_id):
            await cap.refund_allowance(requester)
    except PipelineRefused as exc:
        if exc.code == AI_UNAVAILABLE and row is not None and row.attempts < ATTEMPTS_MAX:
            await _requeue(run_id, BACKOFF_SECONDS)
        else:
            await _fail(run_id, requester, INTERRUPTED if exc.code == "NOT_FOUND" else exc.message)
    except Exception:
        await _fail(run_id, requester, INTERRUPTED)
        raise
    return True


async def drain(*, recover_stale: bool) -> None:
    try:
        await tags.maybe_purge_orphans()
    except Exception:
        logger.exception("Theme tag orphan sweep failed; it runs again tomorrow")
    if recover_stale:
        recovered = await db.query_raw(_RECOVER_SQL, ATTEMPTS_MAX, INTERRUPTED, STALE_RUN_SECONDS)
        for row in recovered:
            if row.get("status") == "FAILED" and not row.get("sent"):
                await cap.refund_allowance(row.get("requestedById"))
    started = time.monotonic()
    while time.monotonic() - started < PASS_SECONDS:
        if not await run_next():
            return
