import asyncio
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from fastapi import FastAPI

from access_roster_fakes import FakeDb, install
from app.api.router import api_router
from app.api.routes import auth as auth_routes
from app.core import deps
from app.core.config import get_settings
from app.core.security import hash_password

PASSWORD = "correct-horse-battery"
MASTER_EMAIL = "master@example.org"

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
        async with httpx.AsyncClient(transport=transport, base_url="http://roster.test") as client:
            return await client.request(method, path, json=body)

    return asyncio.run(run())


def _as(role: str = "ADMIN", user_id: str = "admin-1") -> SimpleNamespace:
    caller = SimpleNamespace(
        id=user_id,
        email=f"{user_id}@example.org",
        name="An Admin",
        role=role,
        canManageQuestionnaire=False,
        canManageCrafts=False,
        canManageWorkshops=False,
        canReview=False,
        canViewProvenance=False,
        canDownloadDataset=False,
    )
    _CURRENT["user"] = caller
    return caller


def _account(email: str, role: str = "RESEARCHER", **extra: Any) -> dict[str, Any]:
    return {
        "id": f"id-{email}",
        "email": email,
        "name": "Existing Person",
        "role": role,
        "passwordHash": hash_password(PASSWORD),
        **extra,
    }


def _roster(email: str, status: str, **extra: Any) -> dict[str, Any]:
    return {"id": f"roster-{email}", "email": email, "status": status, **extra}


@pytest.fixture(autouse=True)
def settings_under_test(monkeypatch: pytest.MonkeyPatch) -> Any:
    settings = get_settings()
    monkeypatch.setattr(settings, "master_admin_email", MASTER_EMAIL)
    monkeypatch.setattr(settings, "access_roster_enforced", True)
    monkeypatch.setattr(settings, "access_roster_max_pending", 2000)
    yield settings
    _CURRENT["user"] = None


def test_the_queue_is_admin_only(monkeypatch: pytest.MonkeyPatch) -> None:
    install(monkeypatch, FakeDb(roster=[_roster("a@example.org", "PENDING")]))
    for role in ("PROFESSOR", "RESEARCHER", "FIELD_CONTRIBUTOR", "CROWDSOURCE_VOLUNTEER"):
        _as(role)
        assert _call("GET", "/api/access-roster/pending-count").status_code == 403
        assert _call("GET", "/api/access-roster").status_code == 403


def test_approving_admits_and_the_person_can_sign_in(monkeypatch: pytest.MonkeyPatch) -> None:
    fake = install(
        monkeypatch,
        FakeDb(
            users=[_account("waiting@example.org")],
            roster=[_roster("waiting@example.org", "PENDING")],
        ),
    )
    _as("ADMIN")

    approved = _call(
        "PATCH", "/api/access-roster/roster-waiting@example.org", {"status": "ACTIVE"}
    )
    assert approved.status_code == 200
    assert approved.json()["status"] == "ACTIVE"
    assert approved.json()["joinedAt"], "Approval is the date of joining the platform."

    _CURRENT["user"] = None
    login = _call(
        "POST", "/api/auth/login", {"email": "waiting@example.org", "password": PASSWORD}
    )
    assert login.status_code == 200
    assert fake.accessroster.rows[0].decidedById == "admin-1"


def test_a_request_cannot_be_pushed_back_into_the_queue(monkeypatch: pytest.MonkeyPatch) -> None:
    install(monkeypatch, FakeDb(roster=[_roster("no@example.org", "REJECTED")]))
    _as("ADMIN")
    response = _call("PATCH", "/api/access-roster/roster-no@example.org", {"status": "PENDING"})
    assert response.status_code == 422


def test_delete_suspends_and_keeps_the_original_decision_date(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    fake = install(monkeypatch, FakeDb(roster=[_roster("person@example.org", "ACTIVE")]))
    _as("ADMIN")

    first = _call("DELETE", "/api/access-roster/roster-person@example.org")
    assert first.status_code == 200
    assert first.json()["status"] == "SUSPENDED"
    ended = first.json()["decidedAt"]

    second = _call("DELETE", "/api/access-roster/roster-person@example.org")
    assert second.json()["decidedAt"] == ended
    assert len(fake.accessroster.rows) == 1


def test_the_master_admin_row_cannot_be_taken_off_the_list(monkeypatch: pytest.MonkeyPatch) -> None:
    install(monkeypatch, FakeDb(roster=[_roster(MASTER_EMAIL, "ACTIVE")]))
    _as("MASTER_ADMIN")
    assert _call("DELETE", f"/api/access-roster/roster-{MASTER_EMAIL}").status_code == 403
    assert (
        _call("PATCH", f"/api/access-roster/roster-{MASTER_EMAIL}", {"status": "SUSPENDED"}).status_code
        == 403
    )


def test_an_admin_cannot_admit_somebody_above_their_own_tier(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    install(monkeypatch, FakeDb(roster=[]))
    _as("ADMIN")
    response = _call(
        "POST",
        "/api/access-roster",
        {"email": "someone@example.org", "grantedRole": "MASTER_ADMIN"},
    )
    assert response.status_code == 403


def test_adding_an_address_that_is_already_listed_is_a_named_conflict(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    install(monkeypatch, FakeDb(roster=[_roster("person@example.org", "SUSPENDED", notes="Left in May")]))
    _as("ADMIN")
    response = _call("POST", "/api/access-roster", {"email": "person@example.org"})
    assert response.status_code == 409
    assert "roster-person@example.org" in response.json()["detail"]


def test_deleting_an_account_closes_the_door_behind_it(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    fake = install(
        monkeypatch,
        FakeDb(
            users=[_account("gone@example.org")],
            roster=[_roster("gone@example.org", "ACTIVE")],
        ),
    )
    _as("ADMIN")

    assert _call("DELETE", "/api/users/id-gone@example.org").status_code == 204
    assert fake.accessroster.rows[0].status == "SUSPENDED"

    monkeypatch.setattr(
        auth_routes,
        "verify_google_token",
        lambda token: {"email": "gone@example.org", "email_verified": True, "name": "Gone"},
    )
    _CURRENT["user"] = None
    response = _call("POST", "/api/auth/login", {"googleIdToken": "a-verified-token"})
    assert response.status_code == 403
    assert fake.user.rows == []
