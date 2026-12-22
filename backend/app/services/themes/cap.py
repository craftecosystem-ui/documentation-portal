from __future__ import annotations

import logging
from datetime import UTC, datetime, time, timedelta, timezone

from fastapi.responses import JSONResponse

from app.core.db import db
from app.services import paid_ai_allowance
from app.services.themes.errors import CapRefused

logger = logging.getLogger(__name__)

RUNS_DAILY_LIMIT = 10
UNREADABLE_RETRY_SECONDS = 60
IST = timezone(timedelta(hours=5, minutes=30))
RUNS_SPENT = f"You have asked for theme suggestions {RUNS_DAILY_LIMIT} times today. Ask again after midnight India time."
UNREADABLE = "Today's count couldn't be read just now. Nothing was sent. Try again in a minute."


def day_window(now: datetime | None = None) -> tuple[datetime, datetime]:
    moment = (now or datetime.now(UTC)).astimezone(IST)
    start = datetime.combine(moment.date(), time.min, tzinfo=IST)
    return start.astimezone(UTC), (start + timedelta(days=1)).astimezone(UTC)


def seconds_to_midnight(now: datetime | None = None) -> int:
    moment = now or datetime.now(UTC)
    _start, end = day_window(moment)
    return max(1, int((end - moment.astimezone(UTC)).total_seconds()))


async def runs_today(user_id: str) -> int:
    start, end = day_window()
    return await db.themesuggestionrun.count(
        where={"requestedById": user_id, "createdAt": {"gte": start, "lt": end}}
    )


async def ensure_room(user_id: str) -> None:
    try:
        used = int(await runs_today(user_id))
    except Exception as exc:  # noqa: BLE001 - an unreadable count refuses, never admits
        logger.warning("theme suggestion count unreadable (%s); refusing", type(exc).__name__)
        raise CapRefused(UNREADABLE, UNREADABLE_RETRY_SECONDS) from None
    if used >= RUNS_DAILY_LIMIT:
        raise CapRefused(RUNS_SPENT, seconds_to_midnight())


async def take_allowance(user_id: str) -> None:
    try:
        await paid_ai_allowance.take(paid_ai_allowance.TRANSCRIPT, user_id or None)
    except paid_ai_allowance.AllowanceSpent as exc:
        raise CapRefused(exc.message, exc.retry_after) from None


async def refund_allowance(user_id: str | None) -> None:
    await paid_ai_allowance.refund(paid_ai_allowance.TRANSCRIPT, user_id or None)


def response(exc: CapRefused) -> JSONResponse:
    seconds = exc.retry_after_seconds
    return JSONResponse(
        status_code=429,
        content={"detail": exc.detail, "retryAfterSeconds": seconds},
        headers={"Retry-After": str(seconds), "Cache-Control": "no-store"},
    )
