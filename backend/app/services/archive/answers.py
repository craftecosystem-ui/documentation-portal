from __future__ import annotations

from datetime import UTC, datetime
from typing import Any
from urllib.parse import quote

from app.core.db import db
from app.services import archive_portal
from app.services.archive import retrieval
from app.services.archive.cap import user_id
from app.services.archive.scope import Scope
from app.transcription.transcript import gemini
from app.transcription.transcript.archive_prompt import ArchiveResult, Plan
from prisma import Json

QUEUED = "QUEUED"
RUNNING = "RUNNING"
DONE = "DONE"
FAILED = "FAILED"
DELETED = "DELETED"
LIST_MAX = 50
SCOPE_SCAN_MAX = 1000
ERROR_MAX_CHARS = 300
TOMBSTONE_DAYS = 2


class AnswerNotFound(LookupError):
    pass


class AnswerForbidden(PermissionError):
    pass


class AnswerNotFinished(ValueError):
    pass


def _iso(value: Any) -> str | None:
    if not isinstance(value, datetime):
        return None
    return (value if value.tzinfo else value.replace(tzinfo=UTC)).isoformat()


async def create(
    *,
    asker: Any,
    scope: Scope,
    label: str,
    question: str,
    section_id: str | None,
    status: str,
) -> Any:
    running = status == RUNNING
    return await db.archiveanswer.create(
        data={
            "askedBy": {"connect": {"id": user_id(asker)}},
            "scopeKind": scope.kind,
            "scopeId": scope.id,
            "scopeIds": list(scope.ids),
            "scopeLabel": label,
            "sectionId": section_id,
            "question": question,
            "status": status,
            "attempts": 1 if running else 0,
            "startedAt": datetime.now(UTC) if running else None,
        }
    )


async def finish(
    answer_id: str, gathered: retrieval.Gathered, plan: Plan, result: ArchiveResult
) -> None:
    await db.archiveanswer.update_many(
        where={"id": answer_id, "status": RUNNING},
        data={
            "status": DONE,
            "covered": result.covered,
            "answer": result.answer,
            "citations": Json([c.as_json() for c in result.citations]),
            "sourceMediaIds": plan.media_ids,
            "recordingCount": len(plan.media_ids),
            "passageCount": len(plan.passages),
            "withheldCount": gathered.withheld,
            "truncated": gathered.truncated or plan.left_out > 0,
            "retrieval": gathered.retrieval,
            "model": result.model,
            "costUsd": float(result.cost_usd or 0.0),
            "error": None,
            "finishedAt": datetime.now(UTC),
        },
    )


async def fail(answer_id: str, message: str) -> None:
    await db.archiveanswer.update_many(
        where={"id": answer_id, "status": {"in": [QUEUED, RUNNING]}},
        data={
            "status": FAILED,
            "error": message[:ERROR_MAX_CHARS],
            "finishedAt": datetime.now(UTC),
        },
    )


async def requeue(answer_id: str) -> None:
    await db.archiveanswer.update_many(
        where={"id": answer_id, "status": RUNNING}, data={"status": QUEUED}
    )


async def tombstone(answer_id: str) -> None:
    await db.archiveanswer.update_many(
        where={"id": answer_id},
        data={
            "status": DELETED,
            "question": "",
            "answer": "",
            "scopeLabel": "",
            "citations": Json([]),
            "sourceMediaIds": [],
            "shared": False,
            "error": None,
        },
    )


async def purge_tombstones() -> None:
    await db.execute_raw(
        'DELETE FROM "ArchiveAnswer" WHERE "status" = $1 AND "createdAt" < now() - make_interval(days => $2::int)',
        DELETED,
        TOMBSTONE_DAYS,
    )


def _mine(row: Any, viewer: Any) -> bool:
    return row.askedById == user_id(viewer)


def _may_open(row: Any, viewer: Any, readable: set[str]) -> bool:
    if row.status == DELETED:
        return False
    if _mine(row, viewer) or archive_portal.is_content_admin(viewer):
        return True
    if not (row.shared and row.status == DONE):
        return False
    return all(m in readable for m in (row.sourceMediaIds or []))


async def _names(rows: list[Any]) -> dict[str, str]:
    ids = sorted({row.askedById for row in rows})
    if not ids:
        return {}
    users = await db.user.find_many(where={"id": {"in": ids}})
    return {u.id: u.name for u in users}


def _cited(row: Any) -> list[dict[str, Any]]:
    return [c for c in (row.citations or []) if isinstance(c, dict) and c.get("mediaId")]


def open_path(media_id: str, start_ms: int) -> str:
    return f"/media/{quote(media_id, safe='')}?t={max(0, start_ms) // 1000}"


def _citations(
    row: Any, recs: dict[str, dict[str, Any]], readable: set[str]
) -> list[dict[str, Any]]:
    out = []
    for item in _cited(row):
        media_id = str(item["mediaId"])
        if media_id not in readable or media_id not in recs:
            continue
        rec = recs[media_id]
        start = int(item.get("startMs") or 0)
        out.append(
            {
                "mediaId": media_id,
                "turnId": item.get("turnId"),
                "startMs": start,
                "endMs": max(int(item.get("endMs") or 0), start),
                "quote": item.get("quote"),
                "openPath": open_path(media_id, start),
                "recording": {
                    "title": rec["title"],
                    "recorded": rec["recorded"],
                    "mediaType": rec["mediaType"],
                },
            }
        )
    return out


def _view(
    row: Any,
    viewer: Any,
    *,
    recs: dict[str, dict[str, Any]],
    readable: set[str],
    names: dict[str, str],
    sees_spend: bool,
) -> dict[str, Any]:
    mine = _mine(row, viewer)
    return {
        "id": row.id,
        "status": row.status,
        "scope": {
            "kind": row.scopeKind,
            "id": row.scopeId,
            "ids": list(row.scopeIds or []),
            "label": row.scopeLabel,
        },
        "sectionId": row.sectionId,
        "question": row.question,
        "covered": bool(row.covered),
        "answer": row.answer,
        "citations": _citations(row, recs, readable),
        "recordings": row.recordingCount,
        "passages": row.passageCount,
        "withheld": row.withheldCount,
        "truncated": bool(row.truncated),
        "retrieval": row.retrieval,
        "model": gemini.display_name(row.model) if row.model else None,
        "costUsd": round(float(row.costUsd or 0.0), 4) if sees_spend else None,
        "shared": bool(row.shared),
        "mine": mine,
        "askedBy": {"id": row.askedById, "name": names.get(row.askedById, "")},
        "askedAt": _iso(row.createdAt),
        "finishedAt": _iso(row.finishedAt),
        "error": row.error if row.status == FAILED else None,
        "canShare": mine and row.status == DONE,
        "canDelete": mine or archive_portal.is_content_admin(viewer),
    }


async def _readable(rows: list[Any], viewer: Any) -> set[str]:
    wanted = {m for row in rows for m in (row.sourceMediaIds or [])}
    wanted |= {str(c["mediaId"]) for row in rows for c in _cited(row)}
    return await retrieval.readable_ids_of(sorted(wanted), viewer)


async def _views(rows: list[Any], viewer: Any, readable: set[str]) -> list[dict[str, Any]]:
    recs = await retrieval.recordings(
        sorted({str(c["mediaId"]) for row in rows for c in _cited(row)})
    )
    names = await _names(rows)
    sees_spend = archive_portal.may_see_spend(viewer)
    return [
        _view(row, viewer, recs=recs, readable=readable, names=names, sees_spend=sees_spend)
        for row in rows
    ]


async def view_of(row: Any, viewer: Any) -> dict[str, Any]:
    readable = await _readable([row], viewer)
    if not _may_open(row, viewer, readable):
        raise AnswerNotFound(row.id)
    return (await _views([row], viewer, readable))[0]


async def get(viewer: Any, answer_id: str) -> dict[str, Any]:
    row = await db.archiveanswer.find_unique(where={"id": answer_id})
    if row is None:
        raise AnswerNotFound(answer_id)
    return await view_of(row, viewer)


ORDER = [{"createdAt": "desc"}, {"id": "desc"}]


async def list_mine(viewer: Any, *, cursor: str | None, limit: int) -> dict[str, Any]:
    size = max(1, min(int(limit), LIST_MAX))
    where = {"askedById": user_id(viewer), "status": {"not": DELETED}}
    args: dict[str, Any] = {"where": where, "order": ORDER, "take": size + 1}
    if cursor:
        args["cursor"] = {"id": cursor}
        args["skip"] = 1
    rows = await db.archiveanswer.find_many(**args)
    total = await db.archiveanswer.count(where=where)
    shown = rows[:size]
    readable = await _readable(shown, viewer)
    return {
        "items": await _views(shown, viewer, readable),
        "nextCursor": shown[-1].id if len(rows) > size and shown else None,
        "total": total,
        "capped": False,
    }


def _window(rows: list[Any], cursor: str | None, size: int) -> tuple[list[Any], str | None]:
    start = 0
    if cursor:
        ids = [row.id for row in rows]
        start = ids.index(cursor) + 1 if cursor in ids else len(rows)
    page = rows[start : start + size]
    more = start + size < len(rows)
    return page, (page[-1].id if more and page else None)


async def list_for_scope(
    viewer: Any, *, scope_kind: str, scope_id: str, cursor: str | None, limit: int
) -> dict[str, Any]:
    size = max(1, min(int(limit), LIST_MAX))
    where: dict[str, Any] = {
        "scopeKind": scope_kind,
        "scopeId": scope_id,
        "status": {"not": DELETED},
        "OR": [{"askedById": user_id(viewer)}, {"shared": True, "status": DONE}],
    }
    rows = await db.archiveanswer.find_many(where=where, order=ORDER, take=SCOPE_SCAN_MAX + 1)
    capped = len(rows) > SCOPE_SCAN_MAX
    rows = rows[:SCOPE_SCAN_MAX]
    readable = await _readable(rows, viewer)
    openable = [row for row in rows if _may_open(row, viewer, readable)]
    shown, next_cursor = _window(openable, cursor, size)
    return {
        "items": await _views(shown, viewer, readable),
        "nextCursor": next_cursor,
        "total": len(openable),
        "capped": capped,
    }


async def _owned(viewer: Any, answer_id: str, *, admin_may: bool) -> Any:
    row = await db.archiveanswer.find_unique(where={"id": answer_id})
    if row is None or row.status == DELETED:
        raise AnswerNotFound(answer_id)
    if _mine(row, viewer) or (admin_may and archive_portal.is_content_admin(viewer)):
        return row
    await view_of(row, viewer)
    raise AnswerForbidden(answer_id)


async def set_shared(viewer: Any, answer_id: str, shared: bool) -> dict[str, Any]:
    row = await _owned(viewer, answer_id, admin_may=False)
    if shared and row.status != DONE:
        raise AnswerNotFinished(answer_id)
    updated = await db.archiveanswer.update(where={"id": row.id}, data={"shared": bool(shared)})
    return await view_of(updated, viewer)


async def delete(viewer: Any, answer_id: str) -> None:
    row = await _owned(viewer, answer_id, admin_may=True)
    await tombstone(row.id)
