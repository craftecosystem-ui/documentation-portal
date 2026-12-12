from __future__ import annotations

import json
from datetime import UTC, datetime
from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import HTTPException

from app.api.routes import map_coverage as routes
from app.core import deps
from app.services import access, coverage, lgd

pytestmark = pytest.mark.anyio

BARMER = lgd.district_lgd("Rajasthan", "Barmer")
JAIPUR = lgd.district_lgd("Rajasthan", "Jaipur")
KACHCHH = lgd.district_lgd("Gujarat", "Kachchh")
RAJASTHAN = lgd.state_lgd("Rajasthan")
@pytest.fixture(scope="module")
def anyio_backend():
    return "asyncio"


def ns(**kw: Any) -> SimpleNamespace:
    return SimpleNamespace(**kw)


def loc(state=None, district=None, lat=None, lon=None) -> SimpleNamespace:
    return ns(
        state=state,
        district=district,
        subjectLatitude=lat,
        subjectLongitude=lon,
        address="12 Secret Lane",
        village="Hidden",
        pincode="344001",
    )


AJRAKH = ns(id="cr1", name="Ajrakh", craftCode="ajrakh")
BLOCK = ns(id="cr2", name="Some Local Print", craftCode=None)
DPD = ns(workshopType="DESIGN_PROTOTYPE")


class Table:
    def __init__(self, rows: list[Any] | None = None) -> None:
        self.rows = list(rows or [])
        self.created: list[dict[str, Any]] = []

    async def find_many(self, where=None, include=None, take=None, order=None):
        rows = self.rows
        if where and "source" in where:
            rows = [r for r in rows if getattr(r, "source", None) == where["source"]]
        return rows[:take] if take else rows

    async def find_unique(self, where):
        if "id" in where:
            return next((r for r in self.rows if r.id == where["id"]), None)
        key = where["rawStateKey_rawDistrictKey"]
        return next(
            (
                r
                for r in self.rows
                if r.rawStateKey == key["rawStateKey"] and r.rawDistrictKey == key["rawDistrictKey"]
            ),
            None,
        )

    async def create(self, data):
        row = ns(id=f"row{len(self.rows) + 1}", createdAt=datetime.now(UTC), **data)
        self.rows.append(row)
        self.created.append(data)
        return row

    async def delete(self, where):
        self.rows = [r for r in self.rows if r.id != where["id"]]


def corpus() -> SimpleNamespace:
    workshops = Table(
        [
            ns(
                id="w1",
                title="Ajrakh at Barmer",
                workshopType="DESIGN_PROTOTYPE",
                startDate=datetime(2026, 3, 31, 18, 29, tzinfo=UTC),
                date=datetime(2026, 3, 31, tzinfo=UTC),
                place="Barmer",
                location=loc("Rajasthan", "Barmer", 25.75, 71.39),
                crafts=[ns(craft=AJRAKH)],
            ),
            ns(
                id="w2",
                title="Kutch visit",
                workshopType="OTHER",
                startDate=datetime(2026, 3, 31, 18, 30, tzinfo=UTC),
                date=datetime(2026, 4, 1, tzinfo=UTC),
                place="Bhuj",
                location=loc("Gujarat", "Kutch"),
                crafts=[ns(craft=BLOCK)],
            ),
            ns(
                id="w3",
                title="Legacy prose workshop",
                workshopType="OTHER",
                startDate=None,
                date=datetime(2024, 6, 1, tzinfo=UTC),
                place="Somewhere Unmapped",
                location=None,
                crafts=[],
            ),
        ]
    )
    artisans = Table(
        [
            ns(
                id="a1",
                name="Meena Devi",
                aadhaarNumber="234123412346",
                pehchanCardNumber="PEH1",
                phone="9999999999",
                place="Barmer",
                createdAt=datetime(2025, 5, 1, tzinfo=UTC),
                craft=AJRAKH,
                workshop=DPD,
                location=loc("Rajasthan", "Barmer"),
            ),
            ns(
                id="a2",
                name="Ravi",
                aadhaarNumber=None,
                pehchanCardNumber=None,
                phone=None,
                place="Bagru",
                createdAt=datetime(2025, 5, 1, tzinfo=UTC),
                craft=None,
                workshop=None,
                location=loc("Rajasthan", "Kachchh"),
            ),
        ]
    )
    products = Table(
        [
            ns(
                id="p1",
                productName="Stole",
                craftName="Ajrakh",
                place="Barmer",
                createdAt=datetime(2025, 7, 1, tzinfo=UTC),
                craft=None,
                workshop=DPD,
                location=loc("Rajasthan", "Barmer"),
            )
        ]
    )
    tools = Table([])
    media = Table(
        [
            ns(
                id="m1",
                originalFilename="IMG_1.jpg",
                createdAt=datetime(2025, 7, 1, tzinfo=UTC),
                craft=AJRAKH,
                workshop=DPD,
                location=loc("Atlantis", "Nowhere"),
            )
        ]
    )
    return ns(
        workshop=workshops,
        artisan=artisans,
        productdocumentation=products,
        tooldocumentation=tools,
        mediafile=media,
        geoalias=Table([]),
        craftspelling=Table([]),
        recordrevision=Table([]),
    )


@pytest.fixture
def world(monkeypatch):
    client = corpus()
    coverage.clear_cache()

    async def reader(run):
        return await run(client)

    monkeypatch.setattr(coverage, "reader", reader)
    monkeypatch.setattr(routes, "db", client)
    monkeypatch.setattr(access, "db", client)
    yield client
    coverage.clear_cache()


USER = ns(id="u1", role="VOLUNTEER")
ADMIN = ns(id="admin1", role="ADMIN")


async def _coverage(user=USER, **kw) -> dict[str, Any]:
    params = {"level": None, "craftCode": None, "scheme": None, "fy": None, "stateLgd": None}
    params.update(kw)
    return await routes.map_coverage(current_user=user, **params)


def _unit(body, district) -> dict[str, Any]:
    return next(u for u in body["units"] if u["districtLgd"] == district)


def _keys(value: Any) -> set[str]:
    if isinstance(value, dict):
        return set(value) | {k for v in value.values() for k in _keys(v)}
    if isinstance(value, list):
        return {k for v in value for k in _keys(v)}
    return set()


async def test_no_identity_or_address_field_ever_leaves(world):
    body = await _coverage(user=ADMIN)
    records = await routes.coverage_unit_records(
        RAJASTHAN, BARMER, current_user=ADMIN, level=None, craftCode=None, scheme=None, fy=None,
        bucket=None, cursor=None,
    )
    text = json.dumps([body, records], default=str)
    for prefix in coverage.FORBIDDEN_KEY_PREFIXES:
        assert not [k for k in _keys(json.loads(text)) if k.lower().startswith(prefix)], prefix
    assert "234123412346" not in text and "PEH1" not in text and "9999999999" not in text
    assert "Secret Lane" not in text and "344001" not in text


async def test_unmatched_and_aliases_are_admin_only():
    with pytest.raises(HTTPException) as err:
        await deps.require_admin(USER)
    assert err.value.status_code == 403
    assert await deps.require_admin(ADMIN) is ADMIN


async def test_an_alias_moves_the_rows_and_is_audited(world):
    created = await routes.create_alias(
        routes.AliasIn(rawState="Atlantis", rawDistrict="Nowhere", stateLgd=RAJASTHAN, districtLgd=JAIPUR),
        current_user=ADMIN,
    )
    assert created["state"] == "Rajasthan" and created["district"] == "Jaipur"
    assert world.geoalias.created[0]["rawStateKey"] == "atlantis"
    revision = world.recordrevision.created[0]
    assert revision["recordType"] == "geoalias" and revision["editedById"] == "admin1"
    body = await _coverage()
    assert _unit(body, JAIPUR)["counts"]["media"] == 1
    assert body["unmatched"]["count"] == 2

    with pytest.raises(HTTPException) as err:
        await routes.create_alias(
            routes.AliasIn(rawState="atlantis", rawDistrict="NOWHERE", stateLgd=RAJASTHAN, districtLgd=None),
            current_user=ADMIN,
        )
    assert err.value.status_code == 409

    response = await routes.delete_alias(created["id"], current_user=ADMIN)
    assert response.status_code == 204
    assert len(world.recordrevision.created) == 2
    assert (await _coverage())["unmatched"]["count"] == 3


async def test_an_alias_to_a_district_of_another_state_is_refused(world):
    with pytest.raises(HTTPException) as err:
        await routes.create_alias(
            routes.AliasIn(rawState="Kutchh", rawDistrict="", stateLgd=RAJASTHAN, districtLgd=KACHCHH),
            current_user=ADMIN,
        )
    assert err.value.status_code == 422
    assert world.geoalias.rows == [] and world.recordrevision.created == []
