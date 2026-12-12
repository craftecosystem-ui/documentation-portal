from __future__ import annotations

import base64
from dataclasses import dataclass, field
from typing import Any

import pytest
from cryptography.fernet import Fernet

from app.services import managed_secrets, user_ai_keys
from app.services.ai_providers import AiProvider, AiTask

pytestmark = pytest.mark.anyio


@pytest.fixture
def anyio_backend():
    return "asyncio"


@dataclass
class _Row:
    id: str
    userId: str
    provider: str
    valueEnc: str
    hint: str | None = None
    model: str | None = None
    lastStatus: str = "UNKNOWN"
    lastCheckedAt: Any = None
    lastError: str | None = None
    updatedAt: Any = None


@dataclass
class _Table:
    rows: list[_Row] = field(default_factory=list)
    fail_reads: bool = False

    async def find_unique(self, where: dict[str, Any]) -> _Row | None:
        key = where["userId_provider"]
        return next(
            (r for r in self.rows if r.userId == key["userId"] and r.provider == key["provider"]),
            None,
        )

    async def find_many(self, where: dict[str, Any]) -> list[_Row]:
        if self.fail_reads:
            raise RuntimeError("database is unreachable")
        return [r for r in self.rows if r.userId == where["userId"]]

    async def update(self, where: dict[str, Any], data: dict[str, Any]) -> None:
        row = next((r for r in self.rows if r.id == where["id"]), None)
        if row is not None:
            for name, value in data.items():
                setattr(row, name, value)


class _Db:
    def __init__(self, table: _Table) -> None:
        self.useraicredential = table


@pytest.fixture
def table(monkeypatch) -> _Table:
    fake = _Table()
    monkeypatch.setattr(user_ai_keys, "db", _Db(fake))
    return fake


def _app_key(monkeypatch, **by_key: str):
    async def _get(key: str) -> str | None:
        return by_key.get(key)

    monkeypatch.setattr(managed_secrets, "get_secret", _get)


def _store(table: _Table, user: str, provider: AiProvider, key: str, model: str | None) -> _Row:
    row = _Row(
        id=f"{user}-{provider.value}",
        userId=user,
        provider=provider.value,
        valueEnc=managed_secrets.encrypt(key),
        model=model,
    )
    table.rows.append(row)
    return row


async def test_a_designers_own_key_wins_over_the_deployments(table, monkeypatch):
    _app_key(monkeypatch, OPENAI_API_KEY="sk-the-organisations-key", GEMINI_API_KEY="sk-the-organisations-key")
    _store(table, "designer-1", AiProvider.OPENAI, "sk-hers", "gpt-6-luna")

    resolved = await user_ai_keys.resolve("designer-1", AiTask.PROOFREAD)

    assert resolved is not None
    assert resolved.api_key == "sk-hers"
    assert resolved.model == "gpt-6-luna"
    assert resolved.source == user_ai_keys.SOURCE_USER
    assert resolved.is_user_supplied


async def test_work_with_no_person_attached_never_reaches_a_personal_key(table, monkeypatch):
    _app_key(monkeypatch, OPENAI_API_KEY="sk-the-organisations-key", GEMINI_API_KEY="sk-the-organisations-key")
    _store(table, "designer-1", AiProvider.OPENAI, "sk-hers", "gpt-6-luna")

    resolved = await user_ai_keys.resolve(None, AiTask.PROOFREAD)

    assert resolved is not None
    assert resolved.api_key == "sk-the-organisations-key"
    assert resolved.source == user_ai_keys.SOURCE_APP


async def test_one_designers_key_is_never_reached_for_another_designers_work(table, monkeypatch):
    _app_key(monkeypatch, OPENAI_API_KEY="sk-the-organisations-key", GEMINI_API_KEY="sk-the-organisations-key")
    _store(table, "designer-1", AiProvider.OPENAI, "sk-hers", None)
    _store(table, "designer-2", AiProvider.OPENAI, "sk-his", None)

    assert (await user_ai_keys.resolve("designer-1", AiTask.PROOFREAD)).api_key == "sk-hers"
    assert (await user_ai_keys.resolve("designer-2", AiTask.PROOFREAD)).api_key == "sk-his"


async def test_an_undecryptable_key_is_flagged_and_stepped_over(table, monkeypatch):
    _app_key(monkeypatch, OPENAI_API_KEY="sk-the-organisations-key", GEMINI_API_KEY="sk-the-organisations-key")
    stranger = Fernet(base64.urlsafe_b64encode(b"x" * 32))
    row = _Row(
        id="rotated",
        userId="designer-1",
        provider=AiProvider.OPENAI.value,
        valueEnc=stranger.encrypt(b"sk-hers").decode("ascii"),
        model="gpt-6-luna",
    )
    table.rows.append(row)

    resolved = await user_ai_keys.resolve("designer-1", AiTask.PROOFREAD)

    assert resolved.source == user_ai_keys.SOURCE_APP, "a dead key must not take the app down"
    assert row.lastStatus == "FAILED"
    assert "paste it again" in (row.lastError or "").lower()


async def test_a_database_hiccup_degrades_to_the_deployments_key(table, monkeypatch):
    _app_key(monkeypatch, OPENAI_API_KEY="sk-the-organisations-key", GEMINI_API_KEY="sk-the-organisations-key")
    _store(table, "designer-1", AiProvider.OPENAI, "sk-hers", None)
    table.fail_reads = True

    resolved = await user_ai_keys.resolve("designer-1", AiTask.PROOFREAD)
    assert resolved.source == user_ai_keys.SOURCE_APP
