from __future__ import annotations

import re
from collections import Counter
from collections.abc import Sequence
from dataclasses import dataclass, field
from datetime import UTC, datetime, timedelta
from typing import Any

from app.core.db import db
from app.services import usage
from app.services.screen_registry import (
    SCREEN_CLIENTS,
    VISIT_ACTIONS,
    ScreenRegistry,
    screen_registry,
)

MAX_EVENTS_PER_BATCH = 100

MAX_SIGNED_OUT_EVENTS = 10

MAX_VISIT_MS = 30 * 60 * 1000

MAX_EVENT_AGE = timedelta(days=60)

MAX_CLOCK_AHEAD = timedelta(minutes=15)

EVENT_ID_RE = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

APP_VERSION_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._+-]{0,39}$")


class ScreenEventRefusal(ValueError):
    pass


@dataclass(frozen=True, slots=True)
class ScreenEventIn:
    id: str
    screen: str
    action: str
    at: datetime
    duration_ms: int | None = None


@dataclass(frozen=True, slots=True)
class BatchOutcome:
    recorded: bool
    accepted: int
    duplicates: int
    refused: dict[str, int] = field(default_factory=dict)


def checked_app_version(raw: str | None) -> str | None:
    value = (raw or "").strip()
    return value if APP_VERSION_RE.match(value) else None


def refusal_of(event: ScreenEventIn, *, registry: ScreenRegistry, signed_in: bool, now: datetime) -> str | None:
    if not EVENT_ID_RE.match(event.id):
        return "eventIdNotUuid"
    screen = registry.find(event.screen)
    if screen is None:
        return "unknownScreen"
    if not signed_in and not screen.public:
        return "signedOutOnPrivateScreen"
    if event.action not in registry.actions:
        return "unknownAction"
    if event.at.tzinfo is None:
        return "timeWithoutZone"
    if event.at > now + MAX_CLOCK_AHEAD:
        return "timeInFuture"
    if event.at < now - MAX_EVENT_AGE:
        return "olderThanKept"
    if event.action in VISIT_ACTIONS:
        if event.duration_ms is None or event.duration_ms < 0:
            return "visitWithoutDuration"
    elif event.duration_ms is not None:
        return "durationOnAction"
    return None


def _row(
    event: ScreenEventIn,
    *,
    plan: usage.CollectionPlan,
    user_id: str | None,
    client: str,
    app_version: str | None,
) -> dict[str, Any]:
    return {
        "id": event.id,
        "userId": user_id if plan.attribute else None,
        "screen": event.screen,
        "action": event.action,
        "clientApp": client,
        "appVersion": app_version,
        "durationMs": None if event.duration_ms is None else min(event.duration_ms, MAX_VISIT_MS),
        "consentState": plan.consent_state,
        "consentBasis": plan.consent_basis,
        "occurredAt": event.at.astimezone(UTC),
    }


async def record_batch(
    *,
    user: Any | None,
    client: str,
    app_version: str | None,
    events: Sequence[ScreenEventIn],
    now: datetime | None = None,
) -> BatchOutcome:
    if client not in SCREEN_CLIENTS:
        raise ScreenEventRefusal(f"Screen events come from {' or '.join(SCREEN_CLIENTS)}, not {client!r}.")
    limit = MAX_EVENTS_PER_BATCH if user is not None else MAX_SIGNED_OUT_EVENTS
    if len(events) > limit:
        raise ScreenEventRefusal(
            f"A batch may carry at most {limit} screen events"
            + ("" if user is not None else " when nobody is signed in")
            + f"; this one carried {len(events)}. Send the rest in another batch."
        )
    plan = usage.plan_for_user(user)
    if not plan.record:
        return BatchOutcome(recorded=False, accepted=0, duplicates=0)

    registry = screen_registry()
    moment = now if now is not None else datetime.now(UTC)
    version = checked_app_version(app_version)
    user_id = str(getattr(user, "id", "") or "") or None
    refused: Counter[str] = Counter()
    rows: list[dict[str, Any]] = []
    seen: set[str] = set()
    for event in events:
        problem = refusal_of(event, registry=registry, signed_in=user is not None, now=moment)
        if problem is None and event.id in seen:
            problem = "eventIdRepeatedInBatch"
        if problem is not None:
            refused[problem] += 1
            continue
        seen.add(event.id)
        rows.append(_row(event, plan=plan, user_id=user_id, client=client, app_version=version))

    written = int(await db.screenevent.create_many(data=rows, skip_duplicates=True)) if rows else 0
    return BatchOutcome(recorded=True, accepted=written, duplicates=len(rows) - written, refused=dict(refused))


async def forget_person(user_id: str) -> int:
    return int(await db.screenevent.delete_many(where={"userId": user_id}))


usage.register_withdrawal_hook(forget_person)
