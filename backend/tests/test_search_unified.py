from __future__ import annotations

from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import HTTPException
from search_support import index_world, needs_search_db, new_stamp, seed, user_ns

from app.api.routes import search as routes
from app.services import search_query

pytestmark = pytest.mark.anyio


@pytest.fixture(scope="module")
def anyio_backend():
    return "asyncio"


@pytest.fixture(scope="module")
async def world():
    from app.core.db import db

    await db.connect()
    try:
        w = await seed(new_stamp())
        await index_world(w)
        yield w
    finally:
        await db.disconnect()


def _settings(**over: Any) -> SimpleNamespace:
    base = {
        "unified_search_enabled": True,
        "search_embeddings_enabled": False,
        "search_embedding_provider": "openai",
        "search_embedding_model": "text-embedding-3-small",
        "openai_api_key": None,
        "gemini_api_keys": [],
        "cross_portal_search_enabled": False,
        "cross_portal_token": None,
        "aadhaar_fingerprint_key": None,
        "designer_portal_api_url": None,
    }
    base.update(over)
    return SimpleNamespace(**base)


@pytest.fixture
def settings(monkeypatch):
    s = _settings()
    monkeypatch.setattr(routes, "get_settings", lambda: s)
    return s


async def _search(user: Any, q: str, **kw: Any) -> dict[str, Any]:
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
    return await routes.unified_search(current_user=user_ns(user), q=q, **args)


def _ids(result: dict[str, Any], kind: str) -> list[str]:
    group = next((g for g in result["groups"] if g["type"] == kind), None)
    return [i["id"] for i in group["items"]] if group else []


def _scope(w, types: list[str]) -> search_query.Scope:
    return search_query.Scope(types=types, craft_ids=[w.craft.id])


@needs_search_db
async def test_an_exact_title_hit_ranks_first(world):
    result = await search_query.run("indigo stole", _scope(world, ["products"]), limit=5)
    ids = [i["id"] for i in result.items["products"]]
    assert ids[0] == world.product_title.id
    assert world.product_body.id in ids


@needs_search_db
async def test_the_all_view_pages_every_group_to_its_last_record(world, settings):
    first = await _search(world.professor, world.stamp, limit=2, page=1)
    second = await _search(world.professor, world.stamp, limit=2, page=2)
    assert second["page"] == 2 and second["limit"] == 2
    totals = {g["type"]: g["total"] for g in first["groups"]}
    assert {g["type"]: g["total"] for g in second["groups"]} == totals
    for kind, total in totals.items():
        seen = _ids(first, kind) + _ids(second, kind)
        assert len(set(seen)) == len(seen) == min(total, 4), kind
    products = _ids(first, "products") + _ids(second, "products")
    assert len(products) == 3
    beyond = await _search(world.professor, world.stamp, limit=2, page=3)
    assert {g["type"]: g["total"] for g in beyond["groups"]} == totals
    assert _ids(beyond, "products") == []


@needs_search_db
async def test_the_query_is_cleaned_and_bounded(world, settings):
    cleaned = await _search(world.professor, f"\x00{world.stamp}\x00")
    assert cleaned["query"] == world.stamp
    with pytest.raises(HTTPException) as short:
        await _search(world.professor, "a")
    assert short.value.status_code == 422
    with pytest.raises(HTTPException) as unknown:
        await _search(world.professor, world.stamp, types=["nonsense"])
    assert unknown.value.status_code == 422


@needs_search_db
async def test_designer_only_types_ask_nothing_of_this_index(world, settings):
    result = await _search(world.professor, world.stamp, types=["designWorkshops", "clusters"])
    assert result["groups"] == [] and result["typesRefused"] == []


async def test_the_route_is_absent_while_the_flag_is_off(monkeypatch):
    monkeypatch.setattr(routes, "get_settings", lambda: _settings(unified_search_enabled=False))
    with pytest.raises(HTTPException) as off:
        await routes.unified_search(
            current_user=SimpleNamespace(id="u1", email="u@example.org", role="RESEARCHER"),
            q="indigo",
            types=None,
            scope="all",
            limit=5,
            type=None,
            page=1,
            craftId=None,
            place=None,
            dateFrom=None,
            dateTo=None,
            workshopIds=None,
        )
    assert off.value.status_code == 404


def test_build_sql_applies_the_scope_in_every_list():
    sql, params = search_query.build_sql(
        "indigo", search_query.Scope(types=["artisans"]), limit=5, qvec="[0]"
    )
    assert sql.count("FROM base b") >= 4
    assert "d.\"audience\" = 'ALL'" in sql and "<=> " in sql
    assert params[0] == "indigo"


def test_the_peer_scope_rechecks_consent_in_sql():
    scope = search_query.Scope(types=["products"], shareable_only=True, require_artisan_consent=True)
    sql, _params = search_query.build_sql("indigo", scope, limit=5)
    assert 'd."shareable"' in sql
    assert '"ArtisanSharingConsent"' in sql and 'c."granted" IS NOT TRUE' in sql


async def test_an_unknown_sort_is_422(settings):
    for bad in ("relevance:asc", "size:desc", "name", "name:asc,id"):
        with pytest.raises(HTTPException) as refused:
            await routes.unified_search(
                current_user=SimpleNamespace(id="u1", email="u@example.org", role="RESEARCHER"),
                q="indigo",
                types=None,
                scope="local",
                limit=5,
                type=None,
                page=1,
                craftId=None,
                place=None,
                dateFrom=None,
                dateTo=None,
                workshopIds=None,
                artisanIds=None,
                sort=bad,
            )
        assert refused.value.status_code == 422, bad
