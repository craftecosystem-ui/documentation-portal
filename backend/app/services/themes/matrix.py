from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any

from app.core.db import db
from app.services.themes import access, cards, codebooks

TAGGED_MAX = 5_000
ROWS_PAGE = 40
QUOTES_PER_CELL = 3
MEDIA_KEY = "media:"

_ACCEPTED_SQL = (
    'SELECT t."id", t."themeId", t."mediaFileId", t."answerId", t."quote", t."startMs", '
    'coalesce(m."questionnaireInterviewId", rv."sessionId") AS "interviewId" '
    'FROM "ThemeTag" t JOIN "Theme" th ON th."id" = t."themeId" '
    'LEFT JOIN "MediaFile" m ON m."id" = t."mediaFileId" '
    'LEFT JOIN "QuestionnaireAnswer" a ON a."id" = t."answerId" '
    'LEFT JOIN "QuestionnaireAnswerRevision" rv ON rv."id" = a."currentRevisionId" '
    'WHERE th."codebookId" = $1 AND t."status" = \'ACCEPTED\' '
    'ORDER BY t."createdAt", t."id" LIMIT $2'
)


@dataclass
class Accepted:
    rows: list[dict[str, Any]] = field(default_factory=list)
    capped: bool = False


async def accepted(codebook_id: str, viewer: Any) -> Accepted:
    rows = await db.query_raw(_ACCEPTED_SQL, codebook_id, TAGGED_MAX + 1)
    capped = len(rows) > TAGGED_MAX
    rows = rows[:TAGGED_MAX]
    media = await access.readable_media_ids([str(r["mediaFileId"]) for r in rows if r.get("mediaFileId")], viewer)
    answers = await access.readable_answer_ids([str(r["answerId"]) for r in rows if r.get("answerId")], viewer)
    shown = [
        r for r in rows
        if (str(r["mediaFileId"]) in media if r.get("mediaFileId") else str(r.get("answerId")) in answers)
    ]
    return Accepted(shown, capped)


def row_key(tag: dict[str, Any]) -> str:
    return str(tag["interviewId"]) if tag.get("interviewId") else f"{MEDIA_KEY}{tag['mediaFileId']}"


async def _headers(keys: list[str]) -> dict[str, dict[str, Any]]:
    interview_ids = [k for k in keys if not k.startswith(MEDIA_KEY)]
    media_ids = [k.removeprefix(MEDIA_KEY) for k in keys if k.startswith(MEDIA_KEY)]
    found = await cards.interviews(interview_ids)
    recordings = await cards.recordings(media_ids)
    out: dict[str, dict[str, Any]] = {}
    for key in interview_ids:
        card = found.get(key)
        if card is not None:
            out[key] = {"interviewId": key, "title": card["title"], "date": card["date"], "artisans": card["artisans"]}
    for media_id in media_ids:
        card = recordings.get(media_id)
        if card is not None:
            date = (card.get("recordedAt") or "")[:10] or None
            out[MEDIA_KEY + media_id] = {
                "mediaId": media_id, "title": card["title"], "date": date, "artisans": card["artisans"],
            }
    return out


def _quote(tag: dict[str, Any]) -> dict[str, Any]:
    return {
        "tagId": str(tag["id"]),
        "quote": tag.get("quote") or "",
        "startMs": tag.get("startMs"),
        "mediaId": tag.get("mediaFileId"),
        "answerId": tag.get("answerId"),
    }


def _cells(tags: list[dict[str, Any]]) -> dict[str, dict[str, Any]]:
    cells: dict[str, dict[str, Any]] = {}
    for tag in tags:
        cell = cells.setdefault(str(tag["themeId"]), {"accepted": 0, "quotes": []})
        cell["accepted"] += 1
        if len(cell["quotes"]) < QUOTES_PER_CELL:
            cell["quotes"].append(_quote(tag))
    return cells


def _offset(cursor: str | None) -> int:
    try:
        return max(0, int(cursor or 0))
    except ValueError:
        return 0


async def matrix(codebook_id: str, viewer: Any, *, cursor: str | None) -> dict[str, Any]:
    codebook, _label = await codebooks.load_readable(codebook_id, viewer)
    themes = [t for t in codebooks.ordered(list(codebook.themes or [])) if t.retiredAt is None]
    found = await accepted(codebook.id, viewer)
    active = {t.id for t in themes}
    grouped: dict[str, list[dict[str, Any]]] = {}
    for tag in (r for r in found.rows if str(r["themeId"]) in active):
        grouped.setdefault(row_key(tag), []).append(tag)
    headers = await _headers(list(grouped))
    keys = sorted(
        (k for k in grouped if k in headers),
        key=lambda k: (headers[k].get("date") or "", headers[k]["title"].lower()),
        reverse=True,
    )
    start = _offset(cursor)
    page = keys[start : start + ROWS_PAGE]
    totals: dict[str, int] = {}
    for key in keys:
        for tag in grouped[key]:
            totals[str(tag["themeId"])] = totals.get(str(tag["themeId"]), 0) + 1
    return {
        "themes": [
            {"id": t.id, "name": t.name, "colour": t.colour, "parentId": t.parentId, "total": totals.get(t.id, 0)}
            for t in themes
        ],
        "rows": [{**headers[k], "key": k, "cells": _cells(grouped[k])} for k in page],
        "rowCount": len(keys),
        "nextCursor": str(start + ROWS_PAGE) if start + ROWS_PAGE < len(keys) else None,
        "capped": found.capped,
    }


async def cell(codebook_id: str, viewer: Any, *, theme_id: str, row: str) -> dict[str, Any]:
    codebook, _label = await codebooks.load_readable(codebook_id, viewer)
    found = await accepted(codebook.id, viewer)
    return {
        "quotes": [_quote(t) for t in found.rows if str(t["themeId"]) == theme_id and row_key(t) == row],
        "capped": found.capped,
    }
