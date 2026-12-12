from __future__ import annotations

import json
from types import SimpleNamespace
from typing import Any

import pytest
import requests
from fastapi import HTTPException

from app.api.routes import search as routes
from app.services import cross_portal, cross_portal_client, search_query
from app.services import unified_search as us

pytestmark = pytest.mark.anyio

TOKEN = "c" * 40
KEY = "k" * 40
URL = "https://api.designer.example/api"


@pytest.fixture(scope="module")
def anyio_backend():
    return "asyncio"


def _settings(**over: Any) -> SimpleNamespace:
    base = {
        "unified_search_enabled": True,
        "search_embeddings_enabled": False,
        "openai_api_key": None,
        "gemini_api_keys": [],
        "cross_portal_identity_enabled": False,
        "cross_portal_search_enabled": True,
        "cross_portal_token": TOKEN,
        "aadhaar_fingerprint_key": KEY,
        "designer_portal_api_url": URL,
    }
    base.update(over)
    return SimpleNamespace(**base)


LOCAL_ITEM = {
    "id": "a1",
    "type": "artisans",
    "title": "Ramesh Kumar",
    "subtitle": "Indigo",
    "snippet": "",
    "highlights": [],
    "place": "Bagru",
    "craftCodes": [],
    "artisanIds": ["a1"],
    "recordDate": None,
    "openPath": "/artisans/a1",
    "score": 0.03,
}


def _peer_item(item_id: str, linked: list[str]) -> dict[str, Any]:
    return {
        "type": "artisans",
        "id": item_id,
        "title": f"Designer {item_id}",
        "subtitle": "Bandhani",
        "snippet": "tie and dye",
        "highlights": [[0, 3]],
        "place": "Bhuj",
        "craftCodes": ["bandhani"],
        "recordDate": None,
        "openUrl": f"https://designer.example/artisans/{item_id}",
        "linkedArtisanIds": linked,
        "phone": "9999999999",
    }


def _peer_answer() -> dict[str, Any]:
    return {
        "mode": "text",
        "groups": [
            {
                "type": "artisans",
                "total": 4,
                "items": [
                    _peer_item("dp9", []),
                    _peer_item("dp-consented", ["fr-yes"]),
                    _peer_item("dp-withdrawn", ["fr-no"]),
                ],
            },
            {"type": "designWorkshops", "total": 1, "items": [
                {**_peer_item("dw1", []), "type": "designWorkshops"},
            ]},
            {"type": "nonsense", "total": 1, "items": [{"id": "x"}]},
        ],
    }


class FakeTable:
    def __init__(self, rows=None):
        self.rows = list(rows or [])
        self.created: list[dict[str, Any]] = []

    async def find_unique(self, where):
        return next((SimpleNamespace(**r) for r in self.rows if r["id"] == where["id"]), None)

    async def find_many(self, where):
        wanted = set(where["artisanId"]["in"])
        return [
            SimpleNamespace(**r)
            for r in self.rows
            if r["artisanId"] in wanted and r["granted"] is where.get("granted", r["granted"])
        ]

    async def create(self, data):
        self.created.append(data)
        return SimpleNamespace(**data)


@pytest.fixture
def world(monkeypatch):
    settings = _settings()
    peer_calls: list[dict[str, Any]] = []
    answers: dict[str, Any] = {"/search": (200, _peer_answer())}

    async def fake_peer(
        s, method, path, *, body=None, requested_by=None, timeout=None, search=False, params=None
    ):
        peer_calls.append({"path": path, "body": body, "timeout": timeout, "search": search})
        answer = answers[path]
        if isinstance(answer, Exception):
            raise answer
        return answer

    async def fake_run(q, scope, *, limit, offset=0, qvec=None, sort=None):
        world.scope = scope
        world.sort = sort
        return search_query.Result(
            mode="text", items={"artisans": [dict(LOCAL_ITEM)]}, totals={"artisans": 1}
        )

    fake_db = SimpleNamespace(
        craft=FakeTable(
            [{"id": "c-coded", "craftCode": "bandhani"}, {"id": "c-bare", "craftCode": None}]
        ),
        crossportalaccesslog=FakeTable(),
        artisansharingconsent=FakeTable(
            [{"artisanId": "fr-yes", "granted": True}, {"artisanId": "fr-no", "granted": False}]
        ),
    )
    world = SimpleNamespace(
        settings=settings, peer_calls=peer_calls, answers=answers, db=fake_db, scope=None, sort=None
    )
    monkeypatch.setattr(routes, "get_settings", lambda: world.settings)
    monkeypatch.setattr(routes, "db", fake_db)
    monkeypatch.setattr(us, "db", fake_db)
    monkeypatch.setattr(routes, "peer_call", fake_peer)
    monkeypatch.setattr(us, "peer_call", fake_peer)
    monkeypatch.setattr(search_query, "run", fake_run)
    return world


def _user(role: str = "RESEARCHER") -> SimpleNamespace:
    return SimpleNamespace(id="u1", email="r@example.org", role=role)


async def _search(role: str = "RESEARCHER", q: str = "indigo", **kw: Any) -> dict[str, Any]:
    args = {
        "types": None,
        "scope": "all",
        "limit": 5,
        "type": None,
        "page": 1,
        "craftId": None,
        "place": None,
        "dateFrom": None,
        "dateTo": None,
        "workshopIds": None,
    }
    args.update(kw)
    return await routes.unified_search(current_user=_user(role), q=q, **args)


async def test_designer_items_naming_an_unconsented_artisan_are_dropped(world):
    result = await _search()
    group = result["groups"][0]
    ids = [i["id"] for i in group["items"]]
    assert "dp9" in ids and "dp-consented" in ids
    assert "dp-withdrawn" not in ids
    assert (group["localTotal"], group["remoteTotal"], group["total"]) == (1, 3, 4)


async def test_a_peer_timeout_is_unavailable_and_local_results_still_return(world):
    world.answers["/search"] = cross_portal_client.PeerUnavailable("down")
    result = await _search()
    assert result["remote"]["status"] == "unavailable"
    assert [i["id"] for i in result["groups"][0]["items"]] == ["a1"]


async def test_a_field_contributor_is_not_permitted_and_no_call_is_made(world):
    result = await _search(role="FIELD_CONTRIBUTOR")
    assert result["remote"]["status"] == "notPermitted"
    assert world.peer_calls == []
    volunteer = await _search(role="CROWDSOURCE_VOLUNTEER")
    assert volunteer["remote"]["status"] == "notPermitted"
    assert [i["id"] for i in volunteer["groups"][0]["items"]] == ["a1"]


async def test_local_scope_and_switch_off_make_no_call(world):
    assert (await _search(scope="local"))["remote"]["status"] == "off"
    world.settings = _settings(cross_portal_search_enabled=False)
    assert (await _search())["remote"]["status"] == "off"
    world.settings = _settings(designer_portal_api_url=None)
    assert (await _search())["remote"]["status"] == "off"
    assert world.peer_calls == []


class _Response:
    def __init__(self, status_code: int, content: bytes, signature: str | None):
        self.status_code = status_code
        self.content = content
        self.headers = {cross_portal.SIGNATURE_HEADER: signature} if signature else {}


async def test_an_unsigned_or_forged_answer_is_unavailable(monkeypatch):
    settings = _settings()
    body = json.dumps({"mode": "text", "groups": []}).encode()
    seen: dict[str, Any] = {}

    def forged(method, url, headers, data, params, timeout):
        seen.update(url=url, timeout=timeout)
        nonce = headers[cross_portal.NONCE_HEADER]
        return _Response(
            200, body, cross_portal.sign("x" * 40, body, method=method, path=url, nonce=nonce)
        )

    monkeypatch.setattr(cross_portal_client.requests, "request", forged)
    status, payload = await us.ask_peer(
        settings, _user(), q="indigo", types=None, limit=5, one_type=None, page=1, filters={}
    )
    assert (status, payload) == ("unavailable", {})
    assert seen["url"] == f"{URL}/cross-portal/peer/search"
    assert seen["timeout"] == cross_portal_client.SEARCH_TIMEOUT_SECONDS

    def timeout(*_a, **_k):
        raise requests.Timeout("slow")

    monkeypatch.setattr(cross_portal_client.requests, "request", timeout)
    assert (
        await us.ask_peer(
            settings, _user(), q="indigo", types=None, limit=5, one_type=None, page=1, filters={}
        )
    )[0] == "unavailable"

    def good(method, url, headers, data, params, timeout):
        nonce = headers[cross_portal.NONCE_HEADER]
        signature = cross_portal.sign(
            TOKEN, body, method=method, path="/api/cross-portal/peer/search", nonce=nonce
        )
        return _Response(200, body, signature)

    monkeypatch.setattr(cross_portal_client.requests, "request", good)
    assert (
        await us.ask_peer(
            settings, _user(), q="indigo", types=None, limit=5, one_type=None, page=1, filters={}
        )
    ) == ("ok", {"mode": "text", "groups": []})


def test_the_shared_vocabulary_matches_the_contract():
    assert cross_portal.SEARCH_TYPES == (
        "artisans", "crafts", "clusters", "workshops", "designWorkshops", "interviews",
        "transcripts", "reports", "products", "tools", "processes", "media",
    )
    assert "FIELD_CONTRIBUTOR" not in cross_portal.CROSS_PORTAL_SEARCH_ROLES
    assert "CROWDSOURCE_VOLUNTEER" not in cross_portal.CROSS_PORTAL_SEARCH_ROLES
    assert cross_portal.PEER_ITEM_KEYS == (
        "type", "id", "title", "subtitle", "snippet", "highlights", "place", "craftCodes",
        "recordDate", "openUrl", "startMs", "mediaType",
    )


@pytest.mark.parametrize(
    "bad", ["relevance:asc", "name:up", "NAME:ASC"]
)
async def test_an_unknown_sort_is_422_and_nothing_is_asked(world, bad):
    with pytest.raises(HTTPException) as refused:
        await _search(sort=bad)
    assert refused.value.status_code == 422
    assert world.peer_calls == [] and world.scope is None
