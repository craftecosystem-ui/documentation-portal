from __future__ import annotations

import pytest
from pydantic import ValidationError

from app.schemas.common import (
    LOCATION_NOT_CLEARABLE_MESSAGE,
    LOCATION_REQUIRED_MESSAGE,
    STATED_ADDRESS_REQUIRED_MESSAGE,
    LocationInput,
    forbid_clearing_location,
    require_location,
)

BAGRU = {"latitude": 26.8137, "longitude": 75.545}
KHARAGPUR = {"latitude": 22.3149, "longitude": 87.3105}


class _Create:
    def __init__(self, location: LocationInput | None) -> None:
        self.location = location


class _Update:
    def __init__(self, **fields: object) -> None:
        self.location = fields.get("location")
        self.model_fields_set = set(fields)


def _location(**overrides: object) -> LocationInput:
    return LocationInput(**{**BAGRU, "state": "Rajasthan", "district": "Jaipur", **overrides})


def test_a_create_needs_a_state_and_a_district() -> None:
    with pytest.raises(ValueError) as caught:
        require_location(_Create(LocationInput(**KHARAGPUR)))
    assert str(caught.value) == STATED_ADDRESS_REQUIRED_MESSAGE


def test_a_create_still_needs_a_location_at_all() -> None:
    with pytest.raises(ValueError) as caught:
        require_location(_Create(None))
    assert str(caught.value) == LOCATION_REQUIRED_MESSAGE


def test_a_state_without_a_district_is_not_half_an_answer() -> None:
    with pytest.raises(ValueError):
        require_location(_Create(LocationInput(**BAGRU, state="Rajasthan")))


def test_an_update_still_may_not_empty_a_stored_location() -> None:
    with pytest.raises(ValueError) as caught:
        forbid_clearing_location(_Update(location=None))
    assert str(caught.value) == LOCATION_NOT_CLEARABLE_MESSAGE


def test_the_district_is_judged_inside_its_own_state() -> None:
    with pytest.raises(ValidationError) as caught:
        LocationInput(**BAGRU, state="Uttarakhand", district="Jaipur")
    assert "Rajasthan" in str(caught.value)


def test_the_subject_pin_is_never_derived_from_the_fix() -> None:
    resolved = _location()
    assert resolved.subjectLatitude is None and resolved.subjectLongitude is None
    assert (resolved.latitude, resolved.longitude) == (BAGRU["latitude"], BAGRU["longitude"])
