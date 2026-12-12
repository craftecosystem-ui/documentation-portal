from __future__ import annotations

import json
from datetime import UTC, date, datetime
from pathlib import Path

import pytest

from app.questionnaire import chips, filters

SHARED = Path(__file__).resolve().parents[2] / "shared"
VECTORS = json.loads((SHARED / "questionnaire-chips.json").read_text(encoding="utf-8"))
META = {
    "session": {"id": "s1", "title": "Interview_2026-10-22_Bagru"},
    "questionnaire": {"id": "f1", "title": "2nd Craft Toolkit", "kind": "WORKSHOP_INTERVIEW"},
    "sessionDate": "2026-10-22", "sessionDateEstimated": False,
    "workshop": {"id": "dw1", "name": "Bagru Design Workshop", "type": "DESIGN"},
    "source": "APP", "languageCode": "hi",
}


def _build(**over):
    args = {
        "meta": META,
        "targets": [{"sectionId": "secA", "scode": "A", "stitle": "Materials"}],
        "subjects": [{"artisanId": "a2", "name": "Meena", "role": "PRESENT"}, {"artisanId": "a1", "name": "Giriraj", "role": "ANSWERED"}],
        "respondents": [],
        "captured_at": datetime(2026, 10, 22, 5, 0, tzinfo=UTC), "captured_at_source": "DEVICE", "language_code": None,
        "duration_ms": 1524000, "recorded_by": {"id": "u1", "name": "Nandini"},
    }
    args.update(over)
    return chips.build(**args)


def test_every_vector_carries_exactly_the_servers_fields() -> None:
    keys = set(_build())
    for case in VECTORS["cases"]:
        assert set(case["chips"]) == keys, case["name"]
        kinds = {c["kind"] for c in case["expect"]}
        assert kinds <= set(VECTORS["chipKinds"]), case["name"]
        for chip in case["expect"]:
            if chip["filter"]:
                assert chip["filter"]["key"] in set(VECTORS["filterKeys"]) | {"date"}, chip


def test_the_vectors_filter_keys_are_the_servers() -> None:
    assert VECTORS["filterKeys"] == ["q", *[k for k in VECTORS["filterKeys"] if k != "q"]]
    assert set(VECTORS["multiKeys"]) == set(filters.MULTI)
    assert set(VECTORS["filterKeys"]) == set(filters.MULTI) | {"q", "dateFrom", "dateTo"}
    assert VECTORS["values"]["source"] == list(filters.SOURCES)
    assert VECTORS["values"]["transcript"] == list(filters.TRANSCRIPT)
    assert set(VECTORS["values"]["kind"]) == set(filters.KINDS)


@pytest.mark.parametrize("case", VECTORS["queryCases"], ids=lambda c: c["query"] or "empty")
def test_each_query_vector_parses_back_to_its_filters(case: dict) -> None:
    from urllib.parse import parse_qs

    parsed = filters.parse(dict(parse_qs(case["query"])))
    for key, value in case["filters"].items():
        got = getattr(parsed, key)
        if isinstance(got, tuple):
            assert list(got) == value, key
        elif isinstance(got, date):
            assert got.isoformat() == value, key
        else:
            assert got == value, key


def test_like_escapes_its_own_characters() -> None:
    assert filters.like("50%_off\\") == "%50\\%\\_off\\\\%"


def test_a_session_filter_binds_every_value_and_never_inlines_one() -> None:
    f = filters.parse({"q": "x'; DROP TABLE", "artisanId": "a1,a2", "sectionId": "s1", "transcript": "NONE,HAS", "kind": "NONE"})
    b = filters.Sql()
    sql = " AND ".join(filters.session_where(f, b))
    assert "DROP" not in sql and "a1" not in sql
    assert ["a1", "a2"] in b.params and "%x'; DROP TABLE%" in b.params
