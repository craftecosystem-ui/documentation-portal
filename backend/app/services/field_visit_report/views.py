from __future__ import annotations

from typing import Any

from app.core.db import db
from app.questionnaire.common import iso
from app.services.field_visit_report import files, store

PAGE_SIZE = 20


async def _names(rows: list[Any]) -> dict[str, str]:
    ids = sorted({row.requestedById for row in rows if row.requestedById})
    if not ids:
        return {}
    users = await db.user.find_many(where={"id": {"in": ids}})
    return {u.id: u.name for u in users}


def _progress(row: Any) -> dict[str, int] | None:
    sections = (row.coverage or {}).get("sections") if isinstance(row.coverage, dict) else None
    if row.status in (store.DONE, store.FAILED) or sections is None:
        return None
    return {"done": len(row.sections or []), "total": len(sections)}


def report_out(row: Any, names: dict[str, str], *, detail: bool = False) -> dict[str, Any]:
    done = row.status == store.DONE
    out: dict[str, Any] = {
        "id": row.id,
        "workshopId": row.workshopId,
        "status": row.status,
        "fileName": row.fileName if done else None,
        "fileSizeBytes": row.fileSizeBytes if done else None,
        "pageCount": row.pageCount if done else None,
        "warnings": list(row.warnings or []),
        "coverage": row.coverage if isinstance(row.coverage, dict) else None,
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
        out["sections"] = [e for e in (row.sections or []) if isinstance(e, dict)]
    return out


async def one(row: Any) -> dict[str, Any]:
    return report_out(row, await _names([row]), detail=True)


async def page(workshop_id: str, cursor: str | None) -> tuple[list[dict[str, Any]], str | None]:
    query: dict[str, Any] = {
        "where": {"workshopId": workshop_id},
        "order": [{"createdAt": "desc"}, {"id": "desc"}],
        "take": PAGE_SIZE + 1,
    }
    if cursor:
        query["cursor"] = {"id": cursor}
        query["skip"] = 1
    rows = await db.fieldvisitreport.find_many(**query)
    more = len(rows) > PAGE_SIZE
    rows = rows[:PAGE_SIZE]
    names = await _names(rows)
    return [report_out(r, names) for r in rows], (rows[-1].id if more and rows else None)
