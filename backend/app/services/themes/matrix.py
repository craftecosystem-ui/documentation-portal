from __future__ import annotations

from typing import Any

from app.core.db import db
from app.services.themes import access, cards, codebooks

SCAN_BATCH = 2_000
ROWS_PAGE = 40
QUOTES_PER_CELL = 3
MEDIA_KEY = "media:"

_ACCEPTED_SQL = (
    'SELECT t."id", t."themeId", t."mediaFileId", t."answerId", t."startMs", t."createdAt", m."mediaType"::text AS "mediaType", '
    'coalesce(m."questionnaireInterviewId", rv."sessionId") AS "interviewId" '
    'FROM "ThemeTag" t JOIN "Theme" th ON th."id" = t."themeId" '
    'LEFT JOIN "MediaFile" m ON m."id" = t."mediaFileId" '
    'LEFT JOIN "QuestionnaireAnswer" a ON a."id" = t."answerId" '
    'LEFT JOIN "QuestionnaireAnswerRevision" rv ON rv."id" = a."currentRevisionId" '
    'WHERE th."codebookId" = $1 AND t."status" = \'ACCEPTED\' AND t."id" > $2 '
    'ORDER BY t."id" LIMIT $3'
)
_QUOTES_SQL = 'SELECT "id", "quote" FROM "ThemeTag" WHERE "id" = ANY($1::text[])'


async def _readable(rows: list[dict[str, Any]], viewer: Any, media: dict[str, bool], answers: dict[str, bool]) -> None:
    new_media = list({str(r["mediaFileId"]) for r in rows if r.get("mediaFileId")} - media.keys())
    new_answers = list({str(r["answerId"]) for r in rows if r.get("answerId")} - answers.keys())
    seen_media = await access.readable_media_ids(new_media, viewer)
    seen_answers = await access.readable_answer_ids(new_answers, viewer)
    media.update({i: i in seen_media for i in new_media})
    answers.update({i: i in seen_answers for i in new_answers})


async def accepted(codebook_id: str, viewer: Any) -> list[dict[str, Any]]:
    shown: list[dict[str, Any]] = []
    media: dict[str, bool] = {}
    answers: dict[str, bool] = {}
    after = ""
    while True:
        rows = await db.query_raw(_ACCEPTED_SQL, codebook_id, after, SCAN_BATCH)
        if not rows:
            break
        after = str(rows[-1]["id"])
        await _readable(rows, viewer, media, answers)
        shown.extend(
            r for r in rows
            if (media[str(r["mediaFileId"])] if r.get("mediaFileId") else answers.get(str(r.get("answerId")), False))
        )
        if len(rows) < SCAN_BATCH:
            break
    shown.sort(key=lambda r: (str(r.get("createdAt") or ""), str(r["id"])))
    return shown


async def quotes(tag_ids: list[str]) -> dict[str, str]:
    found: dict[str, str] = {}
    wanted = list(dict.fromkeys(tag_ids))
    for start in range(0, len(wanted), SCAN_BATCH):
        rows = await db.query_raw(_QUOTES_SQL, wanted[start : start + SCAN_BATCH])
        found.update({str(r["id"]): str(r.get("quote") or "") for r in rows})
    return found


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


def _quote(tag: dict[str, Any], texts: dict[str, str]) -> dict[str, Any]:
    return {
        "tagId": str(tag["id"]),
        "quote": texts.get(str(tag["id"]), ""),
        "startMs": tag.get("startMs"),
        "mediaId": tag.get("mediaFileId"),
        "mediaType": tag.get("mediaType"),
        "answerId": tag.get("answerId"),
    }


def _shown_in_cells(tags: list[dict[str, Any]]) -> list[dict[str, Any]]:
    per_theme: dict[str, int] = {}
    out: list[dict[str, Any]] = []
    for tag in tags:
        theme_id = str(tag["themeId"])
        if per_theme.get(theme_id, 0) < QUOTES_PER_CELL:
            per_theme[theme_id] = per_theme.get(theme_id, 0) + 1
            out.append(tag)
    return out


def _cells(tags: list[dict[str, Any]], texts: dict[str, str]) -> dict[str, dict[str, Any]]:
    cells: dict[str, dict[str, Any]] = {}
    for tag in tags:
        cells.setdefault(str(tag["themeId"]), {"accepted": 0, "quotes": []})["accepted"] += 1
    for tag in _shown_in_cells(tags):
        cells[str(tag["themeId"])]["quotes"].append(_quote(tag, texts))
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
    for tag in (r for r in found if str(r["themeId"]) in active):
        grouped.setdefault(row_key(tag), []).append(tag)
    headers = await _headers(list(grouped))
    keys = sorted(
        (k for k in grouped if k in headers),
        key=lambda k: (headers[k].get("date") or "", headers[k]["title"].lower()),
        reverse=True,
    )
    start = _offset(cursor)
    page = keys[start : start + ROWS_PAGE]
    texts = await quotes([str(t["id"]) for k in page for t in _shown_in_cells(grouped[k])])
    totals: dict[str, int] = {}
    for key in keys:
        for tag in grouped[key]:
            totals[str(tag["themeId"])] = totals.get(str(tag["themeId"]), 0) + 1
    return {
        "themes": [
            {"id": t.id, "name": t.name, "colour": t.colour, "parentId": t.parentId, "total": totals.get(t.id, 0)}
            for t in themes
        ],
        "rows": [{**headers[k], "key": k, "cells": _cells(grouped[k], texts)} for k in page],
        "rowCount": len(keys),
        "nextCursor": str(start + ROWS_PAGE) if start + ROWS_PAGE < len(keys) else None,
    }


async def cell(codebook_id: str, viewer: Any, *, theme_id: str, row: str) -> dict[str, Any]:
    codebook, _label = await codebooks.load_readable(codebook_id, viewer)
    chosen = [t for t in await accepted(codebook.id, viewer) if str(t["themeId"]) == theme_id and row_key(t) == row]
    texts = await quotes([str(t["id"]) for t in chosen])
    return {"quotes": [_quote(t, texts) for t in chosen]}
