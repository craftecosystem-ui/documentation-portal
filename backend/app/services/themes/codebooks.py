from __future__ import annotations

from datetime import UTC, datetime
from typing import Any

from prisma.errors import UniqueViolationError

from app.core.db import db
from app.services import themes_portal
from app.services.themes import access, runs, scope as scopes
from app.services.themes.errors import conflict, invalid, not_found
from app.services.themes.schemas import CodebookCreate, CodebookPatch, ThemeCreate, ThemePatch
from app.services.themes.wire import iso, user_ref

LIST_MAX = 100
SCOPE_ID_SQL = 's."id"'
SCOPE_ID_COLUMN = 'c."scopeId"'
PALETTE: tuple[str, ...] = (
    "#7C3AED", "#0EA5E9", "#16A34A", "#F59E0B", "#DC2626",
    "#DB2777", "#0D9488", "#4F46E5", "#CA8A04", "#64748B",
)
STALE = "This codebook changed since you opened it. Reload and try again."
ARCHIVED = "This codebook is archived. Restore it to change its themes."
DUPLICATE = "This codebook already has a theme with that name."
SEED_MISSING = "That questionnaire can't be found."
NESTED_PARENT = "Themes nest one level: choose a top-level theme as the parent."
HAS_CHILDREN = "A theme with sub-themes can't be nested under another theme."
CROSS_CODEBOOK = "The parent theme must be in the same codebook."


def theme_view(theme: Any, counts: dict[str, dict[str, int]]) -> dict[str, Any]:
    return {
        "id": theme.id,
        "codebookId": theme.codebookId,
        "parentId": theme.parentId,
        "name": theme.name,
        "description": theme.description,
        "colour": theme.colour,
        "sortOrder": theme.sortOrder,
        "sourceSectionId": theme.sourceSectionId,
        "retired": theme.retiredAt is not None,
        "counts": counts.get(theme.id, {"accepted": 0, "suggested": 0}),
    }


_COUNT_SQL = (
    'SELECT "themeId", "status"::text AS status, "mediaFileId", "answerId", count(*)::int AS n FROM "ThemeTag" '
    'WHERE "themeId" = ANY($1::text[]) AND "status" IN (\'ACCEPTED\', \'SUGGESTED\') GROUP BY 1, 2, 3, 4'
)


async def theme_counts(theme_ids: list[str], viewer: Any) -> dict[str, dict[str, int]]:
    if not theme_ids:
        return {}
    rows = await db.query_raw(_COUNT_SQL, theme_ids)
    media = await access.readable_media_ids([str(r["mediaFileId"]) for r in rows if r.get("mediaFileId")], viewer)
    answers = await access.readable_answer_ids([str(r["answerId"]) for r in rows if r.get("answerId")], viewer)
    counts: dict[str, dict[str, int]] = {}
    for r in rows:
        seen = str(r["mediaFileId"]) in media if r.get("mediaFileId") else str(r.get("answerId")) in answers
        if not seen:
            continue
        cell = counts.setdefault(str(r["themeId"]), {"accepted": 0, "suggested": 0})
        cell["accepted" if r["status"] == "ACCEPTED" else "suggested"] += int(r.get("n") or 0)
    return counts


def ordered(themes: list[Any]) -> list[Any]:
    tops = sorted((t for t in themes if not t.parentId), key=lambda t: (t.sortOrder, t.name.lower()))
    children: dict[str, list[Any]] = {}
    for theme in themes:
        if theme.parentId:
            children.setdefault(theme.parentId, []).append(theme)
    out: list[Any] = []
    for top in tops:
        out.append(top)
        out.extend(sorted(children.pop(top.id, []), key=lambda t: (t.sortOrder, t.name.lower())))
    for orphans in children.values():
        out.extend(sorted(orphans, key=lambda t: (t.sortOrder, t.name.lower())))
    return out


def codebook_view(codebook: Any, viewer: Any, *, label: str) -> dict[str, Any]:
    seed = getattr(codebook, "seedQuestionnaire", None)
    scope = scopes.of(codebook)
    return {
        "id": codebook.id,
        "title": codebook.title,
        "description": codebook.description,
        "scope": scope.kind,
        "scopeId": scope.id,
        "scopeLabel": label,
        "seedQuestionnaire": {"id": seed.id, "title": seed.title} if seed is not None else None,
        "archived": codebook.archivedAt is not None,
        "version": codebook.version,
        "createdBy": user_ref(getattr(codebook, "createdBy", None)),
        "createdAt": iso(codebook.createdAt),
        "updatedAt": iso(codebook.updatedAt),
        "canEdit": access.may_edit_codebook(viewer, codebook),
        "themeCount": len([t for t in getattr(codebook, "themes", None) or [] if t.retiredAt is None]),
    }


_INCLUDE = {"seedQuestionnaire": True, "createdBy": True, "themes": True}


async def load(codebook_id: str) -> Any:
    codebook = await db.themecodebook.find_unique(where={"id": codebook_id}, include=_INCLUDE)
    if codebook is None:
        raise not_found()
    return codebook


async def load_readable(codebook_id: str, viewer: Any) -> tuple[Any, str]:
    access.require_coder(viewer)
    codebook = await load(codebook_id)
    return codebook, await scopes.label(scopes.of(codebook), viewer)


async def applicable_scopes(media_id: str, candidates: list[scopes.Scope]) -> set[scopes.Scope]:
    narrow = [s for s in candidates if s.kind != scopes.REPOSITORY]
    found = {s for s in candidates if s.kind == scopes.REPOSITORY}
    if not narrow:
        return found
    arms = " OR ".join(
        f'(s."kind" = \'{kind}\' AND {scopes.media_clause_for(kind, "m", SCOPE_ID_SQL)})'
        for kind in sorted({s.kind for s in narrow})
    )
    rows = await db.query_raw(
        'SELECT s."kind", s."id" FROM unnest($1::text[], $2::text[]) AS s("kind", "id") '
        f'WHERE EXISTS (SELECT 1 FROM "MediaFile" m WHERE m."id" = $3 AND ({arms}))',
        [s.kind for s in narrow],
        [str(s.id) for s in narrow],
        media_id,
    )
    return found | {scopes.Scope(str(r["kind"]), str(r["id"])) for r in rows}


def _offset(cursor: str | None) -> int:
    try:
        return max(0, int(cursor or 0))
    except ValueError:
        return 0


async def _applicable_ids(
    media_id: str, *, wanted: scopes.Scope | None, archived: bool, term: str, offset: int
) -> list[str]:
    bind = scopes.Bind()
    media = bind(media_id)
    arms = " OR ".join(
        f'(c."scope"::text = \'{kind}\' AND {scopes.media_clause_for(kind, "m", SCOPE_ID_COLUMN)})'
        for kind in scopes.kinds()
    )
    filters = "" if archived else ' AND c."archivedAt" IS NULL'
    if wanted is not None:
        filters += f' AND c."scope"::text = {bind(wanted.kind)} AND c."scopeId" IS NOT DISTINCT FROM {bind(wanted.id)}'
    if term:
        filters += f' AND c."title" ILIKE {bind(scopes.like_pattern(term))}'
    rows = await db.query_raw(
        f'SELECT c."id" FROM "ThemeCodebook" c JOIN "MediaFile" m ON m."id" = {media} '
        f'WHERE ({arms}){filters} ORDER BY c."updatedAt" DESC, c."id" ASC '
        f"OFFSET {bind(offset)} LIMIT {bind(LIST_MAX + 1)}",
        *bind.values,
    )
    return [str(r["id"]) for r in rows]


async def list_codebooks(
    viewer: Any,
    *,
    kind: str | None,
    scope_id: str | None,
    media_id: str | None,
    archived: bool,
    q: str | None = None,
    cursor: str | None = None,
) -> dict[str, Any]:
    access.require_coder(viewer)
    term = " ".join((q or "").split())
    offset = _offset(cursor)
    order = [{"updatedAt": "desc"}, {"id": "asc"}]
    wanted = scopes.checked(kind, scope_id) if kind else None
    if media_id:
        await access.require_media(media_id, viewer)
        ids = await _applicable_ids(media_id, wanted=wanted, archived=archived, term=term, offset=offset)
        found = await db.themecodebook.find_many(where={"id": {"in": ids[:LIST_MAX]}}, include=_INCLUDE, order=order)
        more = len(ids) > LIST_MAX
    else:
        where: dict[str, Any] = {} if archived else {"archivedAt": None}
        if term:
            where["title"] = {"contains": term, "mode": "insensitive"}
        if wanted is not None:
            where["scope"] = wanted.kind
            where["scopeId"] = wanted.id
        found = await db.themecodebook.find_many(
            where=where, include=_INCLUDE, order=order, skip=offset, take=LIST_MAX + 1
        )
        more = len(found) > LIST_MAX
        found = found[:LIST_MAX]
    labels = await scopes.labels([scopes.of(r) for r in found], viewer)
    return {
        "items": [codebook_view(r, viewer, label=labels[scopes.of(r)]) for r in found if scopes.of(r) in labels],
        "nextCursor": str(offset + LIST_MAX) if more else None,
        "scopes": scopes.kind_options(),
    }


async def detail(codebook_id: str, viewer: Any) -> dict[str, Any]:
    codebook, label = await load_readable(codebook_id, viewer)
    themes = ordered(list(codebook.themes or []))
    counts = await theme_counts([t.id for t in themes], viewer)
    return {
        **codebook_view(codebook, viewer, label=label),
        "themes": [theme_view(t, counts) for t in themes],
        "palette": list(PALETTE),
        "suggestionsEnabled": runs.enabled(),
        "recentRuns": await runs.recent_runs(codebook.id, viewer),
    }


def unique_names(titles: list[str]) -> list[str]:
    seen: set[str] = set()
    out: list[str] = []
    for index, title in enumerate(titles, start=1):
        base = (" ".join(title.split()) or f"Section {index}")[:76]
        name, n = base, 2
        while name.lower() in seen:
            name = f"{base} ({n})"
            n += 1
        seen.add(name.lower())
        out.append(name)
    return out


async def create(body: CodebookCreate, viewer: Any) -> dict[str, Any]:
    access.require_coder(viewer)
    scope = scopes.checked(body.scope, body.scopeId)
    await scopes.label(scope, viewer)
    sections: list[dict[str, Any]] = []
    if body.seedQuestionnaireId:
        if await themes_portal.questionnaire_title(body.seedQuestionnaireId, viewer) is None:
            raise invalid(SEED_MISSING)
        sections = await themes_portal.active_sections(body.seedQuestionnaireId)
    names = unique_names([s["title"] for s in sections])
    uid = access.user_id(viewer)
    async with db.tx() as tx:
        codebook = await tx.themecodebook.create(
            data={
                "title": " ".join(body.title.split()),
                "description": body.description,
                "scope": scope.kind,
                "scopeId": scope.id,
                "seedQuestionnaireId": body.seedQuestionnaireId,
                "createdById": uid,
            }
        )
        if sections:
            await tx.theme.create_many(
                data=[
                    {
                        "codebookId": codebook.id,
                        "name": name,
                        "sortOrder": index,
                        "colour": PALETTE[index % len(PALETTE)],
                        "sourceSectionId": section["id"],
                        "createdById": uid,
                    }
                    for index, (section, name) in enumerate(zip(sections, names, strict=True))
                ]
            )
    return await detail(codebook.id, viewer)


async def patch(codebook_id: str, body: CodebookPatch, viewer: Any) -> dict[str, Any]:
    codebook, _label = await load_readable(codebook_id, viewer)
    access.require_codebook_editor(viewer, codebook)
    data: dict[str, Any] = {"version": {"increment": 1}}
    if body.title is not None:
        data["title"] = " ".join(body.title.split())
    if "description" in body.model_fields_set:
        data["description"] = body.description
    if body.archived is not None:
        data["archivedAt"] = datetime.now(UTC) if body.archived else None
    changed = await db.themecodebook.update_many(where={"id": codebook.id, "version": body.version}, data=data)
    if not changed:
        raise conflict("STALE_VERSION", STALE)
    return await detail(codebook.id, viewer)


async def _editable_codebook(codebook_id: str, viewer: Any) -> Any:
    codebook, _label = await load_readable(codebook_id, viewer)
    access.require_codebook_editor(viewer, codebook)
    if codebook.archivedAt is not None:
        raise conflict("ARCHIVED", ARCHIVED)
    return codebook


def _check_parent(codebook: Any, parent_id: str, *, theme: Any = None) -> None:
    parent = next((t for t in codebook.themes or [] if t.id == parent_id), None)
    if parent is None:
        raise invalid(CROSS_CODEBOOK)
    if parent.parentId or (theme is not None and parent.id == theme.id):
        raise invalid(NESTED_PARENT)
    if theme is not None and any(t.parentId == theme.id for t in codebook.themes or []):
        raise invalid(HAS_CHILDREN)


async def create_theme(codebook_id: str, body: ThemeCreate, viewer: Any) -> dict[str, Any]:
    codebook = await _editable_codebook(codebook_id, viewer)
    parent_id = (body.parentId or "").strip() or None
    if parent_id:
        _check_parent(codebook, parent_id)
    themes = list(codebook.themes or [])
    try:
        theme = await db.theme.create(
            data={
                "codebookId": codebook.id,
                "parentId": parent_id,
                "name": " ".join(body.name.split()),
                "description": body.description,
                "colour": body.colour or PALETTE[len(themes) % len(PALETTE)],
                "sortOrder": max((t.sortOrder for t in themes), default=-1) + 1,
                "createdById": access.user_id(viewer),
            }
        )
    except UniqueViolationError:
        raise conflict("DUPLICATE_NAME", DUPLICATE) from None
    return theme_view(theme, {})


async def patch_theme(theme_id: str, body: ThemePatch, viewer: Any) -> dict[str, Any]:
    access.require_coder(viewer)
    theme = await db.theme.find_unique(where={"id": theme_id})
    if theme is None:
        raise not_found()
    codebook = await _editable_codebook(theme.codebookId, viewer)
    fields = body.model_fields_set
    data: dict[str, Any] = {}
    if body.name is not None:
        data["name"] = " ".join(body.name.split())
    if "description" in fields:
        data["description"] = body.description
    if body.colour is not None:
        data["colour"] = body.colour
    if body.sortOrder is not None:
        data["sortOrder"] = body.sortOrder
    if "parentId" in fields:
        parent_id = (body.parentId or "").strip() or None
        if parent_id:
            _check_parent(codebook, parent_id, theme=theme)
        data["parentId"] = parent_id
    if body.retired is not None:
        data["retiredAt"] = datetime.now(UTC) if body.retired else None
    if not data:
        return theme_view(theme, await theme_counts([theme.id], viewer))
    try:
        updated = await db.theme.update(where={"id": theme.id}, data=data)
    except UniqueViolationError:
        raise conflict("DUPLICATE_NAME", DUPLICATE) from None
    return theme_view(updated, await theme_counts([theme.id], viewer))
