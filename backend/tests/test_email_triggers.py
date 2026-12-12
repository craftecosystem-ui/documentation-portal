from __future__ import annotations

import asyncio
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from fastapi import FastAPI

from access_roster_fakes import FakeDb, install
from app.api.router import api_router
from app.api.routes import access_roster as roster_routes
from app.api.routes import preferences as preference_routes
from app.core import deps
from app.core.config import get_settings
from app.services import mailer

_CURRENT: dict[str, Any] = {"user": None}


def _build_app() -> FastAPI:
    application = FastAPI()
    application.include_router(api_router)
    application.dependency_overrides[deps.get_current_user] = lambda: _CURRENT["user"]
    return application


_APP = _build_app()


def _call(method: str, path: str, body: dict[str, Any] | None = None) -> httpx.Response:
    async def run() -> httpx.Response:
        transport = httpx.ASGITransport(app=_APP)
        async with httpx.AsyncClient(transport=transport, base_url="http://mail.test") as client:
            return await client.request(method, path, json=body)

    return asyncio.run(run())


def _admin() -> SimpleNamespace:
    caller = SimpleNamespace(
        id="admin-1", email="admin-1@example.org", name="An Admin", role="ADMIN",
        canManageQuestionnaire=False, canManageCrafts=False, canManageWorkshops=False,
        canReview=False, canViewProvenance=False, canDownloadDataset=False,
    )
    _CURRENT["user"] = caller
    return caller


@pytest.fixture
def invites(monkeypatch: pytest.MonkeyPatch) -> list[dict[str, Any]]:
    settings = get_settings()
    monkeypatch.setattr(settings, "master_admin_email", "master@example.org")
    monkeypatch.setattr(settings, "access_roster_enforced", True)
    seen: list[dict[str, Any]] = []

    async def record(email: str, *, name: str | None) -> bool:
        seen.append({"email": email, "name": name})
        return True

    monkeypatch.setattr(roster_routes, "notify_access_granted", record)
    yield seen
    _CURRENT["user"] = None


def test_admitting_without_asking_e_mails_nobody(monkeypatch: pytest.MonkeyPatch, invites: list[Any]) -> None:
    install(monkeypatch, FakeDb())
    _admin()
    assert _call("POST", "/api/access-roster", {"email": "quiet@example.org"}).status_code == 201
    assert _call(
        "POST", "/api/access-roster", {"email": "held@example.org", "isActive": False, "sendInvite": True}
    ).status_code == 201
    assert invites == [], "a row that is not admitted is never told it may sign in"


class _Preferences:
    def __init__(self) -> None:
        self.row: Any = None

    async def find_unique(self, where: dict[str, Any]) -> Any:
        return self.row

    async def upsert(self, where: dict[str, Any], data: dict[str, Any]) -> Any:
        values = data["update"] if self.row is not None else data["create"]
        self.row = SimpleNamespace(**{**vars(self.row or SimpleNamespace()), **values})
        return self.row


def test_the_preference_routes_report_availability_and_keep_the_opt_out(monkeypatch: pytest.MonkeyPatch) -> None:
    table = _Preferences()
    monkeypatch.setattr(preference_routes, "db", SimpleNamespace(userpreference=table))
    on = get_settings().model_copy(update={"mail_from_address": "no-reply@repo.example.org"})
    monkeypatch.setattr(mailer, "get_settings", lambda: on)
    _admin()
    try:
        assert _call("GET", "/api/preferences/notifications").json() == {"available": True, "emailTaskUpdates": True}
        saved = _call("PUT", "/api/preferences/notifications", {"emailTaskUpdates": False})
        assert saved.json() == {"available": True, "emailTaskUpdates": False}
        assert _call("GET", "/api/preferences/notifications").json()["emailTaskUpdates"] is False
        off = get_settings().model_copy(update={"mail_from_address": None})
        monkeypatch.setattr(mailer, "get_settings", lambda: off)
        assert _call("GET", "/api/preferences/notifications").json()["available"] is False
    finally:
        _CURRENT["user"] = None
