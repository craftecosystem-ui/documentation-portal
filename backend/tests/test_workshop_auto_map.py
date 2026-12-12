import asyncio
from datetime import UTC, datetime, timedelta, timezone
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from fastapi import FastAPI

from access_roster_fakes import FakeTable, install
from app.api.router import api_router
from app.core import deps
from app.services import workshop_auto_map, workshop_inference
from app.services.workshop_auto_map import maybe_run_nightly_auto_map
from app.services.workshop_inference import (
    RUNG_ARTISANS,
    RUNG_PARENT,
    RUNG_WINDOW,
    BucketPlan,
    LadderRun,
    RowPlan,
    BUCKET_KEYS,
)

IST = timezone(timedelta(hours=5, minutes=30))


class _Db:
    def __init__(self, **seeds: list[dict[str, Any]]) -> None:
        object.__setattr__(self, "_tables", {name: FakeTable({}, rows) for name, rows in seeds.items()})

    def __getattr__(self, name: str) -> Any:
        tables = object.__getattribute__(self, "_tables")
        if name not in tables:
            tables[name] = FakeTable({}, [])
        return tables[name]


def _run() -> LadderRun:
    plans = {bucket: BucketPlan(bucket=bucket) for bucket in BUCKET_KEYS}
    media = plans["media"]
    media.rows = [
        RowPlan(id="m-parent", title="clip.m4a", workshopId="w1", rung=RUNG_PARENT, candidates=["w1"]),
        RowPlan(id="m-window", title="photo.jpg", workshopId="w1", rung=RUNG_WINDOW, candidates=["w1"]),
        RowPlan(id="m-stuck", title="lost.jpg", reason="NO_EVIDENCE"),
    ]
    media.unassigned = 3
    interviews = plans["interviews"]
    interviews.rows = [RowPlan(id="i-art", title="Sitting", workshopId="w1", rung=RUNG_ARTISANS, candidates=["w1"])]
    interviews.unassigned = 1
    return LadderRun(plans=plans, workshopTitles={"w1": "2nd Toolkit Workshop"}, windows=[])


@pytest.fixture()
def db(monkeypatch: pytest.MonkeyPatch):
    fake = _Db(
        appsetting=[{"id": "singleton", "workshopAutoMapEnabled": True, "workshopAutoMapLastRunAt": None, "batchTimezone": "Asia/Kolkata"}],
        mediafile=[
            {"id": "m-parent", "workshopId": None},
            {"id": "m-window", "workshopId": None},
            {"id": "m-stuck", "workshopId": None},
        ],
        questionnaireinterview=[{"id": "i-art", "workshopId": None}],
    )
    install(monkeypatch, fake)

    async def fake_ladder() -> LadderRun:
        return _run()

    monkeypatch.setattr(workshop_inference, "run_ladder", fake_ladder)
    workshop_auto_map._last_checked.clear()
    workshop_auto_map._last_scrubbed.clear()
    return fake


def _workshop_of(fake: _Db, table: str, row_id: str) -> Any:
    return next(row.workshopId for row in getattr(fake, table).rows if row.id == row_id)


def test_the_job_files_only_the_rows_their_parent_settles(db: _Db) -> None:
    now = datetime(2026, 10, 20, 2, 30, tzinfo=IST)
    result = asyncio.run(maybe_run_nightly_auto_map(now, force_check=True))
    assert result is not None and result["applied"] == 1
    assert _workshop_of(db, "mediafile", "m-parent") == "w1"
    assert _workshop_of(db, "mediafile", "m-window") is None
    assert _workshop_of(db, "questionnaireinterview", "i-art") is None
    settings = db.appsetting.rows[0]
    assert settings.workshopAutoMapLastRunAt == now
    assert settings.workshopAutoMapLastResult.data["applied"] == 1


def test_a_second_ask_the_same_night_does_nothing(db: _Db) -> None:
    now = datetime(2026, 10, 20, 2, 30, tzinfo=IST)
    asyncio.run(maybe_run_nightly_auto_map(now, force_check=True))
    assert asyncio.run(maybe_run_nightly_auto_map(datetime(2026, 10, 20, 4, 0, tzinfo=IST), force_check=True)) is None


def test_switched_off_it_files_nothing(db: _Db) -> None:
    db.appsetting.rows[0].workshopAutoMapEnabled = False
    assert asyncio.run(maybe_run_nightly_auto_map(datetime(2026, 10, 20, 2, 30, tzinfo=IST), force_check=True)) is None
    assert _workshop_of(db, "mediafile", "m-parent") is None


_CURRENT: dict[str, Any] = {"user": None}
_APP = FastAPI()
_APP.include_router(api_router)
_APP.dependency_overrides[deps.get_current_user] = lambda: _CURRENT["user"]


def _call(method: str, path: str, body: Any = None) -> httpx.Response:
    async def run() -> httpx.Response:
        transport = httpx.ASGITransport(app=_APP)
        async with httpx.AsyncClient(transport=transport, base_url="http://map.test") as client:
            return await client.request(method, f"/api{path}", json=body)

    return asyncio.run(run())


def _user(role: str) -> SimpleNamespace:
    return SimpleNamespace(id=f"u-{role}", email="x@example.test", name=role, role=role, canManageWorkshops=False,
                           canManageCrafts=False, canManageQuestionnaire=False, canDownloadDataset=False,
                           canReview=False, canViewProvenance=False)


def test_only_an_admin_may_switch_it(db: _Db) -> None:
    _CURRENT["user"] = _user("PROFESSOR")
    assert _call("PUT", "/workshops/unmapped/auto", {"enabled": False}).status_code == 403
    assert db.appsetting.rows[0].workshopAutoMapEnabled is True


def test_switching_the_filing_off_never_switches_off_the_snapshot_scrub(db: _Db) -> None:
    from prisma import Json

    db.appsetting.rows[0].workshopAutoMapEnabled = False
    long_ago = datetime(2026, 8, 1, tzinfo=UTC)
    db.artisanmerge.rows.append(
        SimpleNamespace(
            id="mg1",
            status="DONE",
            createdAt=long_ago,
            mergedSnapshot=Json({"aadhaarNumber": "234123412346", "pehchanCardNumber": "PC12345678"}),
            survivorBefore=Json({}),
            survivorAfter=Json({}),
        )
    )
    now = datetime(2026, 10, 20, 2, 30, tzinfo=IST)
    assert asyncio.run(maybe_run_nightly_auto_map(now, force_check=True)) is None
    snap = db.artisanmerge.rows[0].mergedSnapshot
    snap = getattr(snap, "data", snap)
    assert snap["aadhaarNumber"] == "XXXX XXXX 2346" and snap["pehchanCardNumber"] == "XXXX5678"
    assert workshop_auto_map._last_scrubbed["at"] == now
