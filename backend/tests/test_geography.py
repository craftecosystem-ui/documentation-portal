
from app.services.geography import (
    PRECISION_SUBJECT_PIN,
    SOURCE_SUBJECT_PIN,
    AdminLevel,
    DistrictAnchors,
    stated_point,
)


def anchors_with(*rows) -> DistrictAnchors:
    anchors = DistrictAnchors()
    anchors.seed_from_atlas()
    anchors.learn(rows)
    return anchors


def test_a_subject_pin_is_used_as_the_position_and_reported_as_measured():
    point = stated_point(
        level=AdminLevel.DISTRICT,
        state="Rajasthan",
        district="Jaipur",
        subject_latitude=26.5,
        subject_longitude=75.1,
        anchors=anchors_with(),
    )
    assert (point.latitude, point.longitude) == (26.5, 75.1)
    assert point.precision == PRECISION_SUBJECT_PIN
    assert point.source == SOURCE_SUBJECT_PIN
    assert point.key == "district:Rajasthan|Jaipur"


def test_no_state_means_unplaced_rather_than_a_guess():
    assert (
        stated_point(
            level=AdminLevel.DISTRICT,
            state=None,
            district="Bilaspur",
            subject_latitude=22.0,
            subject_longitude=82.0,
            anchors=anchors_with(),
        )
        is None
    )
