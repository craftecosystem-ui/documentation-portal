from __future__ import annotations

from datetime import UTC, datetime
from typing import Any

from app.core.db import db
from app.services import archive_retrieval as retrieval, transcript_portal
from app.transcription.transcript import gemini
from app.transcription.transcript.archive import ArchiveResult, Plan
from prisma import Json

QUEUED = "QUEUED"
RUNNING = "RUNNING"
DONE = "DONE"
FAILED = "FAILED"
LIST_MAX = 50
ERROR_MAX_CHARS = 300


class AnswerNotFound(LookupError):
    pass


class AnswerForbidden(PermissionError):
    pass


def _id(user: Any) -> str:
    value = user.get("id") if isinstance(user, dict) else getattr(user, "id", None)
    return str(value or "")


def _iso(value: Any) -> str | None:
    if not isinstance(value, datetime):
        return None
    return (value if value.tzinfo else value.replace(tzinfo=UTC)).isoformat()


async def create(
    *,
    asker: Any,
    scope: retrieval.Scope,
    label: str,
    question: str,
    section_id: str | None,
    status: str,
) -> Any:
    return await db.archiveanswer.create(
        data={
            "askedBy": {"connect": {"id": _id(asker)}},
            "scopeKind": scope.kind,
            "scopeId": scope.id,
            "scopeIds": list(scope.ids),
            "scopeLabel": label,
            "sectionId": section_id,
            "question": question,
            "status": status,
            "startedAt": datetime.now(UTC) if status == RUNNING else None,
        }
    )


async def finish(
    answer_id: str, gathered: retrieval.Gathered, plan: Plan, result: ArchiveResult
) -> Any:
    return await db.archiveanswer.update(
        where={"id": answer_id},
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
    await db.archiveanswer.update(
        where={"id": answer_id},
        data={
            "status": FAILED,
            "error": message[:ERROR_MAX_CHARS],
            "finishedAt": datetime.now(UTC),
        },
    )


async def remove(answer_id: str) -> None:
    await db.archiveanswer.delete_many(where={"id": answer_id})


async def _readable_sources(rows: list[Any], viewer: Any) -> set[str]:
    wanted = sorted({m for row in rows for m in (row.sourceMediaIds or [])})
    return await retrieval.readable_ids_of(wanted, viewer)


def _may_open(row: Any, viewer: Any, readable: set[str]) -> bool:
    mine = row.askedById == _id(viewer)
    if not mine and not (row.shared and row.status == DONE):
        return False
    return all(m in readable for m in (row.sourceMediaIds or []))


async def _names(rows: list[Any]) -> dict[str, str]:
    ids = sorted({row.askedById for row in rows})
    if not ids:
        return {}
    users = await db.user.find_many(where={"id": {"in": ids}})
    return {u.id: u.name for u in users}


async def views(rows: list[Any], viewer: Any) -> list[dict[str, Any]]:
    readable = await _readable_sources(rows, viewer)
    kept = [row for row in rows if _may_open(row, viewer, readable)]
    cited = sorted(
        {c.get("mediaId") for row in kept for c in (row.citations or []) if isinstance(c, dict)}
    )
    recs = await retrieval.recordings([m for m in cited if m])
    names = await _names(kept)
    sees_spend = transcript_portal.may_see_spend(viewer)
    return [_view(row, viewer, recs, names, sees_spend=sees_spend) for row in kept]


def _view(
    row: Any,
    viewer: Any,
    recs: dict[str, dict[str, Any]],
    names: dict[str, str],
    *,
    sees_spend: bool,
) -> dict[str, Any]:
    citations = []
    for item in row.citations or []:
        if not isinstance(item, dict) or item.get("mediaId") not in recs:
            continue
        rec = recs[item["mediaId"]]
        citations.append(
            {
                "mediaId": item["mediaId"],
                "turnId": item.get("turnId"),
                "startMs": int(item.get("startMs") or 0),
                "quote": item.get("quote"),
                "recording": {
                    "title": rec["title"],
                    "recorded": rec["recorded"],
                    "mediaType": rec["mediaType"],
                },
            }
        )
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
        "citations": citations,
        "recordings": row.recordingCount,
        "passages": row.passageCount,
        "withheld": row.withheldCount,
        "truncated": bool(row.truncated),
        "retrieval": row.retrieval,
        "model": gemini.display_name(row.model) if row.model else None,
        "costUsd": round(float(row.costUsd or 0.0), 4) if sees_spend else None,
        "shared": bool(row.shared),
        "mine": row.askedById == _id(viewer),
        "askedBy": {"id": row.askedById, "name": names.get(row.askedById, "")},
        "askedAt": _iso(row.createdAt),
        "finishedAt": _iso(row.finishedAt),
        "error": row.error if row.status == FAILED else None,
    }


async def view_of(row: Any, viewer: Any) -> dict[str, Any]:
    found = await views([row], viewer)
    if not found:
        raise AnswerNotFound(row.id)
    return found[0]


async def get(viewer: Any, answer_id: str) -> dict[str, Any]:
    row = await db.archiveanswer.find_unique(where={"id": answer_id})
    if row is None:
        raise AnswerNotFound(answer_id)
    return await view_of(row, viewer)


async def _page(
    where: dict[str, Any], viewer: Any, cursor: str | None, limit: int
) -> dict[str, Any]:
    size = max(1, min(int(limit), LIST_MAX))
    args: dict[str, Any] = {
        "where": where,
        "order": [{"createdAt": "desc"}, {"id": "desc"}],
        "take": size + 1,
    }
    if cursor:
        args["cursor"] = {"id": cursor}
        args["skip"] = 1
    rows = await db.archiveanswer.find_many(**args)
    page = rows[:size]
    return {
        "items": await views(page, viewer),
        "nextCursor": page[-1].id if len(rows) > size else None,
    }


async def list_mine(viewer: Any, *, cursor: str | None, limit: int) -> dict[str, Any]:
    return await _page({"askedById": _id(viewer)}, viewer, cursor, limit)


async def list_for_scope(
    viewer: Any, scope: retrieval.Scope, *, cursor: str | None, limit: int
) -> dict[str, Any]:
    where: dict[str, Any] = {
        "scopeKind": scope.kind,
        "scopeId": scope.id,
        "OR": [{"askedById": _id(viewer)}, {"shared": True, "status": DONE}],
    }
    return await _page(where, viewer, cursor, limit)


async def _own(viewer: Any, answer_id: str, *, admin_may: bool) -> Any:
    row = await db.archiveanswer.find_unique(where={"id": answer_id})
    if row is None:
        raise AnswerNotFound(answer_id)
    if row.askedById == _id(viewer) or (admin_may and transcript_portal.is_admin(viewer)):
        return row
    if row.shared and row.status == DONE:
        raise AnswerForbidden(answer_id)
    raise AnswerNotFound(answer_id)


async def set_shared(viewer: Any, answer_id: str, shared: bool) -> dict[str, Any]:
    row = await _own(viewer, answer_id, admin_may=False)
    if row.status != DONE and shared:
        raise AnswerForbidden(answer_id)
    updated = await db.archiveanswer.update(where={"id": row.id}, data={"shared": bool(shared)})
    return await view_of(updated, viewer)


async def delete(viewer: Any, answer_id: str) -> None:
    row = await _own(viewer, answer_id, admin_may=True)
    await remove(row.id)
