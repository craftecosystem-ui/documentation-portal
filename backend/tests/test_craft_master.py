from __future__ import annotations

import hashlib
import os
import pathlib
from collections import Counter

import pytest

from app.services import craft_master as cm

BACKEND = pathlib.Path(__file__).resolve().parents[1]
ROOT = BACKEND.parent
IS_DESIGNER_PORTAL = (BACKEND / "app" / "services" / "stage_schema.py").is_file()

SHARED_FILES = (
    "backend/app/data/craft_master_list.json",
    "backend/app/data/craft_master_aliases.json",
    "backend/app/services/craft_master.py",
    "backend/app/services/linked_names.py",
    "backend/app/api/routes/craft_categories.py",
    "backend/app/scripts/map_crafts.py",
    "backend/app/scripts/sync_craft_master.py",
    "backend/scripts/gen_craft_master_sql.py",
    "backend/prisma/migrations/20261104090000_craft_master_list/migration.sql",
    "backend/tests/test_craft_master.py",
    "backend/tests/test_craft_master_migration.py",
    "backend/tests/test_map_crafts.py",
    "backend/tests/test_craft_catalogue_api.py",
    "docs/CRAFTS.md",
)

SHARED_DIGESTS: dict[str, str] = {
    "backend/app/data/craft_master_list.json": "3ab7073e644bfcd96e580dc53e4ad00633ef70a81de3475a0fd552c7a80019a2",
    "backend/app/data/craft_master_aliases.json": "dc0c3ed2132ebd67d70fa688fd6152895585ae3d907ee51e2b88221adc630ba1",
    "backend/app/services/craft_master.py": "9deebcb2e6032d38422d828f6e239e35c292262c937d14a0ef41ce656de03f2b",
    "backend/app/services/linked_names.py": "8437734448c5f9033e8bb97c797ba92f7e8901b4ef1f31fb68156568450871aa",
    "backend/app/api/routes/craft_categories.py": "be86cc49f9fe66da52dff3f9b0c1c61cade2f6f2e6a9bf892ca330200eaaf9ce",
    "backend/app/scripts/map_crafts.py": "dac419d400c2d4671855f940283972ffed7647c158c84c19772eb29dbb6a0353",
    "backend/app/scripts/sync_craft_master.py": "99ba9966aac3a4379c7040478714943660e0d8e07cab809e160d151fd1b20f0f",
    "backend/scripts/gen_craft_master_sql.py": "1150ec3efb56ad745047fa8e047a83c99099b72f52ec952fc04ace9593245acb",
    "backend/prisma/migrations/20261104090000_craft_master_list/migration.sql": "940f7b5190d0cb669748e4f80c09001034f01c05d52901c5f248007da37158a4",
    "backend/tests/test_craft_master_migration.py": "629224229f77e5db6ea1cb86033e0091eb39598acb719ea5fba305add4f90808",
    "backend/tests/test_map_crafts.py": "21c64991c71a098a31c1a0d95016f0115e35fee644809222087e19546f0472dc",
    "backend/tests/test_craft_catalogue_api.py": "6fba31d7536ccc85951fe7687f74770a019f6cb00a2e9b011be3340ee52e00dd",
    "docs/CRAFTS.md": "4bf42f4e7d72082e040d2bd29aee5671ef02f78e186643190845be27ae56d98d",
}


def test_the_list_holds_455_crafts_in_9_categories_and_36_sub_categories():
    crafts = cm.load_master()
    assert len(crafts) == cm.MASTER_COUNT == 455
    assert [c.source_serial for c in crafts] == list(range(1, 456))
    categories = cm.master_categories()
    assert len(categories) == 9
    assert sum(len(c.sub_categories) for c in categories) == 36
    assert Counter(c.gi_status for c in crafts) == {"GI": 209, "NON_GI": 246}
    assert sum(1 for c in crafts if c.is_catch_all) == 35


def test_a_state_off_the_list_is_refused():
    from fastapi import HTTPException

    assert cm.clean_states([" Gujarat", "Gujarat", "All India"]) == ["Gujarat", "All India"]
    with pytest.raises(HTTPException) as refused:
        cm.clean_states(["Atlantis"])
    assert refused.value.status_code == 422
    assert refused.value.detail["code"] == "UNKNOWN_STATE"


def test_error_bodies_carry_a_code_and_the_agreed_sentence():
    error = cm.craft_error("CRAFT_IN_USE", 409, referenceCount=3)
    assert error.status_code == 409
    assert error.detail == {
        "code": "CRAFT_IN_USE",
        "message": "Used by 3 records. Merge it into another craft instead.",
        "referenceCount": 3,
    }
    assert cm.MESSAGES["CRAFT_NOT_IN_LIST"] == "Pick a craft from the list."


def test_every_curated_decision_names_something_on_the_list():
    aliases = cm.load_aliases()
    serials = {c.source_serial for c in cm.load_master()}
    subs = {s.slug for c in cm.master_categories() for s in c.sub_categories}
    old_names = set()
    for entry in aliases["crafts"]:
        old_names.add(cm.normalise(entry["oldName"]))
        assert ("sourceSerial" in entry) + ("adopt" in entry) + bool(entry.get("legacy")) == 1, entry
        if "sourceSerial" in entry:
            assert entry["sourceSerial"] in serials, entry
        if "adopt" in entry:
            assert entry["adopt"] in subs, entry
    assert len(old_names) == len(aliases["crafts"]) == 15
    for entry in aliases["freeText"]:
        if "sameAs" in entry:
            assert cm.normalise(entry["sameAs"]) in old_names, entry


def _sibling() -> pathlib.Path | None:
    other = "documentation-portal" if IS_DESIGNER_PORTAL else "designer-portal"
    twin = ROOT.name.replace("-dp", "-doc", 1) if IS_DESIGNER_PORTAL else ROOT.name.replace("-doc", "-dp", 1)
    for candidate in (os.environ.get("SIBLING_REPO"), ROOT.parent / twin, ROOT.parent / other, pathlib.Path("C:/dev/IIT") / other):
        if candidate and (pathlib.Path(candidate) / SHARED_FILES[0]).is_file():
            return pathlib.Path(candidate)
    return None


def _normalised(path: pathlib.Path) -> bytes:
    return path.read_bytes().replace(b"\r\n", b"\n")


@pytest.mark.parametrize("rel", sorted(SHARED_DIGESTS))
def test_the_shared_file_is_the_pinned_one(rel):
    digest = hashlib.sha256(_normalised(ROOT / rel)).hexdigest()
    assert digest == SHARED_DIGESTS[rel], (
        f"{rel} changed. It is shared with the sibling portal: make the same change there, then "
        f"update its digest here in both repositories to {digest}."
    )


@pytest.mark.parametrize("rel", SHARED_FILES)
def test_the_sibling_portal_carries_the_same_file(rel):
    sibling = _sibling()
    if sibling is None:
        pytest.skip("no sibling checkout (CI has one repository)")
    theirs = sibling / rel
    if not theirs.is_file():
        pytest.skip(f"the sibling checkout has no {rel} yet (it is on another branch)")
    assert hashlib.sha256(_normalised(ROOT / rel)).hexdigest() == hashlib.sha256(_normalised(theirs)).hexdigest(), rel
