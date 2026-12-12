from __future__ import annotations

import asyncio

import pytest
from search_support import consent, document, index_world, needs_search_db, new_stamp, seed

from app.services import search_indexer

pytestmark = [needs_search_db, pytest.mark.anyio]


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


async def _clear_queue() -> None:
    from app.core.db import db

    await db.execute_raw('DELETE FROM "SearchIndexQueue"')


async def _queued() -> set[tuple[str, str]]:
    from app.core.db import db

    rows = await db.query_raw('SELECT "entityType", "entityId" FROM "SearchIndexQueue"')
    return {(r["entityType"], r["entityId"]) for r in rows}


async def _drain_all() -> None:
    while await search_indexer.drain(batch=500):
        pass


async def test_a_delete_removes_the_document_at_once(world):
    from app.core.db import db

    craft = await db.craft.create(data={"name": f"Short lived {world.stamp}"})
    await search_indexer.index_one("crafts", craft.id)
    assert await document("crafts", craft.id) is not None
    await _clear_queue()
    await db.craft.delete(where={"id": craft.id})
    assert await document("crafts", craft.id) is None
    assert ("crafts", craft.id) not in await _queued()


async def test_a_media_delete_removes_both_its_documents(world):
    from app.core.db import db

    media = await db.mediafile.create(
        data={
            "originalFilename": f"gone-{world.stamp}.mp3",
            "objectKey": f"search/{world.stamp}/gone.mp3",
            "mediaType": "AUDIO",
            "mimeType": "audio/mpeg",
            "sizeBytes": 1,
            "bucket": "test-bucket",
            "uploadedById": world.professor.id,
            "transcriptText": "Short lived words.",
        }
    )
    await search_indexer.index_one("media", media.id)
    await search_indexer.index_one("transcripts", media.id)
    await db.mediafile.delete(where={"id": media.id})
    assert await document("media", media.id) is None
    assert await document("transcripts", media.id) is None


async def test_a_consent_change_reaches_the_artisan_and_its_dependents(world):
    assert (await document("products", world.product_body.id))["shareable"] is False
    await _clear_queue()
    await consent(world.unconsented.id, True)
    assert ("artisans", world.unconsented.id) in await _queued()
    await _drain_all()
    assert (await document("artisans", world.unconsented.id))["shareable"] is True
    assert (await document("products", world.product_body.id))["shareable"] is True

    await consent(world.unconsented.id, False)
    await _drain_all()
    assert (await document("artisans", world.unconsented.id))["shareable"] is False
    assert (await document("products", world.product_body.id))["shareable"] is False


async def test_a_drain_keeps_what_it_read_until_it_has_built_it(world, monkeypatch):

    await _clear_queue()
    await search_indexer.enqueue("crafts", world.craft.id)

    async def dies(*_a, **_k):
        raise asyncio.CancelledError

    monkeypatch.setattr(search_indexer, "index_one", dies)
    with pytest.raises(asyncio.CancelledError):
        await search_indexer.drain()
    assert ("crafts", world.craft.id) in await _queued()
    monkeypatch.undo()
    await _drain_all()
    assert await _queued() == set()


async def test_a_failed_build_is_queued_again_and_the_rest_cleared(world, monkeypatch):

    await _clear_queue()
    await search_indexer.enqueue("crafts", world.craft.id)
    await search_indexer.enqueue("crafts", world.other_craft.id)
    real = search_indexer.index_one

    async def one_fails(entity_type, entity_id):
        if entity_id == world.craft.id:
            raise RuntimeError("build failed")
        return await real(entity_type, entity_id)

    monkeypatch.setattr(search_indexer, "index_one", one_fails)
    assert await search_indexer.drain() == 2
    assert await _queued() == {("crafts", world.craft.id)}
    monkeypatch.undo()
    await _drain_all()
