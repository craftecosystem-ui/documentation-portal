from __future__ import annotations

from typing import Any

from app.core.db import db
from app.questionnaire.common import iso
from app.services import archive_portal
from app.services.archive import retrieval
from app.services.archive.cap import user_id
from app.services.field_visit_report import files, store

PAGE_SIZE = 20
SCAN_SIZE = 50
ORDER = [{"createdAt": "desc"}, {"id": "desc"}]


async def _names(rows: list[Any]) -> dict[str, str]:
    ids = sorted({row.requestedById for row in rows if row.requestedById})
    if not ids:
        return {}
    users = await db.user.find_many(where={"id": {"in": ids}})
    return {u.id: u.name for u in users}


def _coverage(row: Any) -> dict[str, Any] | None:
    return row.coverage if isinstance(row.coverage, dict) else None


def _ids(value: Any) -> list[str]:
    return [str(m) for m in value] if isinstance(value, list) else []


def _sources(row: Any) -> list[str] | None:
    found = (_coverage(row) or {}).get(store.SOURCES)
    return _ids(found) if isinstance(found, list) else None


def _entries(row: Any) -> list[dict[str, Any]]:
    return [e for e in (row.sections or []) if isinstance(e, dict)]


def _cited(row: Any) -> set[str]:
    return {
        str(c["mediaId"])
        for e in _entries(row)
        for c in e.get("citations") or []
        if isinstance(c, dict) and c.get("mediaId")
    }


async def readable_of(rows: list[Any], viewer: Any) -> set[str]:
    wanted: set[str] = set()
    for row in rows:
        wanted |= set(_sources(row) or []) | _cited(row) | set(_ids((_coverage(row) or {}).get("photoIds")))
    return await retrieval.readable_ids_of(sorted(wanted), viewer)


def _owner_or_admin(row: Any, viewer: Any) -> bool:
    mine = bool(row.requestedById) and row.requestedById == user_id(viewer)
    return mine or archive_portal.is_content_admin(viewer)


def may_open(row: Any, viewer: Any, readable: set[str]) -> bool:
    if _owner_or_admin(row, viewer):
        return True
    if row.status != store.DONE:
        return False
    sources = _sources(row)
    return sources is not None and all(m in readable for m in sources)


def _progress(row: Any) -> dict[str, int] | None:
    sections = (_coverage(row) or {}).get("sections")
    if row.status in (store.DONE, store.FAILED) or sections is None:
        return None
    return {"done": len(row.sections or []), "total": len(sections)}


def _shown_coverage(row: Any, readable: set[str]) -> dict[str, Any] | None:
    found = _coverage(row)
    if found is None:
        return None
    out = {k: v for k, v in found.items() if k != store.SOURCES}
    if "photoIds" in out:
        out["photoIds"] = [m for m in _ids(out["photoIds"]) if m in readable]
    return out


def _shown_entry(entry: dict[str, Any], readable: set[str]) -> dict[str, Any]:
    citations = [
        c for c in entry.get("citations") or [] if isinstance(c, dict) and str(c.get("mediaId") or "") in readable
    ]
    return {**entry, "citations": citations}


def report_out(row: Any, names: dict[str, str], readable: set[str], *, detail: bool = False) -> dict[str, Any]:
    done = row.status == store.DONE
    out: dict[str, Any] = {
        "id": row.id,
        "workshopId": row.workshopId,
        "status": row.status,
        "fileName": row.fileName if done else None,
        "fileSizeBytes": row.fileSizeBytes if done else None,
        "pageCount": row.pageCount if done else None,
        "warnings": list(row.warnings or []),
        "coverage": _shown_coverage(row, readable),
        "requestedBy": {"id": row.requestedById, "name": names.get(row.requestedById, "")}
        if row.requestedById
        else None,
        "createdAt": iso(row.createdAt),
        "finishedAt": iso(row.finishedAt),
        "error": row.error if row.status == store.FAILED else None,
        "formats": list(files.FORMATS) if done else [],
        "progress": _progress(row),
    }
    if detail:
        out["sections"] = [_shown_entry(e, readable) for e in _entries(row)]
    return out


async def opened(row: Any, viewer: Any) -> dict[str, Any] | None:
    readable = await readable_of([row], viewer)
    if not may_open(row, viewer, readable):
        return None
    return report_out(row, await _names([row]), readable, detail=True)


async def openable(row: Any, viewer: Any) -> bool:
    if _owner_or_admin(row, viewer):
        return True
    return may_open(row, viewer, await readable_of([row], viewer))


async def page(workshop_id: str, viewer: Any, cursor: str | None) -> tuple[list[dict[str, Any]], str | None]:
    shown: list[Any] = []
    readable: set[str] = set()
    after = cursor
    while len(shown) <= PAGE_SIZE:
        query: dict[str, Any] = {"where": {"workshopId": workshop_id}, "order": ORDER, "take": SCAN_SIZE}
        if after:
            query["cursor"] = {"id": after}
            query["skip"] = 1
        rows = await db.fieldvisitreport.find_many(**query)
        seen = await readable_of(rows, viewer)
        readable |= seen
        shown += [r for r in rows if may_open(r, viewer, seen)]
        if len(rows) < SCAN_SIZE:
            break
        after = rows[-1].id
    more = len(shown) > PAGE_SIZE
    shown = shown[:PAGE_SIZE]
    names = await _names(shown)
    return [report_out(r, names, readable) for r in shown], (shown[-1].id if more and shown else None)
