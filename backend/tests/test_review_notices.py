from __future__ import annotations

import asyncio
from datetime import UTC, datetime, timedelta
from types import SimpleNamespace
from typing import Any

import pytest

from app.core.config import get_settings
from app.services import email_outbox, mailer


class _Messages:
    def __init__(self) -> None:
        self.rows: list[SimpleNamespace] = []

    async def create(self, data: dict[str, Any]) -> SimpleNamespace:
        params = data.get("params")
        row = SimpleNamespace(
            id=f"msg_{len(self.rows) + 1}",
            attempts=0,
            runAfter=datetime.now(UTC) - timedelta(seconds=1),
            **{k: v for k, v in data.items() if k != "params"},
        )
        row.params = getattr(params, "data", params)
        self.rows.append(row)
        return row


class _Prefs:
    def __init__(self, rows: dict[str, Any]) -> None:
        self.rows = rows

    async def find_unique(self, where: dict[str, Any]) -> Any:
        return self.rows.get(where["userId"])

    async def find_many(self, where: dict[str, Any]) -> list[Any]:
        return [SimpleNamespace(userId=uid, **vars(row)) for uid, row in self.rows.items() if uid in where["userId"]["in"]]


def _person(uid: str, role: str = "RESEARCHER") -> SimpleNamespace:
    return SimpleNamespace(id=uid, name=f"Person {uid}", email=f"{uid}@example.org", role=role)


@pytest.fixture
def world(monkeypatch: pytest.MonkeyPatch) -> SimpleNamespace:
    settings = get_settings().model_copy(update={"mail_from_address": "no-reply@repo.example.org"})
    people = {
        p.id: p
        for p in (_person("creator"), _person("reviewer", "PROFESSOR"), _person("admin1", "ADMIN"), _person("admin2", "MASTER_ADMIN"))
    }

    async def find_unique(where: dict[str, Any]) -> Any:
        return people.get(where["id"])

    async def find_many(where: dict[str, Any]) -> list[Any]:
        if "id" in where:
            return [p for p in people.values() if p.id in where["id"]["in"]]
        roles = where["role"]["in"]
        return [p for p in people.values() if p.role in roles]

    fake = SimpleNamespace(
        emailmessage=_Messages(),
        userpreference=_Prefs({}),
        user=SimpleNamespace(find_unique=find_unique, find_many=find_many),
    )
    monkeypatch.setattr(email_outbox, "db", fake)
    monkeypatch.setattr(email_outbox, "get_settings", lambda: settings)
    monkeypatch.setattr(mailer, "get_settings", lambda: settings)
    return SimpleNamespace(db=fake, people=people)


def _decision(world: Any, decision: str, actor: str = "reviewer", **extra: Any) -> int:
    return asyncio.run(
        email_outbox.notify_review_decision(
            record_type="product",
            record_id="p1",
            record_label="Indigo dupatta",
            creator_id="creator",
            decision=decision,
            actor=world.people[actor],
            **extra,
        )
    )


def test_nobody_hears_about_their_own_review_and_the_opt_out_holds(world: Any) -> None:
    assert _decision(world, "APPROVED", actor="creator") == 0
    world.db.userpreference = _Prefs({"creator": SimpleNamespace(emailTaskUpdates=False)})
    assert _decision(world, "NEEDS_REVISION", note="x") == 0
    assert world.db.emailmessage.rows == []


def test_every_new_kind_renders_escaped_and_offers_the_opt_out() -> None:
    params = {
        "recipientName": "<b>Asha</b>",
        "recordLabel": "<script>x</script>",
        "actorName": "Ravi",
        "note": "<i>fix</i>",
        "requesterName": "Ravi",
        "ownerName": "Asha",
        "decision": "GRANTED",
        "workshopTitles": ["W"],
        "workshopTitle": "W",
    }
    for kind in sorted(mailer.REVIEW_KINDS | mailer.SHARING_KINDS):
        rendered = mailer.render(kind, params)
        assert "<script>" not in rendered.html and "<i>" not in rendered.html
        assert "turn these e-mails off" in rendered.text
        assert kind in mailer.TASK_KINDS


def test_a_stored_path_can_only_point_inside_the_app() -> None:
    rendered = mailer.render(mailer.RECORD_APPROVED, {"recordLabel": "x", "path": "//evil.example/steal"})
    assert "evil.example" not in rendered.text
    rendered = mailer.render(mailer.RECORD_APPROVED, {"recordLabel": "x", "path": "https://evil.example"})
    assert "evil.example" not in rendered.text
