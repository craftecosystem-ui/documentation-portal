from __future__ import annotations

from datetime import UTC, datetime, timedelta
from typing import Any

from prisma.errors import UniqueViolationError

from app.core.db import db
from app.services.themes import access, cards, codebooks, scope as scopes
from app.services.themes.errors import conflict, forbidden, invalid, not_found
from app.services.themes.schemas import TagCreate, TagDecision
from app.services.themes.wire import iso, user_ref

QUOTE_MAX = 2_000
PURGE_BATCH = 500
PURGE_EVERY = timedelta(days=1)
PASSAGE_TURNS_MAX = 40
PAGE_DEFAULT = 30
PAGE_MAX = 100
STATUSES = ("SUGGESTED", "ACCEPTED", "REJECTED")
RETIRED = "This theme is retired."
OUT_OF_SCOPE = "This is outside the codebook's scope."
STALE_TRANSCRIPT = "The transcript changed. Reload it and select the passage again."
TOO_LONG = f"Select at most {PASSAGE_TURNS_MAX} turns for one passage."
ONE_FILTER = "List tags for one recording, answer, theme or codebook."

_INCLUDE = {"theme": {"include": {"codebook": True}}, "createdBy": True, "decidedBy": True, "version": True}


def clip(text: str, limit: int = QUOTE_MAX) -> str:
    flat = " ".join(str(text or "").split())
    return flat if len(flat) <= limit else flat[: limit - 1] + "…"


def _enum(value: Any) -> str:
    return str(getattr(value, "value", value))


def transcript_changed(tag: Any) -> bool:
    if not tag.mediaFileId:
        return False
    version = getattr(tag, "version", None)
    return version is None or version.supersededAt is not None


async def views(tags: list[Any], viewer: Any) -> list[dict[str, Any]]:
    recordings = await cards.recordings([t.mediaFileId for t in tags if t.mediaFileId])
    answers = await cards.answers([t.answerId for t in tags if t.answerId])
    return [view(t, viewer, recordings=recordings, answers=answers) for t in tags]


def view(
    tag: Any,
    viewer: Any,
    *,
    recordings: dict[str, dict[str, Any]],
    answers: dict[str, dict[str, Any]],
) -> dict[str, Any]:
    theme = tag.theme
    answer = answers.get(tag.answerId or "")
    return {
        "id": tag.id,
        "themeId": tag.themeId,
        "theme": {
            "id": theme.id,
            "name": theme.name,
            "colour": theme.colour,
            "codebookId": theme.codebookId,
            "codebookTitle": getattr(theme.codebook, "title", None),
        },
        "origin": _enum(tag.origin),
        "status": _enum(tag.status),
        "target": "PASSAGE" if tag.mediaFileId else "ANSWER",
        "mediaId": tag.mediaFileId,
        "versionId": tag.versionId,
        "startTurnId": tag.startTurnId,
        "endTurnId": tag.endTurnId,
        "startMs": tag.startMs,
        "endMs": tag.endMs,
        "quote": tag.quote,
        "transcriptChanged": transcript_changed(tag),
        "recording": recordings.get(tag.mediaFileId or ""),
        "answerId": tag.answerId,
        "answerRevisionId": tag.answerRevisionId,
        "answer": answer,
        "answerChanged": answer is not None and answer["revisionId"] != tag.answerRevisionId,
        "confidence": tag.confidence,
        "rationale": tag.rationale,
        "note": tag.note,
        "createdBy": user_ref(tag.createdBy),
        "decidedBy": user_ref(tag.decidedBy),
        "decidedAt": iso(tag.decidedAt),
        "createdAt": iso(tag.createdAt),
        "canDelete": access.may_delete_tag(viewer, tag),
    }


async def _load(tag_id: str) -> Any:
    tag = await db.themetag.find_unique(where={"id": tag_id}, include=_INCLUDE)
    if tag is None:
        raise not_found()
    return tag


async def _require_target(tag: Any, viewer: Any) -> None:
    if tag.mediaFileId:
        await access.require_media(tag.mediaFileId, viewer)
    elif tag.answerId:
        await access.require_answer(tag.answerId, viewer)


async def visible(tags: list[Any], viewer: Any) -> list[Any]:
    media = await access.readable_media_ids([t.mediaFileId for t in tags if t.mediaFileId], viewer)
    answers = await access.readable_answer_ids([t.answerId for t in tags if t.answerId], viewer)
    return [t for t in tags if (t.mediaFileId in media if t.mediaFileId else t.answerId in answers)]


async def list_tags(
    viewer: Any,
    *,
    media_id: str | None = None,
    answer_id: str | None = None,
    theme_id: str | None = None,
    codebook_id: str | None = None,
    status: str | None = None,
    cursor: str | None = None,
    limit: int = PAGE_DEFAULT,
) -> dict[str, Any]:
    access.require_coder(viewer)
    if sum(bool(x) for x in (media_id, answer_id, theme_id, codebook_id)) != 1:
        raise invalid(ONE_FILTER)
    if status and status not in STATUSES:
        raise invalid("Status is SUGGESTED, ACCEPTED or REJECTED.")
    where: dict[str, Any] = {"status": status} if status else {}
    order: list[dict[str, str]] = [{"createdAt": "desc"}, {"id": "desc"}]
    if media_id:
        await access.require_media(media_id, viewer)
        where["mediaFileId"] = media_id
        order = [{"startMs": "asc"}, {"createdAt": "asc"}, {"id": "asc"}]
    elif answer_id:
        await access.require_answer(answer_id, viewer)
        where["answerId"] = answer_id
    elif theme_id:
        theme = await db.theme.find_unique(where={"id": theme_id})
        if theme is None:
            raise not_found()
        await codebooks.load_readable(theme.codebookId, viewer)
        where["themeId"] = theme_id
    else:
        await codebooks.load_readable(str(codebook_id), viewer)
        where["theme"] = {"is": {"codebookId": codebook_id}}
    size = max(1, min(int(limit or PAGE_DEFAULT), PAGE_MAX))
    page: dict[str, Any] = {"cursor": {"id": cursor}, "skip": 1} if cursor else {}
    rows = await db.themetag.find_many(where=where, include=_INCLUDE, order=order, take=size + 1, **page)
    more = len(rows) > size
    rows = rows[:size]
    shown = await visible(rows, viewer)
    return {
        "items": await views(shown, viewer),
        "nextCursor": rows[-1].id if more and rows else None,
    }


async def _theme_for_tagging(theme_id: str, viewer: Any) -> tuple[Any, Any]:
    theme = await db.theme.find_unique(where={"id": theme_id})
    if theme is None:
        raise not_found()
    codebook, _label = await codebooks.load_readable(theme.codebookId, viewer)
    if codebook.archivedAt is not None:
        raise conflict("ARCHIVED", codebooks.ARCHIVED)
    if theme.retiredAt is not None:
        raise conflict("RETIRED", RETIRED)
    return theme, codebook


async def _passage(media_id: str, start_id: str, end_id: str) -> tuple[Any, list[Any]]:
    ends = await db.transcriptturn.find_many(where={"id": {"in": [start_id, end_id]}}, include={"version": True})
    by_id = {t.id: t for t in ends}
    start, end = by_id.get(start_id), by_id.get(end_id)
    if start is None or end is None or start.versionId != end.versionId or start.mediaFileId != media_id:
        raise invalid("Select turns from this recording's transcript.")
    version = start.version
    if version is None or version.supersededAt is not None:
        raise conflict("STALE_TRANSCRIPT", STALE_TRANSCRIPT)
    low, high = sorted((start.position, end.position))
    if high - low + 1 > PASSAGE_TURNS_MAX:
        raise invalid(TOO_LONG)
    turns = await db.transcriptturn.find_many(
        where={"versionId": version.id, "position": {"gte": low, "lte": high}}, order={"position": "asc"}
    )
    return version, turns


def turn_text(turn: Any) -> str:
    return (turn.editedText if turn.editedText is not None else turn.machineText) or ""


async def in_scope_media(codebook: Any, media_id: str) -> bool:
    return scopes.of(codebook) in await codebooks.applicable_scopes(media_id, [scopes.of(codebook)])


async def in_scope_answer(codebook: Any, answer_id: str) -> bool:
    bind = scopes.Bind()
    clause = scopes.answer_clause(scopes.of(codebook), bind)
    rows = await db.query_raw(
        'SELECT a."id" FROM "QuestionnaireAnswer" a JOIN "QuestionnaireAnswerRevision" rv ON rv."id" = a."currentRevisionId" '
        f'JOIN "QuestionnaireInterview" si ON si."id" = rv."sessionId" WHERE a."id" = {bind(answer_id)} AND {clause}',
        *bind.values,
    )
    return bool(rows)


_ORPHANS_SQL = (
    'DELETE FROM "ThemeTag" WHERE "id" IN (SELECT t."id" FROM "ThemeTag" t WHERE '
    '(t."answerId" IS NOT NULL AND NOT EXISTS (SELECT 1 FROM "QuestionnaireAnswer" a WHERE a."id" = t."answerId")) '
    'OR (t."answerRevisionId" IS NOT NULL AND NOT EXISTS '
    '(SELECT 1 FROM "QuestionnaireAnswerRevision" r WHERE r."id" = t."answerRevisionId")) LIMIT $1)'
)
_next_purge: datetime | None = None


async def purge_orphans(*, batch: int = PURGE_BATCH) -> int:
    removed = 0
    while True:
        count = int(await db.execute_raw(_ORPHANS_SQL, batch) or 0)
        removed += count
        if count < batch:
            return removed


async def maybe_purge_orphans(*, now: datetime | None = None) -> int | None:
    global _next_purge
    now = now or datetime.now(UTC)
    if _next_purge is not None and now < _next_purge:
        return None
    _next_purge = now + PURGE_EVERY
    return await purge_orphans()


async def _accept_existing(existing: Any, viewer: Any, note: str | None) -> dict[str, Any]:
    data: dict[str, Any] = {
        "status": "ACCEPTED",
        "decidedById": access.user_id(viewer),
        "decidedAt": datetime.now(UTC),
    }
    if note is not None:
        data["note"] = note
    await db.themetag.update(where={"id": existing.id}, data=data)
    return (await views([await _load(existing.id)], viewer))[0]


async def create(body: TagCreate, viewer: Any) -> dict[str, Any]:
    access.require_coder(viewer)
    theme, codebook = await _theme_for_tagging(body.themeId, viewer)
    uid = access.user_id(viewer)
    decided = {"decidedById": uid, "decidedAt": datetime.now(UTC)}
    if body.is_passage:
        media = await access.require_media(str(body.mediaId), viewer)
        if not await in_scope_media(codebook, media.id):
            raise invalid(OUT_OF_SCOPE)
        version, turns = await _passage(media.id, str(body.startTurnId), str(body.endTurnId))
        first, last = turns[0], turns[-1]
        existing = await db.themetag.find_first(
            where={"themeId": theme.id, "mediaFileId": media.id, "startTurnId": first.id, "endTurnId": last.id}
        )
        if existing is not None:
            return await _accept_existing(existing, viewer, body.note)
        target = {
            "mediaFileId": media.id,
            "versionId": version.id,
            "startTurnId": first.id,
            "endTurnId": last.id,
            "startMs": first.startMs,
            "endMs": max(last.endMs or last.startMs, first.startMs),
            "quote": clip(" ".join(turn_text(t) for t in turns)),
        }
    else:
        answer_id = str(body.answerId)
        await access.require_answer(answer_id, viewer)
        if not await in_scope_answer(codebook, answer_id):
            raise invalid(OUT_OF_SCOPE)
        existing = await db.themetag.find_first(where={"themeId": theme.id, "answerId": answer_id})
        if existing is not None:
            return await _accept_existing(existing, viewer, body.note)
        card = (await cards.answers([answer_id])).get(answer_id) or {}
        target = {"answerId": answer_id, "answerRevisionId": card.get("revisionId"), "quote": clip(card.get("text") or "")}
    try:
        tag = await db.themetag.create(
            data={
                "themeId": theme.id,
                "origin": "RESEARCHER",
                "status": "ACCEPTED",
                "note": body.note,
                "createdById": uid,
                **decided,
                **target,
            }
        )
    except UniqueViolationError:
        same: dict[str, Any] = {"themeId": theme.id}
        same.update({k: target[k] for k in ("mediaFileId", "startTurnId", "endTurnId", "answerId") if k in target})
        raced = await db.themetag.find_first(where=same)
        if raced is None:
            raise
        return await _accept_existing(raced, viewer, body.note)
    return (await views([await _load(tag.id)], viewer))[0]


async def decide(tag_id: str, body: TagDecision, viewer: Any) -> dict[str, Any]:
    access.require_coder(viewer)
    tag = await _load(tag_id)
    codebook, _label = await codebooks.load_readable(tag.theme.codebookId, viewer)
    await _require_target(tag, viewer)
    if codebook.archivedAt is not None:
        raise conflict("ARCHIVED", codebooks.ARCHIVED)
    data: dict[str, Any] = {
        "status": "ACCEPTED" if body.decision == "ACCEPT" else "REJECTED",
        "decidedById": access.user_id(viewer),
        "decidedAt": datetime.now(UTC),
    }
    if body.note is not None:
        data["note"] = body.note
    await db.themetag.update(where={"id": tag.id}, data=data)
    return (await views([await _load(tag.id)], viewer))[0]


async def delete(tag_id: str, viewer: Any) -> None:
    access.require_coder(viewer)
    tag = await _load(tag_id)
    await codebooks.load_readable(tag.theme.codebookId, viewer)
    await _require_target(tag, viewer)
    if not access.may_delete_tag(viewer, tag):
        raise forbidden(access.NOT_THE_TAGGER)
    await db.themetag.delete(where={"id": tag.id})
