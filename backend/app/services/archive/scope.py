from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from app.core.db import db
from app.services import archive_portal

WORKSHOP = "WORKSHOP"
DESIGN_WORKSHOP = "DESIGN_WORKSHOP"
CRAFT = "CRAFT"
ARTISAN = "ARTISAN"
INTERVIEWS = "INTERVIEWS"
RECORDINGS = "RECORDINGS"
ALL = "ALL"
SHARED_KINDS: tuple[str, ...] = (WORKSHOP, CRAFT, ARTISAN, INTERVIEWS, RECORDINGS, ALL)
ONE_ID_KINDS = frozenset({WORKSHOP, DESIGN_WORKSHOP, CRAFT, ARTISAN})
SCOPE_IDS_MAX = 200
IDS_MAX: dict[str, int] = {INTERVIEWS: SCOPE_IDS_MAX, RECORDINGS: SCOPE_IDS_MAX}
EVERYTHING_LABEL = "Everything you can read"


class UnknownScope(ValueError):
    pass


@dataclass(frozen=True)
class Scope:
    kind: str
    id: str | None = None
    ids: tuple[str, ...] = ()


class Bind:
    def __init__(self) -> None:
        self.values: list[Any] = []

    def __call__(self, value: Any) -> str:
        self.values.append(value)
        return f"${len(self.values)}"


def kinds() -> tuple[str, ...]:
    return SHARED_KINDS + tuple(archive_portal.SCOPE_KINDS)


def checked(scope: Scope) -> Scope:
    if scope.kind not in kinds():
        raise UnknownScope(scope.kind)
    if scope.kind in ONE_ID_KINDS:
        one = (scope.id or "").strip()
        if not one:
            raise UnknownScope(scope.kind)
        return Scope(scope.kind, one, ())
    if scope.kind in IDS_MAX:
        ids = tuple(dict.fromkeys(i.strip() for i in scope.ids if i and i.strip()))
        if not ids or len(ids) > IDS_MAX[scope.kind]:
            raise UnknownScope(scope.kind)
        return Scope(scope.kind, None, ids)
    return Scope(scope.kind, None, ())


def clause(scope: Scope, bind: Bind) -> str:
    kind = scope.kind
    if kind == ALL:
        return "TRUE"
    if kind == RECORDINGS:
        return f'm."id" = ANY({bind(list(scope.ids))}::text[])'
    if kind == INTERVIEWS:
        return f'm."questionnaireInterviewId" = ANY({bind(list(scope.ids))}::text[])'
    one = bind(scope.id)
    if kind == WORKSHOP:
        return (
            f"(m.\"workshopId\" = {one} OR (lower(coalesce(m.\"linkedRecordType\", '')) = 'workshop' "
            f'AND m."linkedRecordId" = {one}) OR m."questionnaireInterviewId" IN (SELECT qi."id" FROM '
            f'"QuestionnaireInterview" qi WHERE qi."workshopId" = {one} AND qi."deletedAt" IS NULL))'
        )
    if kind == ARTISAN:
        return (
            f"(m.\"artisanId\" = {one} OR (lower(coalesce(m.\"linkedRecordType\", '')) = 'artisan' "
            f'AND m."linkedRecordId" = {one}) OR m."questionnaireInterviewId" IN (SELECT qa."interviewId" '
            f'FROM "QuestionnaireInterviewArtisan" qa WHERE qa."artisanId" = {one}))'
        )
    if kind == CRAFT:
        return (
            f'(m."craftId" = {one} OR m."artisanId" IN (SELECT a."id" FROM "Artisan" a WHERE a."craftId" = {one}) '
            f'OR m."questionnaireInterviewId" IN (SELECT qa."interviewId" FROM "QuestionnaireInterviewArtisan" qa '
            f'JOIN "Artisan" a ON a."id" = qa."artisanId" WHERE a."craftId" = {one}))'
        )
    portal = archive_portal.scope_sql(kind, "m", bind, str(scope.id))
    if portal is None:
        raise UnknownScope(kind)
    return portal


_LABEL_SQL: dict[str, str] = {
    WORKSHOP: 'SELECT "title" AS label FROM "Workshop" WHERE "id" = $1',
    CRAFT: 'SELECT "name" AS label FROM "Craft" WHERE "id" = $1',
    ARTISAN: 'SELECT "name" AS label FROM "Artisan" WHERE "id" = $1',
}


def _count(ids: tuple[str, ...], one: str, many: str) -> str:
    return f"{len(ids)} {one if len(ids) == 1 else many}"


async def _interviews(ids: tuple[str, ...]) -> str:
    rows = await db.query_raw(
        'SELECT "id", "title" AS label FROM "QuestionnaireInterview" '
        'WHERE "id" = ANY($1::text[]) AND "deletedAt" IS NULL',
        list(ids),
    )
    if len(rows) != len(ids):
        raise UnknownScope(INTERVIEWS)
    if len(ids) == 1 and str(rows[0].get("label") or "").strip():
        return str(rows[0]["label"]).strip()
    return _count(ids, "interview", "interviews")


async def label(scope: Scope, viewer: Any) -> str:
    kind, one = scope.kind, scope.id
    if kind == ALL:
        return EVERYTHING_LABEL
    if kind == RECORDINGS:
        return _count(scope.ids, "recording", "recordings")
    if kind == INTERVIEWS:
        return await _interviews(scope.ids)
    if kind in _LABEL_SQL:
        rows = await db.query_raw(_LABEL_SQL[kind], one)
        if not rows:
            raise UnknownScope(kind)
        return str(rows[0].get("label") or "").strip()
    found = await archive_portal.scope_label(kind, str(one), viewer)
    if found is None:
        raise UnknownScope(kind)
    return found
