from __future__ import annotations

import asyncio
from datetime import date, datetime
from types import SimpleNamespace
from typing import Any

import pytest

from app.services import mailer, weekly_digest


def ist(year: int, month: int, day: int, hour: int, minute: int = 0) -> datetime:
    return datetime(year, month, day, hour, minute, tzinfo=mailer.IST)


def _params(*, overdue: int = 2, title: str = "Records") -> dict[str, Any]:
    return {
        "digestId": "dg1",
        "recipientName": "Asha",
        "weekStart": "2026-10-19",
        "sections": [
            {"key": "waiting", "label": "Waiting for you", "total": 4,
             "lines": [{"key": "records", "label": "Records to review", "count": 3, "link": "/review"},
                       {"key": "tasks", "label": "Tasks to check", "count": 1, "link": "/settings/tasks"}],
             "items": [{"title": title, "link": "/review"}]},
            {"key": "overdue", "label": "Overdue", "total": overdue,
             "lines": [{"key": "tasks", "label": "Tasks past due", "count": overdue, "link": "/tasks"}] if overdue else [],
             "items": []},
            {"key": "new", "label": "New this week", "total": 11,
             "lines": [{"key": "artisans", "label": "Artisans", "count": 11, "link": "/artisans"}], "items": []},
        ],
        "coverage": {"label": "Districts documented", "value": 41, "of": None, "percent": None,
                     "scope": "Approved artisans, whole repository"},
    }


def test_every_value_is_escaped() -> None:
    rendered = mailer.render(mailer.WEEKLY_DIGEST, _params(title="<script>alert(1)</script>"))
    assert "<script>" not in rendered.html
    assert "&lt;script&gt;" in rendered.html


def test_the_email_has_no_image_and_no_tracking() -> None:
    rendered = mailer.render(mailer.WEEKLY_DIGEST, _params())
    assert "<img" not in rendered.html.lower()
    assert "utm_" not in rendered.html


def test_a_summary_that_wrote_nothing_stays_pending_for_repair(monkeypatch: pytest.MonkeyPatch) -> None:
    updates: list[dict[str, Any]] = []

    class _Rows:
        async def update(self, **kwargs: Any) -> None:
            updates.append(kwargs)

    async def wants(*_args: Any) -> bool:
        return True

    async def payload(*_args: Any, **_kwargs: Any) -> dict[str, Any]:
        return {"waiting": 2, "overdue": 0, "newThisWeek": 0, "sections": [], "latest": {}}

    async def nothing_written(*_args: Any, **_kwargs: Any) -> Any:
        return SimpleNamespace(notification=None, email=None, emailed=False)

    monkeypatch.setattr(weekly_digest, "db", SimpleNamespace(weeklydigest=_Rows()))
    monkeypatch.setattr(weekly_digest, "wants_email", wants)
    monkeypatch.setattr(weekly_digest, "build_payload", payload)
    monkeypatch.setattr(weekly_digest, "figures", lambda _p: (2, 0, 0))
    monkeypatch.setattr(weekly_digest, "body_line", lambda _p: "2 waiting")
    monkeypatch.setattr(weekly_digest, "notify", nothing_written)
    outcome = asyncio.run(
        weekly_digest._complete(
            SimpleNamespace(id="dg_1"),
            SimpleNamespace(id="u_1"),
            date(2026, 10, 19),
            now=ist(2026, 10, 19, 8),
            districts=None,
        )
    )
    assert outcome == weekly_digest.PENDING
    assert updates == []
