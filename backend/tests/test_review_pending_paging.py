import asyncio
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from fastapi import FastAPI

from app.api.router import api_router
from app.api.routes import review
from app.core import deps

_BASE = datetime(2026, 10, 1, tzinfo=timezone.utc)


def _user(role: str, user_id: str) -> SimpleNamespace:
    return SimpleNamespace(
        id=user_id,
        email=f"{user_id}@example.test",
        name=role.title(),
        role=role,
        canReview=False,
        canDownloadDataset=False,
        canViewProvenance=False,
    )


class _Delegate:
    def __init__(self, prefix: str, minutes: list[int]) -> None:
        self.rows = [
            SimpleNamespace(
                id=f"{prefix}{m}",
                name=f"{prefix} {m}",
                title=f"{prefix} {m}",
                place=None,
                status="PENDING",
                createdAt=_BASE + timedelta(minutes=m),
                submittedAt=_BASE + timedelta(minutes=m),
                createdBy=_user("RESEARCHER", "author"),
                workshopId=None,
                reviewedAt=None,
                reviewedById=None,
                reviewNotes=None,
                extraMetadata={},
            )
            for m in minutes
        ]
        self.takes: list[int] = []
        self.wheres: list[dict] = []

    async def find_many(self, where: dict, include: dict | None = None, order: Any = None, take: int | None = None) -> list:
        self.wheres.append(where)
        rows = self.rows
        if "id" in where and isinstance(where["id"], dict) and "in" in where["id"]:
            wanted = set(where["id"]["in"])
            return [row for row in rows if row.id in wanted]
        self.takes.append(take or 0)
        newest = bool(order) and order.get("submittedAt") == "desc"
        ordered = sorted(rows, key=lambda row: row.submittedAt, reverse=newest)
        return ordered[: take or len(ordered)]

    async def count(self, where: dict) -> int:
        self.wheres.append(where)
        return len(self.rows)


_CURRENT: dict[str, Any] = {"user": None}
_APP = FastAPI()
_APP.include_router(api_router)
_APP.dependency_overrides[deps.get_current_user] = lambda: _CURRENT["user"]


def _get(path: str) -> httpx.Response:
    async def run() -> httpx.Response:
        transport = httpx.ASGITransport(app=_APP)
        async with httpx.AsyncClient(transport=transport, base_url="http://review.test") as client:
            return await client.get(f"/api/review{path}")

    return asyncio.run(run())


@pytest.fixture
def sources(monkeypatch: pytest.MonkeyPatch):
    artisans = _Delegate("a", list(range(0, 50, 2)))
    workshops = _Delegate("w", list(range(1, 50, 2)))
    delegates = {"artisan": artisans, "workshop": workshops}
    monkeypatch.setattr(
        review,
        "_PENDING_SOURCES",
        [("artisan", artisans, ("name",)), ("workshop", workshops, ("title",))],
    )
    calls: list[dict[str, Any]] = []

    async def keys(filters: review.PendingFilters, *, limit: int, offset: int) -> list[tuple[str, str]]:
        calls.append({"filters": filters, "limit": limit, "offset": offset})
        merged = [
            (row.submittedAt, record_type, row.id)
            for record_type, _d, _l in filters.sources()
            for row in delegates[record_type].rows
        ]
        merged.sort(reverse=filters.newest_first)
        return [(record_type, row_id) for _, record_type, row_id in merged[offset : offset + limit]]

    monkeypatch.setattr(review, "pending_page_keys", keys)

    async def no_files(keys: list[tuple[str, str]], reviewer: Any) -> dict[tuple[str, str], int]:
        return {}

    monkeypatch.setattr(review, "pending_media_counts", no_files)
    _CURRENT["user"] = _user("MASTER_ADMIN", "reviewer")
    yield SimpleNamespace(artisans=artisans, workshops=workshops, calls=calls)
    _CURRENT["user"] = None


def test_the_last_page_is_short_and_past_it_is_empty(sources) -> None:
    assert len(_get("/pending?page=5&pageSize=10").json()["items"]) == 10
    past = _get("/pending?page=6&pageSize=10").json()
    assert past["items"] == [] and past["total"] == 50


@pytest.mark.parametrize(
    "query", ["page=0", "page=1&pageSize=101", "page=1&recordType=media"]
)
def test_out_of_range_paging_is_refused(sources, query: str) -> None:
    assert _get(f"/pending?{query}").status_code == 422


def test_a_reviewer_with_nobody_below_them_gets_an_empty_page(sources) -> None:
    _CURRENT["user"] = _user("CROWDSOURCE_VOLUNTEER", "reviewer")
    _CURRENT["user"].canReview = True
    response = _get("/pending?page=1")
    assert response.status_code == 200, response.text
    assert response.json() == {"items": [], "total": 0, "page": 1, "pageSize": 20}


def test_the_key_query_is_one_ordered_union_with_its_ids_as_parameters() -> None:
    filters = review.PendingFilters(roles=["RESEARCHER", "NOT_A_ROLE"], workshop_id="W1", created_by="U1")
    sql, params = review.pending_keys_sql(filters, limit=20, offset=40)
    assert sql.count("UNION ALL") == len(review._PENDING_SOURCES) - 1
    assert 'ORDER BY q."submittedAt" ASC' in sql and sql.endswith("LIMIT 20 OFFSET 40")
    assert "'RESEARCHER'" in sql and "NOT_A_ROLE" not in sql
    assert params == ["U1", "W1"]
    assert "W1" not in sql and "U1" not in sql
    assert '"WorkshopArtisan"' in sql
    newest, _ = review.pending_keys_sql(review.PendingFilters(newest_first=True), limit=5, offset=0)
    assert 'q."submittedAt" DESC' in newest and "JOIN" not in newest


def test_a_tasks_artisans_narrow_every_type_and_travel_as_parameters() -> None:
    filters = review.PendingFilters(artisan_ids=("A1", "A2"), created_by="U1")
    sql, params = review.pending_keys_sql(filters, limit=20, offset=0)
    assert params == ["U1", "A1", "A2"] and "A1" not in sql
    assert 't."id" IN ($2, $3)' in sql and 't."artisanId" IN ($2, $3)' in sql
    assert '"QuestionnaireInterviewArtisan"' in sql and '"ProductDocumentation" p' in sql
    assert " AND FALSE" in sql
    assert review.pending_where("process", filters)["AND"][1] == {"product": {"is": {"artisanId": {"in": ["A1", "A2"]}}}}
    assert review.pending_where("workshop", filters)["AND"][1] == {"id": {"in": []}}
