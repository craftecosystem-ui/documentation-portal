from collections.abc import Callable
from dataclasses import dataclass
from typing import Any

from app.core.db import db
from app.services.concurrency import gather_reads

SENT_BACK_FROM = ("SUBMITTED", "DONE")
SENT_BACK_TO = ("OPEN", "IN_PROGRESS")

UserBrief = Callable[[Any], dict[str, Any] | None]


def is_sent_back(from_status: str, to_status: str) -> bool:
    return from_status in SENT_BACK_FROM and to_status in SENT_BACK_TO


def clean_reason(reason: str | None) -> str | None:
    return (reason or "").strip() or None


async def record_status_change(
    client: Any, *, task_id: str, from_status: str, to_status: str, actor_id: str, reason: str | None
) -> None:
    await client.taskstatuschange.create(
        data={
            "taskId": task_id,
            "fromStatus": from_status,
            "toStatus": to_status,
            "reason": reason,
            "actorId": actor_id,
        }
    )


def _change_payload(change: Any, brief: UserBrief) -> dict[str, Any]:
    return {
        "fromStatus": change.fromStatus,
        "toStatus": change.toStatus,
        "at": change.createdAt.isoformat(),
        "by": brief(change.actor),
        "reason": change.reason,
    }


@dataclass(frozen=True)
class StatusTrail:
    latest: dict[str, Any]
    sent_back: dict[str, Any]


NO_TRAIL = StatusTrail(latest={}, sent_back={})


async def known_trail(trail: StatusTrail) -> StatusTrail:
    return trail


async def load_status_trail(tasks: list[Any]) -> StatusTrail:
    if not tasks:
        return NO_TRAIL
    task_ids = [task.id for task in tasks]
    latest, sent_back = await gather_reads(
        db.taskstatuschange.find_many(
            where={"taskId": {"in": task_ids}},
            order={"createdAt": "desc"},
            distinct=["taskId"],
            include={"actor": True},
        ),
        db.taskstatuschange.find_many(
            where={
                "taskId": {"in": task_ids},
                "fromStatus": {"in": list(SENT_BACK_FROM)},
                "toStatus": {"in": list(SENT_BACK_TO)},
            },
            order={"createdAt": "desc"},
            include={"actor": True},
        ),
    )
    assignee_of = {task.id: task.assigneeId for task in tasks}
    sent_back_by_task: dict[str, Any] = {}
    for change in sent_back:
        if change.actorId != assignee_of[change.taskId]:
            sent_back_by_task.setdefault(change.taskId, change)
    return StatusTrail(latest={change.taskId: change for change in latest}, sent_back=sent_back_by_task)


def apply_status_trail(payload: dict[str, Any], task: Any, trail: StatusTrail, brief: UserBrief) -> None:
    change = trail.latest.get(task.id)
    payload["statusChange"] = _change_payload(change, brief) if change else None
    back = trail.sent_back.get(task.id) if task.status in SENT_BACK_TO else None
    payload["sentBack"] = _change_payload(back, brief) if back else None
