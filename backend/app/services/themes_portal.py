from __future__ import annotations

from typing import Any

from app.core.db import db
from app.services.records import contains

SCOPE_KINDS: tuple[str, ...] = ()

_SECTIONS_SQL = (
    'SELECT "id", "title", "sortOrder" FROM "QuestionnaireSection" WHERE "questionnaireId" = $1 AND "isActive" '
    'ORDER BY "sortOrder", "id"'
)


async def scope_label(kind: str, scope_id: str, viewer: Any) -> str | None:
    return None


async def scope_labels(kind: str, ids: list[str], viewer: Any) -> dict[str, str]:
    return {}


def media_clause(kind: str, alias: str, one: str) -> str:
    return "FALSE"


def answer_clause(kind: str, one: str) -> str:
    return "FALSE"


async def export_fields(kind: str, scope_id: str) -> dict[str, Any]:
    return {}


async def scope_options(kind: str, text: str, limit: int, viewer: Any) -> list[dict[str, Any]]:
    return []


async def questionnaire_options(text: str, limit: int, viewer: Any) -> list[dict[str, Any]]:
    where: dict[str, Any] = {"deletedAt": None}
    if text:
        where["title"] = contains(text)
    rows = await db.questionnaire.find_many(where=where, order=[{"sortOrder": "asc"}, {"title": "asc"}], take=limit)
    return [{"id": r.id, "label": r.title, "sub": None} for r in rows]


async def questionnaire_title(questionnaire_id: str, viewer: Any) -> str | None:
    row = await db.questionnaire.find_first(where={"id": questionnaire_id, "deletedAt": None})
    return str(row.title or "").strip() if row is not None else None


async def active_sections(questionnaire_id: str) -> list[dict[str, Any]]:
    rows = await db.query_raw(_SECTIONS_SQL, questionnaire_id)
    return [{"id": str(r["id"]), "title": str(r.get("title") or "").strip()} for r in rows]
