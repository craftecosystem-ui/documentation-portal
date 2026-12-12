from __future__ import annotations

import asyncio
from datetime import UTC, datetime, timedelta
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from fastapi import FastAPI

from app.api.router import api_router
from app.api.routes import notifications as routes
from app.core import deps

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
        async with httpx.AsyncClient(transport=transport, base_url="http://notices.test") as client:
            return await client.request(method, path, json=body)

    return asyncio.run(run())


def _matches(row: Any, where: dict[str, Any]) -> bool:
    for key, expected in where.items():
        if key == "AND":
            if not all(_matches(row, part) for part in expected):
                return False
            continue
        if key == "OR":
            if not any(_matches(row, part) for part in expected):
                return False
            continue
        actual = getattr(row, key)
        if isinstance(expected, dict):
            if "in" in expected and actual not in expected["in"]:
                return False
            if "lt" in expected and not actual < expected["lt"]:
                return False
        elif actual != expected:
            return False
    return True


class _Table:
    def __init__(self) -> None:
        self.rows: list[SimpleNamespace] = []

    def add(self, user_id: str, title: str, minutes_ago: int, *, read: bool = False) -> SimpleNamespace:
        created = datetime(2026, 10, 17, 12, tzinfo=UTC) - timedelta(minutes=minutes_ago)
        row = SimpleNamespace(
            id=f"n{len(self.rows) + 1:02d}", userId=user_id, kind="TASK_SENT_BACK", title=title, body=None,
            link="/tasks", emailMessageId=None, readAt=created if read else None, createdAt=created,
        )
        self.rows.append(row)
        return row

    async def count(self, where: dict[str, Any]) -> int:
        return sum(1 for r in self.rows if _matches(r, where))

    async def find_first(self, where: dict[str, Any]) -> Any:
        return next((r for r in self.rows if _matches(r, where)), None)

    async def find_unique(self, where: dict[str, Any]) -> Any:
        return next((r for r in self.rows if r.id == where["id"]), None)

    async def find_many(self, where: dict[str, Any], order: Any, take: int) -> list[Any]:
        found = sorted((r for r in self.rows if _matches(r, where)), key=lambda r: (r.createdAt, r.id), reverse=True)
        return found[:take]

    async def update_many(self, where: dict[str, Any], data: dict[str, Any]) -> int:
        hits = [r for r in self.rows if _matches(r, where)]
        for row in hits:
            vars(row).update(data)
        return len(hits)


@pytest.fixture
def table(monkeypatch: pytest.MonkeyPatch) -> Any:
    rows = _Table()
    monkeypatch.setattr(routes, "db", SimpleNamespace(notification=rows))
    _CURRENT["user"] = SimpleNamespace(id="asha", email="asha@example.org", name="Asha", role="RESEARCHER")
    yield rows
    _CURRENT["user"] = None


def test_the_list_is_the_callers_own_newest_first_with_the_unread_count(table: Any) -> None:
    table.add("asha", "older", 30)
    table.add("asha", "newer", 5)
    table.add("asha", "read one", 60, read=True)
    table.add("bina", "not hers", 1)
    answer = _call("GET", "/api/notifications")
    assert answer.status_code == 200, answer.text
    body = answer.json()
    assert [item["title"] for item in body["items"]] == ["newer", "older", "read one"]
    assert body["unreadCount"] == 2 and body["hasMore"] is False
    first = body["items"][0]
    assert set(first) == {"id", "kind", "title", "body", "link", "read", "readAt", "createdAt"}
    assert first["read"] is False and first["link"] == "/tasks"
    assert _call("GET", "/api/notifications/unread-count").json() == {"unreadCount": 2}
    unread = _call("GET", "/api/notifications?unreadOnly=true").json()
    assert [item["title"] for item in unread["items"]] == ["newer", "older"]


def test_unread_paging_survives_opening_the_last_notice_shown(table: Any) -> None:
    for minutes in range(5):
        table.add("asha", f"notice {minutes}", minutes)
    first = _call("GET", "/api/notifications?limit=2&unreadOnly=true").json()
    assert [item["title"] for item in first["items"]] == ["notice 0", "notice 1"]
    assert _call("POST", f"/api/notifications/{first['items'][-1]['id']}/read").status_code == 200
    second = _call("GET", f"/api/notifications?limit=2&unreadOnly=true&before={first['items'][-1]['id']}").json()
    assert [item["title"] for item in second["items"]] == ["notice 2", "notice 3"] and second["hasMore"] is True


def test_another_persons_notice_is_not_found_and_never_marked(table: Any) -> None:
    theirs = table.add("bina", "not hers", 1)
    assert _call("POST", f"/api/notifications/{theirs.id}/read").status_code == 404
    answer = _call("POST", "/api/notifications/read", {"ids": [theirs.id]}).json()
    assert answer == {"updated": 0, "unreadCount": 0}
    assert theirs.readAt is None


def test_the_page_size_is_bounded(table: Any) -> None:
    assert _call("GET", "/api/notifications?limit=0").status_code == 422
    assert _call("GET", f"/api/notifications?limit={routes.MAX_PAGE + 1}").status_code == 422


class _Digests:
    def __init__(self) -> None:
        self.rows: list[SimpleNamespace] = []

    async def find_first(self, where: dict[str, Any], order: Any = None) -> Any:
        hits = [r for r in self.rows if all(getattr(r, k) == v for k, v in where.items())]
        return max(hits, key=lambda r: r.weekStart) if hits else None


class _Preferences:
    def __init__(self) -> None:
        self.saved: dict[str, dict[str, Any]] = {}

    async def find_unique(self, where: dict[str, Any]) -> Any:
        row = self.saved.get(where["userId"])
        return SimpleNamespace(**row) if row else None

    async def upsert(self, where: dict[str, Any], data: dict[str, Any]) -> Any:
        self.saved.setdefault(where["userId"], {}).update(data["update"])
        return SimpleNamespace(**self.saved[where["userId"]])


@pytest.fixture
def digests(monkeypatch: pytest.MonkeyPatch) -> Any:
    from app.services import notifications as service

    rows, preferences = _Digests(), _Preferences()
    fake = SimpleNamespace(notification=_Table(), weeklydigest=rows, userpreference=preferences)
    monkeypatch.setattr(routes, "db", fake)
    monkeypatch.setattr(service, "db", fake)
    _CURRENT["user"] = SimpleNamespace(id="asha", email="asha@example.org", name="Asha", role="PROFESSOR", canReview=False)
    yield rows
    _CURRENT["user"] = None


def _digest_row(**overrides: Any) -> SimpleNamespace:
    payload = {
        "sections": [
            {"key": "waiting", "label": "Waiting for you", "total": 4, "items": [],
             "lines": [{"key": "records", "label": "Records to review", "count": 4, "link": "/review"}]},
            {"key": "overdue", "label": "Overdue", "total": 0, "lines": [], "items": []},
            {"key": "new", "label": "New this week", "total": 2, "items": [],
             "lines": [{"key": "artisans", "label": "Artisans", "count": 2, "link": "/artisans"}]},
        ],
        "coverage": {"label": "Districts documented", "value": 41, "of": None, "percent": None},
    }
    values = {"id": "dg1", "userId": "asha", "status": "DELIVERED", "weekStart": datetime(2026, 10, 19, tzinfo=UTC),
              "payload": payload, "createdAt": datetime(2026, 10, 19, 2, 31, tzinfo=UTC),
              "updatedAt": datetime(2026, 10, 19, 2, 32, tzinfo=UTC)}
    return SimpleNamespace(**{**values, **overrides})


def test_an_account_that_gets_no_summary_cannot_switch_it(digests: Any) -> None:
    _CURRENT["user"] = SimpleNamespace(id="ravi", email="ravi@example.org", name="Ravi", role="RESEARCHER", canReview=False)
    refused = _call("PUT", "/api/notifications/digest", {"enabled": False})
    assert refused.status_code == 403
    assert refused.json()["detail"] == "The weekly summary is for reviewers and officials."
    body = _call("GET", "/api/notifications/digest").json()
    assert body["eligible"] is False and body["enabled"] is False and body["latest"] is None


def test_a_summary_is_read_by_its_owner_only(digests: Any) -> None:
    digests.rows.append(_digest_row())
    digests.rows.append(_digest_row(id="dg2", userId="bina"))
    digests.rows.append(_digest_row(id="dg3", status="SKIPPED_EMPTY"))
    mine = _call("GET", "/api/notifications/digests/dg1")
    assert mine.status_code == 200
    page = mine.json()
    assert page["weekStart"] == "2026-10-19" and [s["key"] for s in page["sections"]] == ["waiting", "overdue", "new"]
    assert page["sections"][1]["lines"] == []
    assert _call("GET", "/api/notifications/digests/dg2").status_code == 404
    assert _call("GET", "/api/notifications/digests/dg3").status_code == 404
