from __future__ import annotations

import hashlib
import os
import pathlib

import pytest

from app.services import craft_master as cm

BACKEND = pathlib.Path(__file__).resolve().parents[1]
ROOT = BACKEND.parent
IS_DESIGNER_PORTAL = (BACKEND / "app" / "services" / "stage_schema.py").is_file()

SHARED_FILES = (
    "backend/app/services/craft_master.py",
    "backend/app/services/linked_names.py",
    "backend/app/api/routes/craft_categories.py",
    "backend/prisma/migrations/20261104090000_craft_master_list/migration.sql",
    "backend/tests/test_craft_master.py",
    "backend/tests/test_craft_master_migration.py",
    "backend/tests/test_map_crafts.py",
    "backend/tests/test_craft_catalogue_api.py",
    "docs/CRAFTS.md",
)

def test_a_state_off_the_list_is_refused():
    from fastapi import HTTPException

    assert cm.clean_states([" Gujarat", "Gujarat", "All India"]) == ["Gujarat", "All India"]
    with pytest.raises(HTTPException) as refused:
        cm.clean_states(["Atlantis"])
    assert refused.value.status_code == 422
    assert refused.value.detail["code"] == "UNKNOWN_STATE"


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


@pytest.mark.parametrize("rel", SHARED_FILES)
def test_the_sibling_portal_carries_the_same_file(rel):
    sibling = _sibling()
    if sibling is None:
        pytest.skip("no sibling checkout (CI has one repository)")
    theirs = sibling / rel
    if not theirs.is_file():
        pytest.skip(f"the sibling checkout has no {rel} yet (it is on another branch)")
    assert hashlib.sha256(_normalised(ROOT / rel)).hexdigest() == hashlib.sha256(_normalised(theirs)).hexdigest(), rel
