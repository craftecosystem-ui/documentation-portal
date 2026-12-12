from __future__ import annotations

import hashlib
import json
import os
import pathlib
import sys
from types import SimpleNamespace
from typing import Any, Self

import pytest

from app.services import standard_values as sv

BACKEND = pathlib.Path(__file__).resolve().parents[1]
ROOT = BACKEND.parent
VECTORS = ROOT / "shared" / "standard-values-vectors.json"
IS_DESIGNER_PORTAL = any(ROOT.glob("android/app/src/main/java/com/designprototype"))

PINNED = {
    "backend/app/data/standard_values.json": "b4cfcda12f4b0b0e981efcc6c11746defce5be7e95f3db6f40f953370398e308",
    "shared/standard-values-vectors.json": "cede780e95b31ad1e357866281d7db1e716c6c507f516a02751686b1590cd74a",
}

SHARED_FILES = (
    "backend/app/data/standard_values.json",
    "backend/app/services/standard_values.py",
    "backend/tests/test_standard_values.py",
    "backend/scripts/standardise_values.py",
    "shared/standard-values-vectors.json",
    "frontend/lib/standard-values.json",
    "frontend/lib/standardValues.ts",
    "frontend/e2e/standard-values-parity-unit.spec.ts",
)


def _lf(path: pathlib.Path) -> str:
    return path.read_text(encoding="utf-8").replace("\r\n", "\n")


def vectors() -> dict[str, Any]:
    return json.loads(VECTORS.read_text(encoding="utf-8"))


def test_phone_vectors() -> None:
    rows = vectors()["phone"]
    assert len(rows) >= 25
    for row in rows:
        if "error" in row:
            with pytest.raises(sv.StandardValueError) as caught:
                sv.normalize_phone(row["countryCode"], row["number"])
            assert caught.value.message == row["error"], row
            continue
        assert sv.normalize_phone(row["countryCode"], row["number"]) == (
            row["code"],
            row["digits"],
        ), row
        assert sv.format_phone(row["code"], row["digits"]) == row["display"], row


@pytest.mark.parametrize(
    "section, fn",
    [
        ("language", sv.normalize_language),
        ("gender", sv.normalize_gender),
        ("traditionType", sv.normalize_tradition),
        ("materialFamily", sv.normalize_material_family),
    ],
)
def test_list_vectors(section: str, fn: Any) -> None:
    rows = vectors()[section]
    assert rows
    for row in rows:
        if "error" in row:
            with pytest.raises(sv.StandardValueError) as caught:
                fn(row["input"])
            assert caught.value.message == row["error"], row
        else:
            assert fn(row["input"]) == row["value"], row


def test_text_and_name_vectors() -> None:
    for row in vectors()["materialFamilyFromText"]:
        assert sv.material_family_from_text(row["input"]) == row["value"], row
    for row in vectors()["languageName"]:
        assert sv.language_name(row["input"]) == row["value"], row


def test_apply_phone_refuses_a_new_bad_number() -> None:
    with pytest.raises(sv.StandardValueError) as caught:
        sv.apply_phone(
            {"phone": "12345"}, stored=SimpleNamespace(phone=None, phoneCountryCode=None)
        )
    assert caught.value.field == "phone"
    assert caught.value.message == sv.PHONE_MESSAGE_INDIA


def test_apply_phone_leaves_a_stored_legacy_value_alone() -> None:
    stored = SimpleNamespace(phone="ask the sarpanch", phoneCountryCode=None)
    assert sv.apply_phone({"phone": "ask the sarpanch", "name": "x"}, stored=stored) == {
        "name": "x"
    }
    legacy = SimpleNamespace(phone="+91 98765", phoneCountryCode=None)
    assert sv.apply_phone({"phone": "98765", "phoneCountryCode": "+91"}, stored=legacy) == {}


def test_apply_phone_clears_both_columns_together() -> None:
    stored = SimpleNamespace(phone="9876543210", phoneCountryCode="+91")
    assert sv.apply_phone({"phone": None}, stored=stored) == {
        "phone": None,
        "phoneCountryCode": None,
    }
    assert sv.apply_phone({"phone": ""}, stored=stored) == {"phone": None, "phoneCountryCode": None}
    assert sv.apply_phone({"phoneCountryCode": None}, stored=stored) == {"phoneCountryCode": None}


@pytest.mark.parametrize(
    "rel, helper",
    [
        ("app/api/routes/artisans.py", "apply_artisan_values"),
        ("app/api/routes/tools.py", "apply_tool_values"),
        ("app/api/routes/questionnaire.py", "apply_interview_values"),
    ],
)
def test_every_write_route_applies_the_standard_values(rel: str, helper: str) -> None:
    source = (BACKEND / rel).read_text(encoding="utf-8")
    assert source.count(f"_standardise({helper}, data") >= 2, rel


def test_the_shared_files_match_their_pinned_digest() -> None:
    for rel, digest in PINNED.items():
        actual = hashlib.sha256(_lf(ROOT / rel).encode("utf-8")).hexdigest()
        assert actual == digest, f"{rel} changed: update it in BOTH portals, then this pin"


def _sibling() -> pathlib.Path | None:
    other = "documentation-portal" if IS_DESIGNER_PORTAL else "designer-portal"
    worktree_twin = (
        ROOT.name.replace("dp-", "doc-", 1)
        if IS_DESIGNER_PORTAL
        else ROOT.name.replace("doc-", "dp-", 1)
    )
    candidates = [
        os.environ.get("SIBLING_REPO"),
        ROOT.parent / worktree_twin,
        ROOT.parent / other,
        pathlib.Path("C:/dev/IIT") / other,
    ]
    for candidate in candidates:
        if candidate and (pathlib.Path(candidate) / SHARED_FILES[0]).is_file():
            return pathlib.Path(candidate)
    return None


def test_the_sibling_portal_carries_the_same_files() -> None:
    sibling = _sibling()
    if sibling is None:
        pytest.skip("no sibling checkout carrying the standard values (CI has one repository)")
    for rel in SHARED_FILES:
        assert _lf(ROOT / rel) == _lf(sibling / rel), f"{rel} differs from {sibling / rel}"


def _script() -> Any:
    import importlib.util

    spec = importlib.util.spec_from_file_location(
        "standardise_values", BACKEND / "scripts" / "standardise_values.py"
    )
    assert spec and spec.loader
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


class _Delegate:
    def __init__(self, rows: list[dict[str, Any]]) -> None:
        self.rows = rows

    async def find_many(
        self, where: dict[str, Any], order: Any = None, take: int = 500
    ) -> list[Any]:
        rows = [r for r in self.rows if all(r.get(k) == v for k, v in where.items() if k != "id")]
        after = (where.get("id") or {}).get("gt")
        rows = sorted((r for r in rows if after is None or r["id"] > after), key=lambda r: r["id"])
        return [SimpleNamespace(**r) for r in rows[:take]]


class _Tx:
    def __init__(self, log: list[tuple[Any, ...]]) -> None:
        self.log = log

    async def __aenter__(self) -> Self:
        return self

    async def __aexit__(self, *_: object) -> None:
        return None

    async def execute_raw(self, query: str, *args: Any) -> int:
        self.log.append((query, *args))
        return 1


class _Client:
    def __init__(self, designer: bool) -> None:
        self.writes: list[tuple[Any, ...]] = []
        self.artisan = _Delegate(
            [
                {
                    "id": "a1",
                    "phone": "+91 98765 43210",
                    "phoneCountryCode": None,
                    "gender": "female",
                },
                {"id": "a2", "phone": "9876543210", "phoneCountryCode": "+91", "gender": "Male"},
                {
                    "id": "a3",
                    "phone": "ask the sarpanch",
                    "phoneCountryCode": None,
                    "gender": "Unknown",
                },
                {"id": "a4", "phone": None, "phoneCountryCode": None, "gender": None},
            ]
        )
        self.questionnaireinterview = _Delegate(
            [
                {"id": "i1", "language": "Bangla"},
                {"id": "i2", "language": "bn"},
                {"id": "i3", "language": "Kutchi"},
            ]
        )
        self.tooldocumentation = _Delegate(
            [
                {
                    "id": "t1",
                    "material": "Iron",
                    "materialFamily": None,
                    "traditionType": "UNKNOWN",
                },
                {
                    "id": "t2",
                    "material": "mango wood with an iron collar",
                    "materialFamily": None,
                    "traditionType": "MODERN",
                },
            ]
        )
        self.craft = _Delegate(
            [
                {"id": "c1", "name": "Bandhej work", "craftCode": None},
                {"id": "c2", "name": "Zzzq", "craftCode": None},
            ]
        )
        if designer:
            self.designerprofile = _Delegate(
                [{"id": "d1", "phone": "09876543210", "phoneCountryCode": None}]
            )

    def tx(self, **_: Any) -> _Tx:
        return _Tx(self.writes)


def test_the_script_applies_without_touching_updated_at() -> None:
    import asyncio

    script = _script()
    client = _Client(designer=IS_DESIGNER_PORTAL)
    asyncio.run(script.run(client, apply=True))
    assert client.writes
    assert all("updatedAt" not in write[0] for write in client.writes)
    assert (
        'UPDATE "Artisan" SET "phone" = $1, "phoneCountryCode" = $2 WHERE "id" = $3',
        "9876543210",
        "+91",
        "a1",
    ) in client.writes
    assert not any("craftCode" in write[0] for write in client.writes)
    assert (
        'UPDATE "ToolDocumentation" SET "traditionType" = $1::"TraditionType" WHERE "id" = $2',
        "CONTEMPORARY",
        "t2",
    ) in client.writes
