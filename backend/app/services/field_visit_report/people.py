from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from app.core.db import db
from app.services.archive.scope import WORKSHOP, Bind, Scope, clause
from app.transcription import ledger

GRANTED = "GRANTED"
REFUSED = "REFUSED"
NOT_ASKED = "NOT_ASKED"
UNASKED_BASIS = "UNASKED_DEFAULT"
INTERVIEWS_MAX = 500
PHOTOS_SCAN_MAX = 400
PORTRAIT_CHOICES = 5

_NOT_COPIED = (
    'NOT EXISTS (SELECT 1 FROM "MediaFile" d WHERE d."derivedFromId" = m."id" AND d."removedAt" IS NULL '
    "AND d.\"status\"::text <> 'REJECTED')"
)
_SHOWN_IMAGE = "m.\"removedAt\" IS NULL AND m.\"mediaType\"::text = 'IMAGE' AND m.\"status\"::text <> 'REJECTED'"


@dataclass(frozen=True)
class Photo:
    media_id: str
    object_key: str
    caption: str


def text(value: Any) -> str:
    return str(value or "").strip()


def place_of(row: dict[str, Any]) -> str:
    parts = [text(row.get(k)) for k in ("village", "district", "state")]
    shown = [p for i, p in enumerate(parts) if p and p not in parts[:i]]
    return ", ".join(shown) or text(row.get("place"))


async def interviews(workshop_id: str) -> list[dict[str, Any]]:
    return await db.query_raw(
        'SELECT i."id", i."title", i."sessionDate", i."interviewDate", i."createdAt", i."purpose"::text AS purpose, '
        'i."questionnaireId" FROM "QuestionnaireInterview" i WHERE i."workshopId" = $1 AND i."deletedAt" IS NULL '
        'AND i."mergedIntoId" IS NULL ORDER BY coalesce(i."sessionDate", i."interviewDate", i."createdAt"), i."id" '
        f"LIMIT {INTERVIEWS_MAX}",
        workshop_id,
    )


async def roster(interview_ids: list[str]) -> dict[str, list[str]]:
    if not interview_ids:
        return {}
    rows = await db.query_raw(
        'SELECT qa."interviewId", qa."artisanId" FROM "QuestionnaireInterviewArtisan" qa '
        'JOIN "Artisan" a ON a."id" = qa."artisanId" WHERE qa."interviewId" = ANY($1::text[]) '
        'AND NOT a."isPlaceholder" ORDER BY qa."interviewId", qa."sortOrder", qa."artisanId"',
        interview_ids,
    )
    out: dict[str, list[str]] = {}
    for r in rows:
        out.setdefault(str(r["interviewId"]), []).append(str(r["artisanId"]))
    return out


async def artisans(artisan_ids: list[str]) -> list[dict[str, Any]]:
    if not artisan_ids:
        return []
    return await db.query_raw(
        'SELECT a."id", a."name", a."localName", a."place", c."name" AS craft, l."village", l."district", '
        'l."state", l."latitude", l."longitude" FROM "Artisan" a LEFT JOIN "Craft" c ON c."id" = a."craftId" '
        'LEFT JOIN "Location" l ON l."id" = a."locationId" WHERE a."id" = ANY($1::text[]) ORDER BY a."name", a."id"',
        artisan_ids,
    )


async def consents(artisan_ids: list[str]) -> dict[str, str]:
    current = await ledger.current_states(db, ledger.ARTISAN, artisan_ids)
    out: dict[str, str] = {}
    for artisan_id in artisan_ids:
        row = current.get(artisan_id)
        if row and str(row.get("state") or "") == REFUSED:
            out[artisan_id] = REFUSED
        elif not row or str(row.get("basis") or "") == UNASKED_BASIS or row.get("state") != GRANTED:
            out[artisan_id] = NOT_ASKED
        else:
            out[artisan_id] = GRANTED
    return out


async def portraits(artisan_ids: list[str]) -> dict[str, list[Photo]]:
    if not artisan_ids:
        return {}
    rows = await db.query_raw(
        'SELECT "artisanId", "id", "objectKey" FROM (SELECT m."artisanId", m."id", m."objectKey", '
        'row_number() OVER (PARTITION BY m."artisanId" ORDER BY m."createdAt", m."id") AS n FROM "MediaFile" m '
        f'WHERE m."artisanId" = ANY($1::text[]) AND {_SHOWN_IMAGE} AND {_NOT_COPIED}) c '
        f'WHERE n <= {PORTRAIT_CHOICES} ORDER BY "artisanId", n',
        artisan_ids,
    )
    out: dict[str, list[Photo]] = {}
    for r in rows:
        out.setdefault(str(r["artisanId"]), []).append(Photo(str(r["id"]), str(r["objectKey"]), ""))
    return out


async def workshop_photos(workshop_id: str) -> list[Photo]:
    bind = Bind()
    where = clause(Scope(WORKSHOP, workshop_id), bind)
    rows = await db.query_raw(
        f'SELECT m."id", m."objectKey", m."caption" FROM "MediaFile" m WHERE {_SHOWN_IMAGE} AND {where} '
        f'AND {_NOT_COPIED} ORDER BY m."recordedAt", m."id" LIMIT {PHOTOS_SCAN_MAX}',
        *bind.values,
    )
    return [Photo(str(r["id"]), str(r["objectKey"]), text(r.get("caption"))) for r in rows]
