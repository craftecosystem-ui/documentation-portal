from datetime import UTC, datetime, timedelta
from typing import Any, Literal

from fastapi import APIRouter, Depends, HTTPException, Query, Request, status
from fastapi.security import HTTPAuthorizationCredentials
from pydantic import Field

from app.core import deps
from app.core.deps import require_usage_reader
from app.scale.rate_limit import _TokenBuckets, client_address
from app.schemas.common import APIModel
from app.services import screen_events, screen_reports, usage

router = APIRouter(prefix="/usage/screen-events", tags=["usage"])

BATCHES_PER_MINUTE = 30

DEFAULT_WINDOW = timedelta(days=30)

_batches = _TokenBuckets(capacity=BATCHES_PER_MINUTE, refill_per_second=BATCHES_PER_MINUTE / 60.0)


class ScreenEventBody(APIModel):
    id: str = Field(min_length=1, max_length=64)
    screen: str = Field(min_length=1, max_length=96)
    action: str = Field(min_length=1, max_length=32)
    durationMs: int | None = None
    at: datetime


class ScreenEventBatchBody(APIModel):
    client: Literal["web", "android"]
    appVersion: str | None = Field(default=None, max_length=64)
    events: list[ScreenEventBody] = Field(max_length=screen_events.MAX_EVENTS_PER_BATCH)


async def signed_in_or_none(
    credentials: HTTPAuthorizationCredentials | None = Depends(deps.bearer_scheme),
) -> Any | None:
    if credentials is None:
        return None
    return await deps._user_from_bearer(credentials, allowed_scopes=frozenset())


def _bad_request(exc: Exception) -> HTTPException:
    return HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc))


def _window(raw_from: datetime | None, raw_to: datetime | None) -> tuple[datetime, datetime]:
    until = raw_to if raw_to is not None else datetime.now(UTC)
    until = until if until.tzinfo is not None else until.replace(tzinfo=UTC)
    since = raw_from if raw_from is not None else until - DEFAULT_WINDOW
    since = since if since.tzinfo is not None else since.replace(tzinfo=UTC)
    return since, until


@router.post("")
async def record_screen_events(
    request: Request,
    payload: ScreenEventBatchBody,
    user: Any | None = Depends(signed_in_or_none),
) -> dict[str, Any]:
    sent = usage.normalise_client_app(request.headers.get(usage.CLIENT_APP_HEADER))
    if sent != payload.client:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=f"client says {payload.client} but the X-Client-App header says {sent}.",
        )
    identity = f"user:{user.id}" if user is not None else client_address(request.scope)
    allowed, wait = _batches.take(identity)
    if not allowed:
        raise HTTPException(
            status_code=status.HTTP_429_TOO_MANY_REQUESTS,
            detail="Too many screen-event batches. Send them together, less often.",
            headers={"Retry-After": str(max(1, round(wait)))},
        )
    events = [
        screen_events.ScreenEventIn(
            id=event.id.strip().lower(),
            screen=event.screen.strip(),
            action=event.action.strip(),
            at=event.at,
            duration_ms=event.durationMs,
        )
        for event in payload.events
    ]
    try:
        outcome = await screen_events.record_batch(
            user=user, client=payload.client, app_version=payload.appVersion, events=events
        )
    except screen_events.ScreenEventRefusal as exc:
        raise _bad_request(exc) from exc
    return {
        "recorded": outcome.recorded,
        "accepted": outcome.accepted,
        "duplicates": outcome.duplicates,
        "refused": outcome.refused,
    }


@router.get("/screens")
async def screens(
    raw_from: datetime | None = Query(default=None, alias="from"),
    raw_to: datetime | None = Query(default=None, alias="to"),
    client: str = Query(default="all"),
    cursor: str | None = Query(default=None),
    _: Any = Depends(require_usage_reader),
) -> dict[str, Any]:
    since, until = _window(raw_from, raw_to)
    try:
        return await screen_reports.screens_report(
            since,
            until,
            client=screen_reports.checked_client(client),
            cursor=screen_reports.checked_cursor(cursor),
        )
    except usage.UsageRuleViolation as exc:
        raise _bad_request(exc) from exc


@router.get("/actions")
async def actions(
    raw_from: datetime | None = Query(default=None, alias="from"),
    raw_to: datetime | None = Query(default=None, alias="to"),
    client: str = Query(default="all"),
    screen: str | None = Query(default=None),
    _: Any = Depends(require_usage_reader),
) -> dict[str, Any]:
    since, until = _window(raw_from, raw_to)
    try:
        return await screen_reports.actions_report(
            since,
            until,
            client=screen_reports.checked_client(client),
            screen=screen_reports.checked_screen(screen),
        )
    except usage.UsageRuleViolation as exc:
        raise _bad_request(exc) from exc


@router.get("/timeline")
async def timeline(
    raw_from: datetime | None = Query(default=None, alias="from"),
    raw_to: datetime | None = Query(default=None, alias="to"),
    bucket: str = Query(default="day"),
    client: str = Query(default="all"),
    screen: str | None = Query(default=None),
    _: Any = Depends(require_usage_reader),
) -> dict[str, Any]:
    since, until = _window(raw_from, raw_to)
    try:
        return await screen_reports.timeline_report(
            since,
            until,
            bucket=bucket,
            client=screen_reports.checked_client(client),
            screen=screen_reports.checked_screen(screen),
        )
    except usage.UsageRuleViolation as exc:
        raise _bad_request(exc) from exc
