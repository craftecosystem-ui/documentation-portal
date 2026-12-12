from __future__ import annotations

from app.services import lgd


def test_a_district_of_another_state_is_state_only_never_the_other_state():
    wrong = lgd.resolve("Rajasthan", "Kachchh")
    assert (wrong.state_lgd, wrong.district_lgd, wrong.matched_by) == (8, None, lgd.STATE_ONLY)


def test_unknown_text_is_unmatched():
    for raw in (("Atlantis", "Nowhere"), ("", ""), (None, None)):
        assert lgd.resolve(*raw).matched_by == lgd.UNMATCHED
