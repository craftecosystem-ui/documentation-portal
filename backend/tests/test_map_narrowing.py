
from app.api.routes.map_points import _pair_belongs
from app.services.geography import AdminLevel


def test_a_state_that_is_not_a_state_matches_nothing():
    assert not _pair_belongs("Atlantis", None, "Gujarat", None, "state", AdminLevel.STATE)
    assert not _pair_belongs(None, "Kachchh", "Gujarat", "Kachchh", "district", AdminLevel.DISTRICT)


def test_half_a_pin_is_not_a_pin_and_does_not_claim_subject_precision():
    from app.services.geography import (
        PRECISION_STATE,
        SOURCE_STATED_ADDRESS,
        STATE_SEATS,
        DistrictAnchors,
        stated_point,
    )

    anchors = DistrictAnchors()
    anchors.seed_from_atlas()

    nation = stated_point(
        level=AdminLevel.NATION,
        state="Rajasthan",
        district=None,
        subject_latitude=26.8,
        subject_longitude=None,
        anchors=anchors,
    )
    assert (nation.latitude, nation.longitude) == (
        STATE_SEATS["Rajasthan"][1],
        STATE_SEATS["Rajasthan"][2],
    )
    assert nation.source == SOURCE_STATED_ADDRESS

    district = stated_point(
        level=AdminLevel.DISTRICT,
        state="Kerala",
        district="Wayanad",
        subject_latitude=11.6,
        subject_longitude=None,
        anchors=anchors,
    )
    assert district.precision == PRECISION_STATE
    assert district.source == SOURCE_STATED_ADDRESS
