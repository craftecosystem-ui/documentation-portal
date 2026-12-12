
from app.api.routes.map_points import _group_geography, _origin_points
from app.services.geography import (
    AdminLevel,
    DistrictAnchors,
)


class FakeLocation:
    def __init__(self, state=None, district=None, pin=None, latitude=None, longitude=None):
        self.state = state
        self.district = district
        self.subjectLatitude = pin[0] if pin else None
        self.subjectLongitude = pin[1] if pin else None
        self.latitude = latitude
        self.longitude = longitude


def anchors() -> DistrictAnchors:
    seeded = DistrictAnchors()
    seeded.seed_from_atlas()
    return seeded


DEGREES = 0.25


def group(count: int, location_id: str | None = None, place: str | None = None) -> dict:
    row: dict = {"_count": {"_all": count}}
    if location_id is not None:
        row["locationId"] = location_id
    if place is not None:
        row["place"] = place
    return row


def test_neither_source_means_unplaced():
    assert _group_geography(None, "Somewhere nobody has heard of", AdminLevel.DISTRICT, anchors(), DEGREES) is None
    assert _group_geography(None, None, AdminLevel.DISTRICT, anchors(), DEGREES) is None
    assert _group_geography(FakeLocation(), "", AdminLevel.DISTRICT, anchors(), DEGREES) is None


def test_an_unplaceable_group_is_reported_not_dropped():
    points, unplaced, placed_total = _origin_points(
        [("artisans", [group(5, None, "�"), group(3, None, None)])],
        {},
        AdminLevel.DISTRICT,
        anchors(),
        DEGREES,
    )
    assert points == {}
    assert placed_total == 0
    assert sum(entry["total"] for entry in unplaced) == 8
    assert any(entry["label"] == "No place recorded" for entry in unplaced)


def test_the_level_never_changes_the_total():
    locations = {
        "a": FakeLocation(state="Rajasthan", district="Jaipur"),
        "b": FakeLocation(state="Gujarat", district="Kachchh"),
    }
    grouped = [("artisans", [group(2, "a"), group(3, "b")])]
    totals = {
        level: _origin_points(grouped, locations, level, anchors(), DEGREES)[2] for level in AdminLevel
    }
    assert set(totals.values()) == {5}
