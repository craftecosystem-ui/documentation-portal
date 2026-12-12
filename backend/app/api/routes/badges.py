from typing import Any

from fastapi import APIRouter, Depends, Query

from app.api.routes import access_roster, notifications, preferences, tasks
from app.core.deps import get_current_user, get_value, is_admin
from app.services import badge_cache
from app.services.concurrency import gather_reads

router = APIRouter(prefix="/badges", tags=["badges"])


async def _withheld() -> None:
    return None


def entitlements(user: Any) -> tuple[bool]:
    return (is_admin(user),)


async def compute_badges(user: Any, allowed: tuple[bool]) -> dict[str, Any]:
    (may_see_access,) = allowed
    unread, open_tasks, pending, chosen = await gather_reads(
        notifications.unread_total(user.id),
        tasks.open_task_total(user),
        access_roster.pending_count_body() if may_see_access else _withheld(),
        preferences.preferences_body(user),
    )
    return {
        "unreadNotifications": unread,
        "openTasks": open_tasks,
        "pendingAccess": pending,
        "awaitingApproval": None,
        "awaitingInspection": None,
        "awaitingSanction": None,
        "preferences": chosen,
    }


@router.get("")
async def read_badges(
    fresh: bool = Query(False),
    current_user: Any = Depends(get_current_user),
) -> dict[str, Any]:
    user_id = str(get_value(current_user, "id") or "")
    allowed = entitlements(current_user)
    if not fresh:
        held = badge_cache.read(user_id, allowed)
        if held is not None:
            return held
    started_at = badge_cache.epoch()
    body = await compute_badges(current_user, allowed)
    badge_cache.store(user_id, allowed, body, started_at)
    return body
