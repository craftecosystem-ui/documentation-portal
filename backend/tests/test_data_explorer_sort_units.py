from __future__ import annotations

import asyncio
from datetime import UTC, datetime
from types import SimpleNamespace

import pytest

from app.services.data_explorer import browse, sorting, tree


def _media(**fields):
    base = {
        "recordedAt": None,
        "createdAt": None,
        "updatedAt": None,
        "mediaType": "IMAGE",
        "status": "PENDING",
        "workshopId": "w1",
        "artisanId": "a1",
        "craftId": "c1",
    }
    base.update(fields)
    return SimpleNamespace(**base)


def _file(name, ident, **media):
    kind = media.pop("kind", "IMAGE")
    size = media.pop("size", None)
    return {
        "name": name,
        "path": f"root/{name}",
        "kind": "file",
        "mediaId": ident,
        "mediaType": kind,
        "sizeBytes": size,
        "_media": _media(mediaType=kind, **media),
    }


def _day(n):
    return datetime(2026, 1, n, tzinfo=UTC)


@pytest.mark.parametrize(
    ("raw", "expected"),
    [
        (None, sorting.TREE_DEFAULT),
        ("name:desc", sorting.Sort("name", "desc")),
        ("recorded", sorting.Sort("recorded", "desc")),
    ],
)
def test_parse_reads_key_and_direction(raw, expected):
    assert sorting.parse(raw, sorting.TREE_KEYS, sorting.TREE_DEFAULT) == expected


@pytest.mark.parametrize("raw", ["shoe:asc", "name:up", "name;drop table"])
def test_parse_refuses_anything_off_the_allow_list(raw):
    with pytest.raises(ValueError):
        sorting.parse(raw, sorting.TREE_KEYS, sorting.TREE_DEFAULT)


def test_paging_a_sorted_list_never_repeats_or_skips():
    entries = [_file(f"f{n:02d}", f"m{n:02d}", size=n % 4, recordedAt=_day(1 + n % 3)) for n in range(23)]
    for sort in (sorting.Sort("size", "desc"), sorting.Sort("recorded", "asc"), sorting.Sort("name", "desc")):
        whole = [e["mediaId"] for e in sorting.order(list(entries), sort)]
        paged: list[str] = []
        cursor = None
        for _ in range(10):
            page, total, cursor = asyncio.run(
                tree.shape([dict(e) for e in entries], lean=True, cursor=cursor, limit=5, sort=sort)
            )
            paged.extend(e["mediaId"] for e in page)
            assert total == 23
            if not cursor:
                break
        assert paged == whole


def test_browse_orders_in_the_database_with_a_stable_tail():
    assert browse.order_for("artisan", sorting.BROWSE_DEFAULT) == [{"createdAt": "desc"}, {"id": "desc"}]
    assert browse.order_for("artisan", sorting.Sort("name", "asc")) == [{"name": "asc"}, {"id": "asc"}]
    assert browse.order_for("workshop", sorting.Sort("recorded", "desc")) == [
        {"date": "desc"},
        {"title": "asc"},
        {"id": "asc"},
    ]
    assert browse.order_for("tool", sorting.Sort("modified", "asc"))[0] == {"updatedAt": "asc"}
    assert browse.media_order(sorting.Sort("size", "desc")) == [
        {"sizeBytes": "desc"},
        {"originalFilename": "asc"},
        {"id": "asc"},
    ]
