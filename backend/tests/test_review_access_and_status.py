from __future__ import annotations

import asyncio
from datetime import UTC, datetime
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from fastapi import FastAPI, HTTPException

from app.api.router import api_router
from app.api.routes import data_access, data_browser
from app.core import deps
from app.services import email_outbox


def _user(role: str, user_id: str) -> SimpleNamespace:
    return SimpleNamespace(
        id=user_id, email=f"{user_id}@example.test", name=f"{role.title()} {user_id}", role=role,
        canReview=False, canDownloadDataset=False, canViewProvenance=False,
    )


_CURRENT: dict[str, Any] = {"user": None}
_APP = FastAPI()
_APP.include_router(api_router)
_APP.dependency_overrides[deps.get_current_user] = lambda: _CURRENT["user"]


def _call(method: str, path: str, body: dict[str, Any] | None = None) -> httpx.Response:
    async def run() -> httpx.Response:
        transport = httpx.ASGITransport(app=_APP)
        async with httpx.AsyncClient(transport=transport, base_url="http://access.test") as client:
            return await client.request(method, f"/api{path}", json=body)

    return asyncio.run(run())


class _Lookup:
    def __init__(self, rows: list[Any]) -> None:
        self.rows = rows
        self.created: list[dict[str, Any]] = []

    async def find_unique(self, where: dict[str, Any], include: Any = None) -> Any:
        return next((r for r in self.rows if r.id == where.get("id")), None)

    async def find_many(self, **kwargs: Any) -> list[Any]:
        return list(self.rows)

    async def create(self, data: dict[str, Any], include: Any = None) -> Any:
        self.created.append(data)
        return SimpleNamespace(id="new", author=None, createdAt=datetime.now(UTC), **data)


@pytest.fixture
def sharing(monkeypatch: pytest.MonkeyPatch) -> SimpleNamespace:
    owner = _user("RESEARCHER", "owner")
    professor = _user("PROFESSOR", "prof")
    peer = _user("RESEARCHER", "peer")
    record = SimpleNamespace(id="a1", name="Ramesh", createdById="owner")
    fake = SimpleNamespace(
        artisan=_Lookup([record]),
        user=_Lookup([owner, professor, peer]),
        entrycomment=_Lookup([]),
        recordrevision=_Lookup([SimpleNamespace(id="rev1", changes={})]),
    )
    monkeypatch.setattr(data_access, "db", fake)
    monkeypatch.setattr(data_access, "RECORD_DELEGATES", {"artisan": (fake.artisan, "createdById")})
    monkeypatch.setattr(data_access.mailer, "mail_configured", lambda *a, **k: True)

    async def no_grant(*args: Any, **kwargs: Any) -> None:
        return None

    monkeypatch.setattr(data_access, "effective_tier_for_record", no_grant)
    comments: list[dict[str, Any]] = []

    async def record_comment(**kwargs: Any) -> int:
        comments.append(kwargs)
        return 1

    monkeypatch.setattr(email_outbox, "notify_comment", record_comment)
    yield SimpleNamespace(db=fake, owner=owner, professor=professor, peer=peer, comments=comments)
    _CURRENT["user"] = None


def test_a_peer_without_a_grant_still_needs_to_ask(sharing: Any) -> None:
    _CURRENT["user"] = sharing.peer
    response = _call("POST", "/data-access/comments", {"recordType": "artisan", "recordId": "a1", "body": "Hi"})
    assert response.status_code == 403
    assert sharing.comments == []


def test_a_reviewer_may_read_the_edit_history_and_a_peer_may_not(sharing: Any) -> None:
    _CURRENT["user"] = sharing.professor
    assert _call("GET", "/data-access/revisions?recordType=artisan&recordId=a1").status_code == 200
    _CURRENT["user"] = sharing.peer
    assert _call("GET", "/data-access/revisions?recordType=artisan&recordId=a1").status_code == 403


def test_the_data_page_scope_carries_the_status_to_records_and_media(monkeypatch: pytest.MonkeyPatch) -> None:
    async def visible(user: Any, owner_field: str = "createdById") -> dict[str, Any]:
        return {owner_field: "me"}

    monkeypatch.setattr(data_browser, "owned_or_granted_where", visible)
    scope = asyncio.run(data_browser._scope_for(SimpleNamespace(id="me"), "APPROVED"))
    assert scope.records == {"AND": [{"createdById": "me"}, {"status": "APPROVED"}]}
    assert scope.media == {"AND": [{"uploadedById": "me"}, {"status": "APPROVED"}]}
    whole = asyncio.run(data_browser._scope_for(SimpleNamespace(id="me")))
    assert whole.records == {"createdById": "me"}
    assert data_browser.data_status(None) is None and data_browser.data_status("ALL") is None
    with pytest.raises(HTTPException):
        data_browser.data_status("DRAFTY")
