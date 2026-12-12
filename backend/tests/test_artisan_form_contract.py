from __future__ import annotations

import json
import os
import pathlib
from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import HTTPException
from pydantic import ValidationError

from app.api.routes import artisans as artisan_routes
from app.api.routes.review import _NOT_REVIEW_EDITABLE
from app.schemas.records import ArtisanCreate, ArtisanUpdate
from app.services import artisan_form_contract as afc

pytestmark = pytest.mark.anyio

ROOT = pathlib.Path(__file__).resolve().parents[2]
CONTRACT_FILE = ROOT / "shared" / "artisan-form-contract.json"


@pytest.fixture(scope="module")
def anyio_backend():
    return "asyncio"


def contract() -> dict[str, Any]:
    return json.loads(CONTRACT_FILE.read_text(encoding="utf-8"))


def test_the_refusal_sentence_matches_every_shared_vector():
    vectors = contract()["refusalVectors"]
    assert len(vectors) >= 4, "a vector table that failed to load would pass vacuously"
    for row in vectors:
        data = {"dateOfBirth": row["dateOfBirth"], "craftStartDate": row["craftStartDate"]}
        missing = afc.missing_required_dates(data)
        got = afc.refusal_sentence(missing) if missing else None
        assert got == row["sentence"], row


def test_the_old_shape_is_never_refused():
    afc.assert_required_dates(None, {})
    afc.assert_required_dates(1, {})


def test_both_schemas_take_the_key_bounded_and_optional():
    assert _create_body().formContract is None
    assert _create_body(formContract=2).formContract == 2
    assert ArtisanUpdate(formContract=2).formContract == 2
    for bad in (0, 3):
        with pytest.raises(ValidationError):
            _create_body(formContract=bad)


def test_a_review_edit_cannot_carry_the_key():
    assert "formContract" in _NOT_REVIEW_EDITABLE


class _Reached(Exception):
    pass


CALLER = SimpleNamespace(id="u-1", name="R. Menon", email="r@example.org", role="DESIGNER")


def _create_body(**extra: Any) -> ArtisanCreate:
    return ArtisanCreate(
        name="Asha",
        place="Bagru",
        craftId="craft-1",
        aadhaarNumber="234567890124",
        dos="Dry the blocks.",
        donts="Do not soak them.",
        location={
            "latitude": 26.81,
            "longitude": 75.54,
            "state": "Rajasthan",
            "district": "Jaipur",
            "village": "Bagru",
        },
        **extra,
    )


@pytest.fixture
def create_gate(monkeypatch):
    seen: list[dict[str, Any]] = []

    async def _pass(*args: Any, **kwargs: Any) -> Any:
        return None

    async def _gate(data: dict[str, Any], *args: Any, **kwargs: Any) -> Any:
        seen.append(dict(data))
        raise _Reached

    async def _none(*args: Any, **kwargs: Any) -> list[Any]:
        return []

    monkeypatch.setattr(artisan_routes, "enforce_workshop_submission", _pass)
    monkeypatch.setattr(artisan_routes, "assert_payload_workshop", _pass, raising=False)
    monkeypatch.setattr(artisan_routes, "_guard_identity_conflicts", _pass, raising=False)
    monkeypatch.setattr(artisan_routes, "_likely_duplicates", _none, raising=False)
    monkeypatch.setattr(artisan_routes, "resolve_craft_id", _gate)
    return seen


async def test_a_create_under_the_contract_without_the_dates_is_refused(create_gate):
    with pytest.raises(HTTPException) as refused:
        await artisan_routes.create_artisan(_create_body(formContract=2), current_user=CALLER)
    assert refused.value.status_code == 422
    assert refused.value.detail == "Enter the date of birth and the craft start date."
    assert create_gate == [], "refused before any helper is handed the body"


async def test_a_create_under_the_contract_without_the_pehchan_answer_is_refused(create_gate):
    body = _create_body(formContract=2, dateOfBirth="1971-03-04", craftStartDate="1994-06-01")
    with pytest.raises(HTTPException) as refused:
        await artisan_routes.create_artisan(body, current_user=CALLER)
    assert refused.value.status_code == 422
    assert refused.value.detail == "Answer whether the artisan has a Pehchan card."
    assert create_gate == [], "refused before any helper is handed the body"


async def test_a_create_under_the_contract_with_both_dates_goes_on_and_the_key_is_gone(create_gate):
    body = _create_body(
        formContract=2,
        dateOfBirth="1971-03-04",
        craftStartDate="1994-06-01",
        pehchanCardAvailable=False,
    )
    with pytest.raises(_Reached):
        await artisan_routes.create_artisan(body, current_user=CALLER)
    assert create_gate and "formContract" not in create_gate[0], "the key is not a column"


def _stored(**columns: Any) -> Any:
    base = {
        "id": "a-1",
        "workshopId": None,
        "designWorkshopId": None,
        "dateOfBirth": None,
        "craftStartDate": None,
        "pehchanCardAvailable": False,
        "pehchanCardNumber": None,
    }
    base.update(columns)
    return SimpleNamespace(**base)


@pytest.fixture
def stored_row(monkeypatch):
    holder: dict[str, Any] = {"row": _stored()}

    async def _require_record(delegate: Any, record_id: str) -> Any:
        return holder["row"]

    def _gate(data: dict[str, Any], *args: Any, **kwargs: Any) -> Any:
        assert "formContract" not in data, "the key is not a column"
        raise _Reached

    monkeypatch.setattr(artisan_routes, "require_record", _require_record)
    monkeypatch.setattr(artisan_routes, "drop_masked_identity_numbers", _gate)
    return holder


async def test_an_edit_keeps_a_stored_date_and_refuses_clearing_one(stored_row):
    stored_row["row"] = _stored(dateOfBirth="1971-03-04", craftStartDate="1994-06-01")
    with pytest.raises(_Reached):
        await artisan_routes.update_artisan(
            "a-1", ArtisanUpdate(phone="x", formContract=2), current_user=CALLER
        )
    with pytest.raises(HTTPException) as refused:
        await artisan_routes.update_artisan(
            "a-1", ArtisanUpdate(dateOfBirth=None, formContract=2), current_user=CALLER
        )
    assert refused.value.detail == "Enter the date of birth."


SHARED_FILES = (
    "shared/artisan-form-contract.json",
    "frontend/lib/artisanFormContract.ts",
    "frontend/e2e/artisan-form-contract-unit.spec.ts",
    "backend/app/services/artisan_form_contract.py",
    "backend/tests/test_artisan_form_contract.py",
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
        if candidate and (pathlib.Path(candidate) / CONTRACT_FILE.relative_to(ROOT)).is_file():
            return pathlib.Path(candidate)
    return None


def _text(path: pathlib.Path) -> str:
    return path.read_text(encoding="utf-8").replace("\r\n", "\n")


def test_the_sibling_portal_carries_the_same_contract_and_implementation():
    sibling = _sibling()
    if sibling is None:
        pytest.skip("no sibling checkout carrying the contract (CI has one repository)")
    for rel in SHARED_FILES:
        theirs = sibling / rel
        assert theirs.is_file(), f"{sibling} lacks {rel}"
        assert _text(ROOT / rel) == _text(theirs), f"{rel} differs from {theirs}"
    for pattern in (
        "android/app/src/main/java/com/*/*/data/ArtisanFormContract.kt",
        "android/app/src/test/java/com/*/*/data/ArtisanFormContractTest.kt",
    ):
        mine, theirs = sorted(ROOT.glob(pattern)), sorted(sibling.glob(pattern))
        assert len(mine) == 1 and len(theirs) == 1, f"{pattern}: {mine} / {theirs}"
        assert _text(mine[0]).split("\n", 1)[1] == _text(theirs[0]).split("\n", 1)[1], (
            f"{pattern} differs beyond its package line"
        )
