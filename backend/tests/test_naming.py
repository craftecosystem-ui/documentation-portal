from __future__ import annotations

import json
import os
import pathlib
import re

import pytest

from app.services import naming
from app.services.naming_portal import PORTAL
from app.services.s3 import make_object_key, safe_filename

ROOT = pathlib.Path(__file__).resolve().parents[2]
GOLDEN_FILE = ROOT / "shared" / "naming-golden.json"
CONTRACT = json.loads((ROOT / "shared" / "session-title.json").read_text(encoding="utf-8"))
ROWS = CONTRACT["golden"]
LEAF_KEY = KEY_RE = re.compile(r"^media/[^/]+/[0-9a-f]{32}/[A-Za-z0-9._-]{1,150}$")


def _here(name: str) -> str:
    return name.replace("FieldRepository_", f"{PORTAL}_", 1)


def _rows(kind: str) -> list[dict]:
    return [row for row in ROWS if row["kind"] == kind]


@pytest.mark.parametrize("row", _rows("title"), ids=lambda r: r["case"])
def test_titles_match_the_golden_table(row: dict) -> None:
    title = naming.session_title(row["input"])
    assert title == row["title"]
    assert len(title) <= naming.TITLE_MAX
    assert "·" not in title and " " not in title and "Unknown" not in title


@pytest.mark.parametrize("row", _rows("recording"), ids=lambda r: r["case"])
def test_recording_names_match_the_golden_table(row: dict) -> None:
    r = row["input"]
    name = naming.recording_filename(
        r["session"], captured_at=r["capturedAt"], captured_at_source=r["capturedAtSource"], targets=r["targets"],
        ext=r["ext"], what=r["what"], part=r["part"], position=r["position"], roster_count=r["rosterCount"],
    )
    assert name == _here(row["fileName"])
    assert name.isascii() and len(name) <= naming.FILE_MAX
    assert re.fullmatch(r"[A-Za-z0-9._-]+", name)


@pytest.mark.parametrize("row", _rows("export"), ids=lambda r: r["case"])
def test_export_names(row: dict) -> None:
    assert naming.export_filename(**row["input"]) == _here(row["fileName"])


def test_a_non_ascii_leaf_is_impossible() -> None:
    for raw in ("गिरिराज.jpg", "মীনা দাস.m4a", "a/b\\c:d*e?.wav", "\u202ereversed.exe", "x" * 400 + ".jpg"):
        leaf = safe_filename(raw)
        assert leaf.isascii() and re.fullmatch(r"[A-Za-z0-9._-]{1,150}", leaf), leaf
        assert KEY_RE.match(make_object_key("user1", raw))
    assert safe_filename("गिरिराज.jpg") == "giriraj.jpg"


def golden() -> dict:
    return json.loads(GOLDEN_FILE.read_text(encoding="utf-8"))


@pytest.mark.parametrize("row", golden()["fileNames"], ids=lambda r: r["name"][:60])
def test_file_names_match_the_golden_table(row):
    assert naming.file_name(**row["input"]) == row["name"]
    assert len(row["name"]) <= 150
    assert row["name"].isascii() and " " not in row["name"]


def test_a_new_s3_key_is_ascii_whatever_the_client_named_the_file():
    from app.services import s3

    for raw in ("गिरिराज प्रसाद.m4a", "a/b\\c.JPG", "  ", "NUL", "x" * 400, "IMG 0001 (1).jpg"):
        key = s3.make_object_key("cm1x2y3z", raw)
        assert LEAF_KEY.match(key), key


def test_content_disposition_carries_an_ascii_name_and_the_utf8_one():
    header = naming.content_disposition("गिरिराज.m4a")
    assert header.startswith('attachment; filename="giriraj.m4a"; ')
    assert "filename*=UTF-8''%E0%A4%97" in header
    assert naming.content_disposition("a.pdf", inline=True).startswith("inline; ")


SHARED_FILES = (
    "shared/naming-golden.json",
    "shared/session-title.json",
    "backend/app/services/naming.py",
    "backend/tests/test_naming.py",
    "frontend/lib/naming.ts",
    "frontend/e2e/naming-unit.spec.ts",
    ".claude/skills/naming/SKILL.md",
)


def _sibling() -> pathlib.Path | None:
    other = (
        "documentation-portal"
        if any(ROOT.glob("android/app/src/main/java/com/designprototype"))
        else "designer-portal"
    )
    candidates = [
        os.environ.get("SIBLING_REPO"),
        ROOT.parent / other,
        pathlib.Path("C:/dev/IIT") / other,
    ]
    for candidate in candidates:
        if candidate and (pathlib.Path(candidate) / GOLDEN_FILE.relative_to(ROOT)).is_file():
            return pathlib.Path(candidate)
    return None


def _text(path: pathlib.Path) -> str:
    return path.read_text(encoding="utf-8").replace("\r\n", "\n")


def test_the_sibling_portal_carries_the_same_table_and_implementation():
    sibling = _sibling()
    if sibling is None:
        pytest.skip("no sibling checkout carrying the naming table (CI has one repository)")
    for rel in SHARED_FILES:
        theirs = sibling / rel
        assert theirs.is_file(), f"{sibling} lacks {rel}"
        assert _text(ROOT / rel) == _text(theirs), f"{rel} differs from {theirs}"
    for pattern in (
        "android/app/src/main/java/com/*/*/data/Naming.kt",
        "android/app/src/test/java/com/*/*/data/NamingTest.kt",
    ):
        mine, theirs = sorted(ROOT.glob(pattern)), sorted(sibling.glob(pattern))
        assert len(mine) == 1 and len(theirs) == 1, f"{pattern}: {mine} / {theirs}"
        assert _text(mine[0]).split("\n", 1)[1] == _text(theirs[0]).split("\n", 1)[1], (
            f"{pattern} differs beyond its package line"
        )
