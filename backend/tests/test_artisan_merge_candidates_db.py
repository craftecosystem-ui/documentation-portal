from __future__ import annotations

import secrets
from typing import Any

from qv2_fixtures import connect, needs_db, patch_db, run

pytestmark = needs_db


def _phone() -> str:
    return "9" + "".join(secrets.choice("0123456789") for _ in range(9))


async def _check(monkeypatch: Any) -> None:
    from app.services import artisan_merge

    client = await connect()
    patch_db(monkeypatch, client)
    try:
        tag = secrets.token_hex(4)
        user = await client.user.create(data={"email": f"merge-{tag}@example.invalid", "name": "Merge test"})
        shared, wide_shared, lone = _phone(), _phone(), _phone()
        rows = {
            "kamla": (f"Kamla {tag}", "Bagru", f"+91 {shared[:5]}-{shared[5:]}"),
            "kamla_spaced": (f"kamla  {tag}", "BAGRU", None),
            "kamla_kelvin": (f"\u212aamla {tag}", "Bagru", None),
            "phone_twin": (f"Mohan {tag}", "Kutch", shared),
            "strauss": (f"Strau\u00df {tag}", "Bhuj", None),
            "strauss_upper": (f"STRAUSS {tag}", "bhuj", None),
            "devanagari": (f"\u0930\u093e\u092e {tag}", "\u092d\u0941\u091c", None),
            "devanagari_twin": (f"\u0930\u093e\u092e {tag}", "\u092d\u0941\u091c", None),
            "wide_phone": (f"Sita {tag}", "Pune", f"\u0967{wide_shared}"),
            "ascii_phone": (f"Gita {tag}", "Nasik", wide_shared),
            "lone": (f"Lone {tag}", "Nowhere", lone),
        }
        ids = {}
        for key, (name, place, phone) in rows.items():
            created = await client.artisan.create(
                data={"name": name, "place": place, "phone": phone, "createdById": user.id}
            )
            ids[key] = created.id

        everyone = await client.artisan.find_many(order=[{"createdAt": "asc"}, {"id": "asc"}])
        full, _ = artisan_merge.find_candidates(list(everyone), 10**9)
        expected = {(pair["keepId"], pair["mergeId"]) for pair in full}

        paged: set[tuple[str, str]] = set()
        offset: int | None = 0
        while offset is not None:
            page = await artisan_merge.merge_candidates(offset=offset)
            paged |= {(pair["keepId"], pair["mergeId"]) for pair in page["items"]}
            offset = page["nextOffset"]
        assert paged == expected

        mine = {frozenset(pair) for pair in paged if set(pair) <= set(ids.values())}
        for first, second in (
            ("kamla", "kamla_spaced"),
            ("kamla", "kamla_kelvin"),
            ("kamla", "phone_twin"),
            ("strauss", "strauss_upper"),
            ("devanagari", "devanagari_twin"),
            ("wide_phone", "ascii_phone"),
        ):
            assert frozenset((ids[first], ids[second])) in mine, (first, second)

        prefiltered = {str(row["id"]) for row in await client.query_raw(artisan_merge.CANDIDATE_IDS_SQL)}
        assert ids["lone"] not in prefiltered
        assert {ids[key] for key in rows if key != "lone"} <= prefiltered
    finally:
        await client.disconnect()


def test_the_set_based_prefilter_finds_every_pair_the_full_scan_finds(monkeypatch) -> None:
    run(_check(monkeypatch))
