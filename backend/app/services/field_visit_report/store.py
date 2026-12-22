from __future__ import annotations

from datetime import UTC, datetime, timedelta
from typing import Any

from prisma.errors import UniqueViolationError

from app.core.db import db
from app.services.archive import cap
from prisma import Json

QUEUED = "QUEUED"
RUNNING = "RUNNING"
DONE = "DONE"
FAILED = "FAILED"
ATTEMPTS_MAX = 3
STALE_RUN_SECONDS = 20 * 60
RETRY_SECONDS = 60
ERROR_MAX_CHARS = 300
SOURCES = "sources"
REPORTS_DAILY_LIMIT = 5
REPORTS_SPENT = (
    "You have made {limit} field-visit reports today. Make another after midnight India time."
)
INTERRUPTED = "The report was interrupted three times. Make it again."

_CLAIM_SQL = (
    'UPDATE "FieldVisitReport" SET "status" = \'RUNNING\', "startedAt" = coalesce("startedAt", now()), '
    '"lockedAt" = now(), "lockedBy" = $1, "attempts" = "attempts" + 1, "updatedAt" = now() '
    'WHERE "id" = (SELECT "id" FROM "FieldVisitReport" WHERE "status" = \'QUEUED\' AND "runAfter" <= now() '
    'ORDER BY "createdAt" FOR UPDATE SKIP LOCKED LIMIT 1) RETURNING "id"'
)
_RECOVER_SQL = (
    'UPDATE "FieldVisitReport" SET "status" = CASE WHEN "attempts" >= $1 THEN \'FAILED\'::"QueuedJobStatus" '
    'ELSE \'QUEUED\'::"QueuedJobStatus" END, '
    '"error" = CASE WHEN "attempts" >= $1 THEN $2 ELSE "error" END, '
    '"finishedAt" = CASE WHEN "attempts" >= $1 THEN now() ELSE "finishedAt" END, '
    '"lockedAt" = NULL, "lockedBy" = NULL, "updatedAt" = now() '
    'WHERE "status" = \'RUNNING\' AND "lockedAt" < now() - make_interval(secs => $3::int)'
)


async def reports_today(user: Any, start: datetime, end: datetime) -> int:
    return await db.fieldvisitreport.count(
        where={"requestedById": cap.user_id(user), "createdAt": {"gte": start, "lt": end}}
    )


async def ensure_room(user: Any) -> None:
    await cap.ensure_daily_room(
        lambda start, end: reports_today(user, start, end),
        limit=REPORTS_DAILY_LIMIT,
        spent=REPORTS_SPENT.format(limit=REPORTS_DAILY_LIMIT),
    )


async def find_replay(user: Any, client_key: str | None) -> Any | None:
    if not client_key:
        return None
    return await db.fieldvisitreport.find_first(
        where={"requestedById": cap.user_id(user), "clientKey": client_key}
    )


async def create(
    *,
    workshop_id: str,
    requester: Any,
    questionnaire_id: str | None,
    fingerprint: str,
    sections: list[dict[str, Any]],
    outline: dict[str, Any],
    client_key: str | None,
) -> Any:
    data: dict[str, Any] = {
        "workshop": {"connect": {"id": workshop_id}},
        "requestedBy": {"connect": {"id": cap.user_id(requester)}},
        "inputFingerprint": fingerprint,
        "sections": Json(sections),
        "coverage": Json(outline),
        "clientKey": client_key,
    }
    if questionnaire_id:
        data["questionnaire"] = {"connect": {"id": questionnaire_id}}
    try:
        return await db.fieldvisitreport.create(data=data)
    except UniqueViolationError:
        replay = await find_replay(requester, client_key)
        if replay is None:
            raise
        return replay


async def claim(worker_id: str) -> str | None:
    rows = await db.query_raw(_CLAIM_SQL, worker_id)
    return str(rows[0]["id"]) if rows else None


async def recover() -> None:
    await db.execute_raw(_RECOVER_SQL, ATTEMPTS_MAX, INTERRUPTED, STALE_RUN_SECONDS)


async def save_sections(report_id: str, sections: list[dict[str, Any]], cost_usd: float) -> None:
    await db.fieldvisitreport.update(
        where={"id": report_id},
        data={"sections": Json(sections), "costUsd": cost_usd, "lockedAt": datetime.now(UTC)},
    )


async def save_coverage(report_id: str, coverage: dict[str, Any]) -> None:
    await db.fieldvisitreport.update(where={"id": report_id}, data={"coverage": Json(coverage)})


async def yield_turn(report_id: str) -> None:
    await db.execute_raw(
        'UPDATE "FieldVisitReport" SET "status" = \'QUEUED\', "attempts" = greatest("attempts" - 1, 0), '
        '"lockedAt" = NULL, "lockedBy" = NULL, "runAfter" = now(), "updatedAt" = now() '
        'WHERE "id" = $1 AND "status" = \'RUNNING\'',
        report_id,
    )


async def retry_later(
    report_id: str, message: str, *, final: str | None = None, wait_seconds: int | None = None
) -> None:
    row = await db.fieldvisitreport.find_unique(where={"id": report_id})
    if row is None:
        return
    if row.attempts >= ATTEMPTS_MAX:
        await fail(report_id, final or message)
        return
    delay = max(RETRY_SECONDS * row.attempts, wait_seconds or 0)
    await db.fieldvisitreport.update_many(
        where={"id": report_id, "status": RUNNING},
        data={
            "status": QUEUED,
            "error": message[:ERROR_MAX_CHARS],
            "lockedAt": None,
            "lockedBy": None,
            "runAfter": datetime.now(UTC) + timedelta(seconds=delay),
        },
    )


async def fail(report_id: str, message: str) -> None:
    await db.fieldvisitreport.update_many(
        where={"id": report_id, "status": {"in": [QUEUED, RUNNING]}},
        data={
            "status": FAILED,
            "error": message[:ERROR_MAX_CHARS],
            "lockedAt": None,
            "lockedBy": None,
            "finishedAt": datetime.now(UTC),
        },
    )


async def finish(report_id: str, data: dict[str, Any]) -> None:
    await db.fieldvisitreport.update_many(
        where={"id": report_id, "status": RUNNING},
        data={
            **data,
            "status": DONE,
            "error": None,
            "lockedAt": None,
            "lockedBy": None,
            "finishedAt": datetime.now(UTC),
        },
    )


async def recent_for(workshop_id: str, *, take: int) -> list[Any]:
    return await db.fieldvisitreport.find_many(
        where={"workshopId": workshop_id}, order=[{"createdAt": "desc"}, {"id": "desc"}], take=take
    )
