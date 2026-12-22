from __future__ import annotations

import logging
from collections.abc import Awaitable, Callable
from datetime import UTC, datetime, time, timedelta, timezone
from typing import Any

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from app.core.db import db
from app.services import paid_ai_allowance

logger = logging.getLogger(__name__)

ASK_DAILY_LIMIT = 20
UNREADABLE_RETRY_SECONDS = 60
IST = timezone(timedelta(hours=5, minutes=30))
ASKS_SPENT = "You have asked {limit} questions today. Ask again after midnight India time."
UNREADABLE = "Today's count couldn't be read just now. Nothing was sent. Try again in a minute."


class ArchiveCapUnavailable(Exception):
    def __init__(self, detail: str, retry_after_seconds: int) -> None:
        super().__init__(detail)
        self.detail = detail
        self.retry_after_seconds = max(1, int(retry_after_seconds))


def day_window(now: datetime | None = None) -> tuple[datetime, datetime]:
    moment = (now or datetime.now(UTC)).astimezone(IST)
    start = datetime.combine(moment.date(), time.min, tzinfo=IST)
    return start.astimezone(UTC), (start + timedelta(days=1)).astimezone(UTC)


def seconds_to_midnight(now: datetime | None = None) -> int:
    moment = now or datetime.now(UTC)
    _start, end = day_window(moment)
    return max(1, int((end - moment.astimezone(UTC)).total_seconds()))


def user_id(user: Any) -> str:
    value = user.get("id") if isinstance(user, dict) else getattr(user, "id", None)
    return str(value or "")


async def ensure_daily_room(
    count: Callable[[datetime, datetime], Awaitable[int]],
    *,
    limit: int,
    spent: str,
    needed: int = 1,
) -> int:
    start, end = day_window()
    try:
        used = int(await count(start, end))
    except Exception as exc:  # noqa: BLE001 - an unreadable count refuses, never admits
        logger.warning("daily count unreadable (%s); refusing", type(exc).__name__)
        raise ArchiveCapUnavailable(UNREADABLE, UNREADABLE_RETRY_SECONDS) from None
    if used + max(1, int(needed)) > limit:
        raise ArchiveCapUnavailable(spent, seconds_to_midnight())
    return limit - used


async def asks_today(user: Any, start: datetime, end: datetime) -> int:
    return await db.archiveanswer.count(
        where={
            "askedById": user_id(user),
            "createdAt": {"gte": start, "lt": end},
            "OR": [{"status": {"not": "FAILED"}}, {"costUsd": {"gt": 0}}],
        }
    )


async def ensure_room(user: Any, *, needed: int = 1) -> int:
    return await ensure_daily_room(
        lambda start, end: asks_today(user, start, end),
        limit=ASK_DAILY_LIMIT,
        spent=ASKS_SPENT.format(limit=ASK_DAILY_LIMIT),
        needed=needed,
    )


async def take_allowance(user: Any) -> None:
    try:
        await paid_ai_allowance.take(paid_ai_allowance.TRANSCRIPT, user_id(user) or None)
    except paid_ai_allowance.AllowanceSpent as exc:
        raise ArchiveCapUnavailable(exc.message, exc.retry_after) from None


async def refund_allowance(user_or_id: Any) -> None:
    who = user_or_id if isinstance(user_or_id, str) else user_id(user_or_id)
    await paid_ai_allowance.refund(paid_ai_allowance.TRANSCRIPT, who or None)


async def cap_handler(_request: Request, exc: Exception) -> JSONResponse:
    seconds = int(getattr(exc, "retry_after_seconds", None) or UNREADABLE_RETRY_SECONDS)
    detail = getattr(exc, "detail", None) or str(exc)
    return JSONResponse(
        status_code=429,
        content={"detail": detail, "retryAfterSeconds": seconds},
        headers={"Retry-After": str(seconds), "Cache-Control": "no-store"},
    )


def install_handler(app: FastAPI) -> None:
    app.add_exception_handler(ArchiveCapUnavailable, cap_handler)
