from __future__ import annotations

import json
import pathlib
from typing import Any

import pytest

from app.services.record_filters import (
    tool_workshop_clause,
)
from app.services.tool_scope import (
    tool_artisan_names,
    tool_fits,
    tool_workshop_titles,
)

ROOT = pathlib.Path(__file__).resolve().parents[2]
VECTORS = json.loads((ROOT / "shared" / "tool-scope-vectors.json").read_text(encoding="utf-8"))


class _Row:
    def __init__(self, **columns: Any) -> None:
        self.__dict__.update(columns)

    def __getattr__(self, name: str) -> Any:
        return None


def _ns(value: Any) -> Any:
    if isinstance(value, dict):
        return _Row(**{key: _ns(item) for key, item in value.items()})
    if isinstance(value, list):
        return [_ns(item) for item in value]
    return value


@pytest.mark.parametrize("row", VECTORS["artisanNames"], ids=lambda r: r["case"])
def test_artisan_names_match_the_shared_vectors(row):
    assert tool_artisan_names(_ns(row["tool"])) == row["expected"]


@pytest.mark.parametrize("row", VECTORS["linkedWorkshops"], ids=lambda r: r["case"])
def test_linked_workshops_match_the_shared_vectors(row):
    assert tool_workshop_titles(_ns(row["tool"])) == row["expected"]


@pytest.mark.parametrize("row", VECTORS["fits"], ids=lambda r: r["case"])
def test_placement_matches_the_shared_vectors(row):
    fits = tool_fits(_ns(row["tool"]), row["workshopId"], row["artisanId"], set(row["members"]))
    assert fits is row["expected"]


def test_a_visibility_rule_is_carried_into_both_artisan_paths():
    seen = {"createdById": "u1"}
    text = json.dumps(tool_workshop_clause(["w1"], False, seen))
    assert text.count('"createdById": "u1"') == 6
