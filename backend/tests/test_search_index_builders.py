from __future__ import annotations


import pytest
from search_support import consent, every_record, needs_search_db, new_stamp, seed

from app.services import search_index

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
        w.docs = {}
        for entity_type, entity_id in every_record(w):
            w.docs[(entity_type, entity_id)] = await search_index.build(entity_type, entity_id)
        yield w
    finally:
        await db.disconnect()


@needs_search_db
async def test_no_identity_value_reaches_the_index(world):
    for key, doc in world.docs.items():
        if doc is None:
            continue
        text = " ".join(str(doc.get(f) or "") for f in ("title", "subtitle", "body", "place"))
        for secret in world.secrets:
            assert secret not in text, (key, secret)


@needs_search_db
async def test_the_identity_answer_is_skipped_and_the_practice_answer_kept(world):
    doc = world.docs[("interviews", world.interview.id)]
    assert "Indigo and madder." in doc["body"]
    assert doc["artisanIds"] == [world.consented.id]


@needs_search_db
async def test_shareable_follows_the_artisans_consent(world):
    docs = world.docs
    assert docs[("artisans", world.consented.id)]["shareable"] is True
    assert docs[("artisans", world.unconsented.id)]["shareable"] is False
    assert docs[("products", world.product_title.id)]["shareable"] is True
    assert docs[("products", world.product_body.id)]["shareable"] is False
    assert docs[("products", world.product_free.id)]["shareable"] is False
    assert docs[("tools", world.tool.id)]["shareable"] is True
    assert docs[("interviews", world.interview.id)]["shareable"] is True
    assert docs[("transcripts", world.transcript_consented.id)]["shareable"] is True
    assert docs[("processes", world.process.id)]["shareable"] is True
    assert docs[("crafts", world.craft.id)]["shareable"] is True
    assert docs[("workshops", world.workshop.id)]["shareable"] is True
    assert docs[("transcripts", world.transcript_open.id)]["shareable"] is True


@needs_search_db
async def test_withdrawn_consent_unshares_on_the_next_build(world):
    await consent(world.consented.id, False)
    try:
        assert (await search_index.build("artisans", world.consented.id))["shareable"] is False
        assert (await search_index.build("products", world.product_title.id))["shareable"] is False
    finally:
        await consent(world.consented.id, True)


@needs_search_db
async def test_missing_unknown_and_designer_types_build_nothing(world):
    assert await search_index.build("artisans", "does-not-exist") is None
    assert await search_index.build("nonsense", world.consented.id) is None
    for designer_only in ("clusters", "designWorkshops", "reports"):
        assert await search_index.build(designer_only, world.consented.id) is None


@needs_search_db
async def test_a_process_shares_only_when_its_products_artisan_does(world):
    from app.core.db import db

    doc = world.docs[("processes", world.process.id)]
    assert doc["artisanIds"] == [world.consented.id] and doc["shareable"] is True
    others = [
        await db.process.create(
            data={
                "name": f"Other {n} {world.stamp}",
                "productId": pid,
                "createdById": world.professor.id,
            }
        )
        for n, pid in enumerate((world.product_body.id, world.product_free.id))
    ]
    try:
        for process in others:
            assert (await search_index.build("processes", process.id))["shareable"] is False
        assert ("processes", others[0].id) in await search_index.dependents_of(
            "products", world.product_body.id
        )
    finally:
        await db.process.delete_many(where={"id": {"in": [p.id for p in others]}})


def test_scrub_removes_identity_shaped_text():
    text = search_index.scrub("Call 98765 01234 or 2341-2341-2346, mail a.b@c.org, year 2026")
    assert "98765" not in text and "2341" not in text and "@" not in text
    assert "2026" in text
