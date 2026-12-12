from __future__ import annotations

import hashlib
import hmac
import json
import uuid
from datetime import UTC, datetime
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from fastapi import HTTPException
from search_support import needs_search_db
from starlette.requests import Request

from app.api.routes import cross_portal_crafts as routes
from app.core.config import Settings
from app.core.db import db
from app.services import (
    craft_feed,
    craft_master,
    cross_portal,
    cross_portal_peer,
)

pytestmark = pytest.mark.anyio

EXPECTED_PORTAL = "FIELD_REPOSITORY"

TOKEN = "f" * 40
NONCE = "c" * 32
API_BASE = "http://portal.test/api"
ROUTE_PATH = "/api/cross-portal/peer/crafts"
SIGNED_PATH = "/cross-portal/peer/crafts"
REQUESTED_BY = "kalavigyan-craft-sync"

KALAVIGYAN_TOKEN = "kalavigyan-test-token-" + "x" * 20
KALAVIGYAN_NONCE = "0123456789abcdef0123456789abcdef"
KALAVIGYAN_SIGNATURE = "23cad0533be57bffb503168b57ca582581991c4929bec2785a60b9c80d12bdb6"

CRAFT_FIELDS = {
    "id",
    "slug",
    "name",
    "localName",
    "subCategoryId",
    "stateOfOrigin",
    "stateOfPractice",
    "giStatus",
    "isCatchAll",
    "craftCode",
    "status",
    "mergedIntoId",
    "aliases",
    "updatedAt",
}
CRAFT_STATUSES = {"ACTIVE", "LEGACY", "MERGED"}
GI_STATUSES = {"GI", "NON_GI", None}
ALIASES = ["Ajrak", "अजरख", "AJRAKH Print (Kutch)"]


@pytest.fixture(scope="module")
def anyio_backend():
    return "asyncio"


def kalavigyan_signature(token: str, body: bytes, nonce: str) -> str:
    head = "\n".join(("GET", SIGNED_PATH, nonce, "")).encode("utf-8")
    return hmac.new(token.strip().encode("utf-8"), head + body, hashlib.sha256).hexdigest()


def _zoned(value: Any) -> None:
    assert isinstance(value, str), value
    assert datetime.fromisoformat(value).tzinfo is not None, value


def _unique(what: str, values: list[str]) -> None:
    seen: set[str] = set()
    for value in values:
        assert value not in seen, f"{what} {value!r} appears twice"
        seen.add(value)


def assert_kalavigyan_accepts(feed: dict[str, Any], portal: str) -> None:
    assert feed["schemaVersion"] == 1
    assert feed["portal"] == portal
    _zoned(feed["generatedAt"])
    subs = [sub for category in feed["categories"] for sub in category["subCategories"]]
    _unique("category slug", [category["slug"] for category in feed["categories"]])
    _unique("sub-category id", [sub["id"] for sub in subs])
    _unique("sub-category slug", [sub["slug"] for sub in subs])
    _unique("craft id", [craft["id"] for craft in feed["crafts"]])
    _unique("craft slug", [craft["slug"] for craft in feed["crafts"]])
    _unique("code", [code["code"] for code in feed["codes"]])
    sub_ids = {sub["id"] for sub in subs}
    craft_ids = {craft["id"] for craft in feed["crafts"]}
    codes = {code["code"] for code in feed["codes"]}
    for craft in feed["crafts"]:
        assert craft["status"] in CRAFT_STATUSES, craft
        assert (craft["status"] == "MERGED") == (craft["mergedIntoId"] is not None), craft
        assert craft["mergedIntoId"] != craft["id"], craft
        assert craft["subCategoryId"] is None or craft["subCategoryId"] in sub_ids, craft
        assert craft["mergedIntoId"] is None or craft["mergedIntoId"] in craft_ids, craft
        assert craft["craftCode"] is None or craft["craftCode"] in codes, craft
        assert craft["giStatus"] in GI_STATUSES, craft
        assert isinstance(craft["isCatchAll"], bool), craft
        assert all(isinstance(alias, str) for alias in craft["aliases"]), craft
        if craft["updatedAt"] is not None:
            _zoned(craft["updatedAt"])
    for spelling in feed["spellings"]:
        assert spelling["craftCode"] in codes, spelling
        assert spelling["source"], spelling


def assert_fits_the_reader(craft: dict[str, Any]) -> None:
    assert set(craft) == CRAFT_FIELDS
    assert 1 <= len(craft["id"]) <= 64
    assert 1 <= len(craft["slug"]) <= 200
    assert 1 <= len(craft["name"]) <= 300
    assert craft["localName"] is None or len(craft["localName"]) <= 300
    assert craft["craftCode"] is None or len(craft["craftCode"]) <= 40
    assert all(len(alias) <= 300 for alias in craft["aliases"])
    assert isinstance(craft["stateOfOrigin"], list) and isinstance(craft["stateOfPractice"], list)


def _settings(**over: Any) -> SimpleNamespace:
    base = {
        "cross_portal_craft_feed_enabled": True,
        "cross_portal_token": TOKEN,
        "cross_portal_identity_enabled": False,
        "cross_portal_search_enabled": False,
        "aadhaar_fingerprint_key": None,
        "field_repository_api_url": None,
        "designer_portal_api_url": None,
    }
    base.update(over)
    return SimpleNamespace(**base)


def _request(path: str = ROUTE_PATH) -> Request:
    scope = {
        "type": "http",
        "method": "GET",
        "path": path,
        "raw_path": path.encode(),
        "query_string": b"",
        "headers": [],
        "server": ("testserver", 80),
        "scheme": "http",
    }
    return Request(scope)


class _Rows:
    def __init__(self, rows: list[Any]) -> None:
        self.rows = list(rows)

    async def find_many(self, **_kw: Any) -> list[Any]:
        return list(self.rows)

    async def group_by(self, **_kw: Any) -> list[Any]:
        return []


WHEN = datetime(2026, 11, 10, 8, 0, tzinfo=UTC)


def _craft(craft_id: str, slug: str, **over: Any) -> SimpleNamespace:
    base = {
        "id": craft_id,
        "slug": slug,
        "name": slug.replace("-", " "),
        "localName": None,
        "subCategoryId": "sub-1",
        "stateOfOrigin": ["Gujarat"],
        "stateOfPractice": ["Gujarat"],
        "giStatus": "GI",
        "isCatchAll": False,
        "craftCode": "ajrakh",
        "status": "ACTIVE",
        "mergedIntoId": None,
        "extraMetadata": None,
        "sourceSerial": None,
        "updatedAt": WHEN,
    }
    base.update(over)
    return SimpleNamespace(**base)


def _fake_client(crafts: list[Any], spellings: list[Any] | None = None) -> SimpleNamespace:
    category = SimpleNamespace(
        id="cat-1",
        slug="Textiles-Based-Craft-Category",
        name="Textiles based Craft Category",
        sortOrder=1,
        subCategories=[
            SimpleNamespace(
                id="sub-1", slug="Hand-Block-Printing", name="Hand Block Printing", sortOrder=3
            )
        ],
    )
    codes = [SimpleNamespace(code="ajrakh", name="Ajrakh")]
    return SimpleNamespace(
        craft=_Rows(crafts),
        craftcategory=_Rows([category]),
        craftcode=_Rows(codes),
        craftspelling=_Rows(spellings or []),
    )


async def test_the_switch_is_off_by_default():
    field = Settings.model_fields["cross_portal_craft_feed_enabled"]
    assert field.default is False
    assert field.alias == "CROSS_PORTAL_CRAFT_FEED_ENABLED"


async def test_off_is_404_and_a_bad_bearer_or_nonce_is_401(monkeypatch):
    monkeypatch.setattr(
        cross_portal_peer, "get_settings", lambda: _settings(cross_portal_craft_feed_enabled=False)
    )
    with pytest.raises(HTTPException) as off:
        await cross_portal_peer.require_craft_feed_peer(_request(), f"Bearer {TOKEN}", NONCE)
    assert (off.value.status_code, off.value.detail) == (404, "Not Found")

    monkeypatch.setattr(cross_portal_peer, "get_settings", _settings)
    for authorization, nonce in (
        (None, NONCE),
        ("Bearer " + "x" * 40, NONCE),
        (TOKEN, NONCE),
        (f"Bearer {TOKEN}", None),
        (f"Bearer {TOKEN}", "n" * 15),
        (f"Bearer {TOKEN}", "n" * 129),
    ):
        with pytest.raises(HTTPException) as refused:
            await cross_portal_peer.require_craft_feed_peer(_request(), authorization, nonce)
        assert (refused.value.status_code, refused.value.detail) == (401, "Not authorised.")

    request = _request()
    admitted = await cross_portal_peer.require_craft_feed_peer(request, f"Bearer {TOKEN}", NONCE)
    assert admitted.cross_portal_token == TOKEN
    assert request.state.cross_portal_nonce == NONCE


async def test_the_signature_matches_kalavigyans_own_vector():
    assert cross_portal.peer_path(ROUTE_PATH) == SIGNED_PATH
    signature = cross_portal.sign(
        KALAVIGYAN_TOKEN,
        b'{"schemaVersion":1}',
        method="GET",
        path=ROUTE_PATH,
        nonce=KALAVIGYAN_NONCE,
    )
    assert signature == KALAVIGYAN_SIGNATURE
    assert (
        kalavigyan_signature(KALAVIGYAN_TOKEN, b'{"schemaVersion":1}', KALAVIGYAN_NONCE)
        == signature
    )


async def test_the_feed_has_the_contract_shape():
    client = _fake_client(
        [_craft("c1", "Kutch-Ajrakh", localName="अजरख", extraMetadata={"aliases": ALIASES})],
        [SimpleNamespace(spelling="ajrak", label="Ajrak", craftCode="ajrakh", source="SHARED")],
    )
    feed = await craft_feed.build(client, EXPECTED_PORTAL)
    assert set(feed) == {
        "schemaVersion",
        "portal",
        "generatedAt",
        "categories",
        "crafts",
        "codes",
        "spellings",
    }
    assert feed["categories"] == [
        {
            "id": "cat-1",
            "slug": "Textiles-Based-Craft-Category",
            "name": "Textiles based Craft Category",
            "sortOrder": 1,
            "subCategories": [
                {
                    "id": "sub-1",
                    "slug": "Hand-Block-Printing",
                    "name": "Hand Block Printing",
                    "sortOrder": 3,
                }
            ],
        }
    ]
    assert feed["crafts"] == [
        {
            "id": "c1",
            "slug": "Kutch-Ajrakh",
            "name": "Kutch Ajrakh",
            "localName": "अजरख",
            "subCategoryId": "sub-1",
            "stateOfOrigin": ["Gujarat"],
            "stateOfPractice": ["Gujarat"],
            "giStatus": "GI",
            "isCatchAll": False,
            "craftCode": "ajrakh",
            "status": "ACTIVE",
            "mergedIntoId": None,
            "aliases": ALIASES,
            "updatedAt": "2026-11-10T08:00:00Z",
        }
    ]
    assert feed["codes"] == [{"code": "ajrakh", "name": "Ajrakh"}]
    assert feed["spellings"] == [
        {"spelling": "ajrak", "label": "Ajrak", "craftCode": "ajrakh", "source": "SHARED"}
    ]
    assert_kalavigyan_accepts(feed, EXPECTED_PORTAL)
    assert_fits_the_reader(feed["crafts"][0])


@pytest.fixture(scope="module")
async def world():
    await db.connect()
    stamp = uuid.uuid4().hex[:10]
    try:
        yield await _seed(stamp)
    finally:
        await _cleanup(stamp)
        await db.disconnect()


async def _seed(stamp: str) -> SimpleNamespace:
    category = await db.craftcategory.create(
        data={"slug": f"Feed-Category-{stamp}", "name": f"Feed Category {stamp}", "sortOrder": 900}
    )
    sub = await db.craftsubcategory.create(
        data={
            "slug": f"Feed-Sub-{stamp}",
            "name": f"Feed Sub {stamp}",
            "categoryId": category.id,
            "sortOrder": 1,
        }
    )
    code = await db.craftcode.create(data={"code": f"feed{stamp}", "name": f"Feed Code {stamp}"})
    spelling = await db.craftspelling.create(
        data={
            "spelling": f"feed spelling {stamp}",
            "label": f"Feed Spelling {stamp}",
            "craftCode": code.code,
            "source": "ADMIN",
        }
    )
    target = await db.craft.create(
        data={
            "name": f"Feed Target {stamp}",
            "slug": f"Feed-Target-{stamp}",
            "localName": "अजरख",
            "subCategoryId": sub.id,
            "craftCode": code.code,
            "giStatus": "GI",
            "stateOfOrigin": ["Gujarat"],
            "stateOfPractice": ["Gujarat", "Rajasthan"],
            "status": "ACTIVE",
            "extraMetadata": craft_master.as_json({"aliases": ALIASES}),
        }
    )
    merged = await db.craft.create(
        data={
            "name": f"Feed Merged {stamp}",
            "slug": f"Feed-Merged-{stamp}",
            "subCategoryId": sub.id,
            "giStatus": "NON_GI",
            "status": "MERGED",
            "mergedIntoId": target.id,
        }
    )
    legacy = await db.craft.create(
        data={"name": f"Feed Legacy {stamp}", "slug": f"Feed-Legacy-{stamp}", "status": "LEGACY"}
    )
    orphan = await db.craft.create(
        data={"name": f"Feed Orphan {stamp}", "slug": f"Feed-Orphan-{stamp}", "status": "MERGED"}
    )
    return SimpleNamespace(
        stamp=stamp,
        category=category,
        sub=sub,
        code=code,
        spelling=spelling,
        target=target,
        merged=merged,
        legacy=legacy,
        orphan=orphan,
    )


async def _cleanup(stamp: str) -> None:
    mine = {"slug": {"contains": stamp}}
    await db.craft.update_many(where=mine, data={"mergedIntoId": None})
    await db.craft.delete_many(where=mine)
    await db.craftspelling.delete_many(where={"craftCode": f"feed{stamp}"})
    await db.craftcode.delete_many(where={"code": f"feed{stamp}"})
    await db.craftsubcategory.delete_many(where=mine)
    await db.craftcategory.delete_many(where=mine)


async def _get(
    monkeypatch,
    *,
    settings: SimpleNamespace | None = None,
    token: str | None = TOKEN,
    nonce: str | None = NONCE,
) -> httpx.Response:
    from app.main import app as application

    chosen = settings or _settings()
    monkeypatch.setattr(cross_portal_peer, "get_settings", lambda: chosen)
    headers = {"Accept": "application/json", cross_portal.REQUESTED_BY_HEADER: REQUESTED_BY}
    if token is not None:
        headers["Authorization"] = f"Bearer {token}"
    if nonce is not None:
        headers[cross_portal.NONCE_HEADER] = nonce
    transport = httpx.ASGITransport(app=application)
    async with httpx.AsyncClient(transport=transport) as client:
        return await client.get(f"{API_BASE}{SIGNED_PATH}", headers=headers)


@needs_search_db
async def test_each_call_writes_one_access_log_row(world, monkeypatch):
    before = await db.crossportalaccesslog.count(where={"action": routes.ACTION_CRAFT_FEED})
    response = await _get(monkeypatch)
    assert response.status_code == 200
    assert (
        await db.crossportalaccesslog.count(where={"action": routes.ACTION_CRAFT_FEED})
        == before + 1
    )
    row = await db.crossportalaccesslog.find_first(
        where={"action": "CRAFT_FEED"}, order={"createdAt": "desc"}
    )
    assert (row.action, row.outcome, row.remoteUserId) == ("CRAFT_FEED", "OK", REQUESTED_BY)
    assert row.resultCount == len(json.loads(response.content)["crafts"])
    refused = await _get(monkeypatch, token="x" * 40)
    assert refused.status_code == 401
    assert await db.crossportalaccesslog.count(where={"action": "CRAFT_FEED"}) == before + 1
