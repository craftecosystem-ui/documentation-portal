from __future__ import annotations

import json
import os
import pathlib
from typing import Any

import pytest

from app.services import signin_role

ROOT = pathlib.Path(__file__).resolve().parents[2]
CONTRACT_FILE = ROOT / "shared" / "signin-role-contract.json"
PORTAL = (
    "designer-portal"
    if any(ROOT.glob("android/app/src/main/java/com/designprototype"))
    else "documentation-portal"
)

SHARED_FILES = (
    "shared/signin-role-contract.json",
    "backend/app/services/signin_role.py",
    "backend/tests/test_signin_role_contract.py",
)

def contract() -> dict[str, Any]:
    return json.loads(CONTRACT_FILE.read_text(encoding="utf-8"))


def _text(path: pathlib.Path) -> str:
    return path.read_text(encoding="utf-8").replace("\r\n", "\n")


@pytest.mark.parametrize("vector", contract()["newAccountRole"], ids=lambda v: f"{v['floor']}+{v['listed']}")
def test_a_new_account_takes_the_lists_role_never_below_the_floor(vector):
    assert signin_role.role_for_new_account(vector["floor"], vector["listed"]) == vector["expect"]


@pytest.mark.parametrize("vector", contract()["roleKeptSentence"], ids=lambda v: f"{v['current']}+{v['listed']}")
def test_an_approval_says_when_an_existing_account_keeps_its_role(vector):
    assert signin_role.role_kept_sentence(vector["email"], vector["current"], vector["listed"]) == vector["expect"]


def test_the_vectors_at_sign_in_never_move_an_existing_account():
    for vector in contract()["existingAccountAtSignIn"]:
        assert vector["expect"] == vector["current"], vector


def _sibling() -> pathlib.Path | None:
    other = "documentation-portal" if PORTAL == "designer-portal" else "designer-portal"
    candidates = [
        os.environ.get("SIBLING_REPO"),
        ROOT.parent / other,
        pathlib.Path("C:/dev/IIT") / other,
    ]
    for candidate in candidates:
        if candidate and (pathlib.Path(candidate) / CONTRACT_FILE.relative_to(ROOT)).is_file():
            return pathlib.Path(candidate)
    return None


def test_the_sibling_portal_carries_the_same_rule():
    sibling = _sibling()
    if sibling is None:
        pytest.skip("no sibling checkout carrying the contract (CI has one repository)")
    for rel in SHARED_FILES:
        theirs = sibling / rel
        assert theirs.is_file(), f"{sibling} lacks {rel}"
        assert _text(ROOT / rel) == _text(theirs), f"{rel} differs from {theirs}"
