from __future__ import annotations

import asyncio
import logging
from datetime import UTC, datetime, timedelta
from types import SimpleNamespace
from typing import Any

import pytest

from app.core.config import get_settings
from app.services import email_outbox, mailer, notifications


def _matches(row: Any, where: dict[str, Any]) -> bool:
    for key, expected in where.items():
        actual = getattr(row, key)
        if isinstance(expected, dict):
            if "lte" in expected and not actual <= expected["lte"]:
                return False
            if "lt" in expected and not (actual is not None and actual < expected["lt"]):
                return False
        elif actual != expected:
            return False
    return True


class _Messages:
    def __init__(self) -> None:
        self.rows: list[SimpleNamespace] = []

    async def create(self, data: dict[str, Any]) -> SimpleNamespace:
        params = data.get("params")
        values: dict[str, Any] = {
            "id": f"msg_{len(self.rows) + 1}",
            "attempts": 0,
            "runAfter": datetime.now(UTC) - timedelta(seconds=1),
            "lockedAt": None,
            "lockedBy": None,
            "sentAt": None,
            "providerMessageId": None,
            "error": None,
            "recipientId": None,
            "sealed": None,
        }
        values.update({k: v for k, v in data.items() if k != "params"})
        row = SimpleNamespace(**values)
        row.params = getattr(params, "data", params)
        self.rows.append(row)
        return row

    async def find_many(self, where: dict[str, Any], order: Any = None, take: int = 100) -> list[Any]:
        return [SimpleNamespace(**vars(r)) for r in self.rows if _matches(r, where)][:take]

    async def update_many(self, where: dict[str, Any], data: dict[str, Any]) -> int:
        hits = [r for r in self.rows if _matches(r, where)]
        for row in hits:
            vars(row).update(data)
        return len(hits)

    async def update(self, where: dict[str, Any], data: dict[str, Any]) -> Any:
        (row,) = [r for r in self.rows if r.id == where["id"]]
        vars(row).update(data)
        return row


class _Lookup:
    def __init__(self, rows: dict[str, Any], key: str) -> None:
        self.rows, self.key = rows, key

    async def find_unique(self, where: dict[str, Any]) -> Any:
        return self.rows.get(where[self.key])


class _Notifications:
    def __init__(self) -> None:
        self.rows: list[SimpleNamespace] = []

    async def create(self, data: dict[str, Any]) -> SimpleNamespace:
        row = SimpleNamespace(id=f"note_{len(self.rows) + 1}", readAt=None, createdAt=datetime.now(UTC), **data)
        self.rows.append(row)
        return row

def _person(uid: str) -> SimpleNamespace:
    return SimpleNamespace(id=uid, name=f"Person {uid}", email=f"{uid}@aicraft.iitkgp.ac.in")


@pytest.fixture
def world(monkeypatch: pytest.MonkeyPatch) -> SimpleNamespace:
    settings = get_settings().model_copy(update={"mail_from_address": "no-reply@repo.example.org", "mail_max_attempts": 3})
    people = {p.id: p for p in (_person("creator"), _person("assignee"), _person("admin"))}
    fake = SimpleNamespace(
        emailmessage=_Messages(),
        userpreference=_Lookup({}, "userId"),
        user=SimpleNamespace(find_unique=lambda where: _find_user(people, where)),
    )
    fake.notification = _Notifications()
    monkeypatch.setattr(email_outbox, "db", fake)
    monkeypatch.setattr(notifications, "db", fake)
    monkeypatch.setattr(notifications, "get_settings", lambda: settings)
    monkeypatch.setattr(email_outbox, "get_settings", lambda: settings)
    monkeypatch.setattr(mailer, "get_settings", lambda: settings)
    sent: list[dict[str, Any]] = []
    outcome: dict[str, Any] = {"error": None}

    def fake_send(**message: Any) -> str:
        sent.append(message)
        if outcome["error"] is not None:
            raise outcome["error"]
        return f"ses-{len(sent)}"

    monkeypatch.setattr(mailer, "send", fake_send)
    return SimpleNamespace(db=fake, sent=sent, outcome=outcome, people=people)


async def _find_user(people: dict[str, Any], where: dict[str, Any]) -> Any:
    if "id" in where:
        return people.get(where["id"])
    return next((p for p in people.values() if p.email == where.get("email")), None)


def _drain() -> dict[str, int]:
    return asyncio.run(email_outbox.process_next_email_jobs(limit=10))


def _queue(kind: str = mailer.TASK_SENT_BACK) -> Any:
    return asyncio.run(
        email_outbox.enqueue(
            kind, to_address="assignee@aicraft.iitkgp.ac.in", recipient_id="assignee",
            params={"taskTitle": "Photograph the looms", "actorName": "Ravi"},
        )
    )


def test_nothing_is_queued_or_drained_without_mail(world: Any, monkeypatch: pytest.MonkeyPatch) -> None:
    off = get_settings().model_copy(update={"mail_from_address": None})
    monkeypatch.setattr(email_outbox, "get_settings", lambda: off)
    monkeypatch.setattr(mailer, "get_settings", lambda: off)
    assert _queue() is None and world.db.emailmessage.rows == []
    assert _drain()["processed"] == 0


def test_a_throttle_waits_and_retries_and_a_rejection_fails(world: Any) -> None:
    _queue()
    world.outcome["error"] = mailer.SendFailed("TooManyRequestsException", permanent=False)
    assert _drain()["retrying"] == 1
    (row,) = world.db.emailmessage.rows
    assert row.status == "QUEUED" and row.attempts == 1 and row.runAfter > datetime.now(UTC)
    row.runAfter = datetime.now(UTC) - timedelta(seconds=1)
    world.outcome["error"] = mailer.SendFailed("MessageRejected", permanent=True)
    assert _drain()["failed"] == 1 and row.status == "FAILED"


def test_the_last_attempt_fails_the_message(world: Any) -> None:
    _queue()
    world.outcome["error"] = mailer.SendFailed("InternalFailure", permanent=False)
    (row,) = world.db.emailmessage.rows
    for _ in range(3):
        row.runAfter = datetime.now(UTC) - timedelta(seconds=1)
        _drain()
    assert row.attempts == 3 and row.status == "FAILED" and len(world.sent) == 3


def test_no_log_line_carries_an_address(world: Any, caplog: pytest.LogCaptureFixture) -> None:
    caplog.set_level(logging.DEBUG)
    _queue()
    world.outcome["error"] = mailer.SendFailed("MessageRejected", permanent=True)
    _drain()
    joined = "\n".join(r.getMessage() for r in caplog.records)
    assert "mail:" in joined and "assignee@aicraft.iitkgp.ac.in" not in joined


def _task_notice(world: Any, *, before: str, after: str, actor: str, by_manager: bool) -> int:
    task = SimpleNamespace(id="t1", title="Photograph the looms", createdById="creator", assigneeId="assignee")
    return asyncio.run(
        email_outbox.notify_task_change(
            task, before=before, after=after, actor=world.people[actor], by_manager=by_manager
        )
    )


def test_nobody_is_e_mailed_about_their_own_move_or_after_opting_out(world: Any) -> None:
    assert _task_notice(world, before="SUBMITTED", after="DONE", actor="assignee", by_manager=True) == 0
    world.db.userpreference = _Lookup({"assignee": SimpleNamespace(emailTaskUpdates=False)}, "userId")
    assert _task_notice(world, before="SUBMITTED", after="DONE", actor="admin", by_manager=True) == 0
    assert world.db.emailmessage.rows == []


def test_an_opt_out_stops_only_the_e_mail(world: Any) -> None:
    world.db.userpreference = _Lookup({"assignee": SimpleNamespace(emailTaskUpdates=False)}, "userId")
    assert _task_notice(world, before="SUBMITTED", after="DONE", actor="admin", by_manager=True) == 0
    assert world.db.emailmessage.rows == []
    (row,) = world.db.notification.rows
    assert (row.userId, row.kind, row.emailMessageId) == ("assignee", mailer.TASK_APPROVED, None)


def test_notify_writes_in_app_when_the_e_mail_fails_and_never_raises(world: Any, monkeypatch: pytest.MonkeyPatch) -> None:
    async def broken(*args: Any, **kwargs: Any) -> Any:
        raise RuntimeError("outbox went away")

    monkeypatch.setattr(email_outbox, "enqueue", broken)
    assert _task_notice(world, before="IN_PROGRESS", after="SUBMITTED", actor="assignee", by_manager=False) == 0
    assert [r.userId for r in world.db.notification.rows] == ["creator"]

    async def broken_create(data: dict[str, Any]) -> Any:
        raise RuntimeError("table went away")

    monkeypatch.setattr(world.db.notification, "create", broken_create)
    delivery = asyncio.run(notifications.notify(world.people["creator"], "X", "A title"))
    assert not delivery.in_app and not delivery.emailed


def _queue_notice(address: str) -> Any:
    params = {"recipientName": "Seed", "changedAt": datetime.now(UTC).isoformat()}
    return asyncio.run(
        email_outbox.enqueue(
            mailer.PASSWORD_CHANGED, to_address=address, recipient_id="seed", params=params
        )
    )


@pytest.mark.parametrize(
    "address",
    ["admin@example.com", "x@example.org", "x@a.invalid"],
)
def test_a_reserved_address_is_skipped_not_sent_and_not_logged(
    world: Any, caplog: pytest.LogCaptureFixture, address: str
) -> None:
    caplog.set_level(logging.DEBUG)
    assert _queue_notice(address) is not None
    tally = _drain()
    assert tally["skipped"] == 1 and tally["sent"] == 0 and tally["failed"] == 0
    assert tally["retrying"] == 0
    assert world.sent == [], "a reserved address never reaches SES"
    (row,) = world.db.emailmessage.rows
    assert row.status == email_outbox.SKIPPED == "SKIPPED"
    assert row.error == mailer.RESERVED_ADDRESS_REASON == "reserved test address"
    assert row.sentAt is None and row.lockedAt is None and row.sealed is None
    messages = [r.getMessage() for r in caplog.records]
    assert len([m for m in messages if "skipped" in m]) == 1, "one log line"
    assert all(address not in m and address.lower() not in m for m in messages)
    assert _drain()["processed"] == 0, "a skipped row is final"
