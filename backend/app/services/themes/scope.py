from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from app.core.db import db
from app.services import themes_portal
from app.services.themes.errors import invalid, not_found

REPOSITORY = "REPOSITORY"
WORKSHOP = "WORKSHOP"
DESIGN_WORKSHOP = "DESIGN_WORKSHOP"
CRAFT = "CRAFT"
QUESTIONNAIRE = "QUESTIONNAIRE"
SHARED_KINDS: tuple[str, ...] = (REPOSITORY, WORKSHOP, CRAFT)
REPOSITORY_LABEL = "Whole repository"
OPTIONS_MAX = 30
SEARCH_MAX = 60

ENTITY: dict[str, str] = {
    REPOSITORY: "Dataset",
    WORKSHOP: "Workshop",
    DESIGN_WORKSHOP: "Workshop",
    CRAFT: "Craft",
}


@dataclass(frozen=True)
class Scope:
    kind: str
    id: str | None = None


class Bind:
    def __init__(self) -> None:
        self.values: list[Any] = []

    def __call__(self, value: Any) -> str:
        self.values.append(value)
        return f"${len(self.values)}"


def kinds() -> tuple[str, ...]:
    return SHARED_KINDS + tuple(themes_portal.SCOPE_KINDS)


KIND_LABELS: dict[str, str] = {
    REPOSITORY: REPOSITORY_LABEL,
    WORKSHOP: "Workshop",
    DESIGN_WORKSHOP: "Design workshop",
    CRAFT: "Craft",
}


def kind_options() -> list[dict[str, str]]:
    return [{"kind": k, "label": KIND_LABELS[k]} for k in kinds()]


def checked(kind: str, scope_id: str | None) -> Scope:
    if kind not in kinds():
        raise invalid("Choose what this codebook covers.")
    one = (scope_id or "").strip() or None
    if kind == REPOSITORY:
        return Scope(REPOSITORY, None)
    if one is None:
        raise invalid("Choose the record this codebook covers.")
    return Scope(kind, one)


def of(codebook: Any) -> Scope:
    return Scope(str(getattr(codebook.scope, "value", codebook.scope)), codebook.scopeId)


_LABEL_SQL: dict[str, str] = {
    WORKSHOP: 'SELECT "id", "title" AS label FROM "Workshop" WHERE "id" = ANY($1::text[])',
    CRAFT: 'SELECT "id", "name" AS label FROM "Craft" WHERE "id" = ANY($1::text[])',
}


async def label(scope: Scope, viewer: Any) -> str:
    if scope.kind == REPOSITORY:
        return REPOSITORY_LABEL
    if scope.kind in _LABEL_SQL:
        rows = await db.query_raw(_LABEL_SQL[scope.kind], [scope.id])
        if not rows:
            raise not_found()
        return str(rows[0].get("label") or "").strip()
    found = await themes_portal.scope_label(scope.kind, str(scope.id), viewer)
    if found is None:
        raise not_found()
    return found


async def labels(scopes: list[Scope], viewer: Any) -> dict[Scope, str]:
    out: dict[Scope, str] = {s: REPOSITORY_LABEL for s in scopes if s.kind == REPOSITORY}
    by_kind: dict[str, list[str]] = {}
    for s in scopes:
        if s.kind != REPOSITORY and s.id:
            by_kind.setdefault(s.kind, []).append(s.id)
    for kind, ids in by_kind.items():
        unique = list(dict.fromkeys(ids))
        if kind in _LABEL_SQL:
            rows = await db.query_raw(_LABEL_SQL[kind], unique)
            found = {str(r["id"]): str(r.get("label") or "").strip() for r in rows}
        else:
            found = await themes_portal.scope_labels(kind, unique, viewer)
        for one in unique:
            if one in found:
                out[Scope(kind, one)] = found[one]
    return out


def media_clause(scope: Scope, bind: Bind, alias: str = "m") -> str:
    if scope.kind == REPOSITORY:
        return "TRUE"
    return media_clause_for(scope.kind, alias, bind(scope.id))


def media_clause_for(kind: str, alias: str, one: str) -> str:
    m = alias
    if kind == REPOSITORY:
        return "TRUE"
    if kind == WORKSHOP:
        return (
            f"({m}.\"workshopId\" = {one} OR (lower(coalesce({m}.\"linkedRecordType\", '')) = 'workshop' "
            f'AND {m}."linkedRecordId" = {one}) OR {m}."questionnaireInterviewId" IN (SELECT qi."id" FROM '
            f'"QuestionnaireInterview" qi WHERE qi."workshopId" = {one} AND qi."deletedAt" IS NULL))'
        )
    if kind == CRAFT:
        return (
            f'({m}."craftId" = {one} OR {m}."artisanId" IN (SELECT ca."id" FROM "Artisan" ca WHERE ca."craftId" = {one}) '
            f'OR {m}."questionnaireInterviewId" IN (SELECT qa."interviewId" FROM "QuestionnaireInterviewArtisan" qa '
            f'JOIN "Artisan" ca ON ca."id" = qa."artisanId" WHERE ca."craftId" = {one}))'
        )
    return themes_portal.media_clause(kind, m, one)


def answer_clause(scope: Scope, bind: Bind) -> str:
    if scope.kind == REPOSITORY:
        return "TRUE"
    one = bind(scope.id)
    if scope.kind == WORKSHOP:
        return f'si."workshopId" = {one}'
    if scope.kind == CRAFT:
        return f'a."artisanId" IN (SELECT ca."id" FROM "Artisan" ca WHERE ca."craftId" = {one})'
    return themes_portal.answer_clause(scope.kind, one)


async def export_fields(scope: Scope, codebook_title: str) -> dict[str, Any]:
    entity = ENTITY[scope.kind]
    if scope.kind == REPOSITORY:
        return {"entity": entity, "subject": codebook_title}
    if scope.kind == WORKSHOP:
        rows = await db.query_raw('SELECT "title", "place" FROM "Workshop" WHERE "id" = $1', scope.id)
        row = rows[0] if rows else {}
        return {"entity": entity, "place": row.get("place"), "subject": row.get("title")}
    if scope.kind == CRAFT:
        rows = await db.query_raw('SELECT "name" FROM "Craft" WHERE "id" = $1', scope.id)
        return {"entity": entity, "craft": (rows[0] if rows else {}).get("name")}
    return {"entity": entity, **await themes_portal.export_fields(scope.kind, str(scope.id))}


def search_text(q: str | None) -> str:
    return " ".join(str(q or "").split())[:SEARCH_MAX]


def like_pattern(text: str) -> str:
    escaped = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    return f"%{escaped}%"


_OPTION_SQL: dict[str, str] = {
    WORKSHOP: (
        'SELECT "id", "title" AS label, "place" AS sub FROM "Workshop" WHERE "title" ILIKE $1 '
        'ORDER BY "startDate" DESC NULLS LAST, "title" LIMIT $2'
    ),
    CRAFT: 'SELECT "id", "name" AS label, NULL AS sub FROM "Craft" WHERE "name" ILIKE $1 ORDER BY "name" LIMIT $2',
}


async def options(kind: str, q: str | None, viewer: Any) -> list[dict[str, Any]]:
    text = search_text(q)
    if kind == QUESTIONNAIRE:
        rows = await themes_portal.questionnaire_options(text, OPTIONS_MAX, viewer)
    elif kind in _OPTION_SQL:
        rows = await db.query_raw(_OPTION_SQL[kind], like_pattern(text), OPTIONS_MAX)
    elif kind in themes_portal.SCOPE_KINDS:
        rows = await themes_portal.scope_options(kind, text, OPTIONS_MAX, viewer)
    else:
        raise invalid("Choose a workshop, craft or questionnaire.")
    return [
        {"id": str(r["id"]), "label": str(r.get("label") or "").strip(), "sub": (str(r["sub"]).strip() or None) if r.get("sub") else None}
        for r in rows
    ]
