from __future__ import annotations

import pytest

from app.services.address import (
    DistrictReconciliationError,
    district_error,
    normalize_district,
    reconcile_geocoded_district,
    validate_district,
)


def test_unreconcilable_geocoder_value_raises_rather_than_writing_free_text() -> None:
    with pytest.raises(DistrictReconciliationError) as caught:
        reconcile_geocoded_district("Gujarat", "Bhuj Taluka")

    assert caught.value.state == "Gujarat"
    assert caught.value.value == "Bhuj Taluka"
    assert "Bhuj Taluka" in str(caught.value)


def test_dissolved_district_is_not_guessed_at() -> None:
    with pytest.raises(DistrictReconciliationError):
        reconcile_geocoded_district("Delhi", "Shahdara")


def test_district_of_the_wrong_state_is_rejected_and_names_the_right_one() -> None:
    message = district_error("Rajasthan", normalize_district("Rajasthan", "Kachchh"))

    assert message is not None
    assert "Gujarat" in message
    assert "Rajasthan" in message

    with pytest.raises(ValueError, match="Gujarat"):
        validate_district("Rajasthan", "Kachchh")


def test_district_without_a_state_asks_for_the_state_first() -> None:
    message = district_error(None, "Jaipur")

    assert message is not None
    assert "state" in message.lower()


def test_unknown_state_reports_the_state_not_the_district() -> None:
    message = district_error("Atlantis", "Jaipur")

    assert message is not None
    assert "Atlantis" in message
