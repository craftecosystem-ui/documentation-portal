from __future__ import annotations

from datetime import UTC, datetime
from types import SimpleNamespace
from typing import Any

import pytest

from app.services import artisan_merge


class _Artisans:
    def __init__(self, pairs: int) -> None:
        self.rows = []
        for index in range(pairs):
            for day in (1, 2):
                self.rows.append(
                    SimpleNamespace(id=f"p{index:03d}-{day}", name=f"Artisan {index:03d}", place="Bagru", phone=None, createdAt=datetime(2026, 6, day, tzinfo=UTC))
                )

    async def find_many(self, where: dict[str, Any] | None = None, **_: Any) -> list[Any]:
        wanted = set(((where or {}).get("id") or {}).get("in") or [row.id for row in self.rows])
        return sorted((row for row in self.rows if row.id in wanted), key=lambda row: (row.createdAt, row.id))

    async def query_raw(self, query: str, *_: Any) -> list[dict[str, Any]]:
        assert query == artisan_merge.CANDIDATE_IDS_SQL
        keys: dict[tuple[str, str], int] = {}
        for row in self.rows:
            for key in self._keys(row):
                keys[key] = keys.get(key, 0) + 1
        return [
            {"id": row.id}
            for row in self.rows
            if self._wide(row) or any(keys[key] > 1 for key in self._keys(row))
        ]

    @staticmethod
    def _keys(row: Any) -> list[tuple[str, str]]:
        found = []
        phone = artisan_merge.phone_key(row.phone)
        if phone:
            found.append(("phone", phone))
        name = artisan_merge.fold_name(row.name)
        if name:
            found.append(("name", f"{name}|{artisan_merge.fold_name(row.place)}"))
        return found

    @staticmethod
    def _wide(row: Any) -> bool:
        return any(ord(ch) > 127 for ch in f"{row.phone or ''}{row.name or ''}{row.place or ''}")


def _db(artisans: _Artisans) -> SimpleNamespace:
    return SimpleNamespace(artisan=artisans, query_raw=artisans.query_raw)


@pytest.mark.anyio
async def test_every_candidate_pair_is_reachable(monkeypatch):
    monkeypatch.setattr(artisan_merge, "db", _db(_Artisans(81)))
    seen: list[tuple[str, str]] = []
    offset: int | None = 0
    while offset is not None:
        page = await artisan_merge.merge_candidates(offset=offset)
        seen.extend((pair["keepId"], pair["mergeId"]) for pair in page["items"])
        offset = page["nextOffset"]
    assert len(seen) == len(set(seen)) == 81
    assert {"p080-1", "p080-2"} in [set(pair) for pair in seen]


@pytest.mark.anyio
async def test_the_first_page_keeps_its_old_keys(monkeypatch):
    monkeypatch.setattr(artisan_merge, "db", _db(_Artisans(2)))
    page = await artisan_merge.merge_candidates()
    assert page["truncated"] is False and page["nextOffset"] is None and len(page["items"]) == 2
