from datetime import UTC, datetime

from app.services.workshop_inference import (
    REASON_AMBIGUOUS,
    REASON_NO_EVIDENCE,
    RUNG_ARTISANS,
    RUNG_PARENT,
    RUNG_WINDOW,
    build_windows,
    decide,
    windows_containing,
)


class FakeWorkshop:
    def __init__(self, id, title="A workshop", date=None, startDate=None, endDate=None):
        self.id = id
        self.title = title
        self.date = date
        self.startDate = startDate
        self.endDate = endDate


def at(day: int, hour: int = 12) -> datetime:
    return datetime(2026, 6, day, hour, tzinfo=UTC)


LIVE = FakeWorkshop(
    "w-live",
    title="2nd Toolkit Workshop",
    date=at(17, 0),
    startDate=at(17, 0),
    endDate=datetime(2026, 6, 27, 23, 59, 59, 999000, tzinfo=UTC),
)


def test_a_workshop_with_no_date_at_all_is_skipped_rather_than_made_infinite():
    assert build_windows([FakeWorkshop("w1")]) == []


def test_an_ambiguous_rung_stops_the_ladder_instead_of_being_broken_by_a_weaker_one():
    plan = decide(
        "r1",
        "A row",
        [(RUNG_ARTISANS, ["w-a", "w-b"]), (RUNG_WINDOW, ["w-live"])],
    )
    assert plan.workshopId is None
    assert plan.rung is None
    assert plan.reason == REASON_AMBIGUOUS
    assert plan.candidates == ["w-a", "w-b"]


def test_no_evidence_anywhere_is_reported_as_such_and_never_guessed():
    plan = decide("r1", "A row", [(RUNG_PARENT, [None]), (RUNG_ARTISANS, []), (RUNG_WINDOW, [])])
    assert plan.workshopId is None
    assert plan.reason == REASON_NO_EVIDENCE
    assert plan.candidates == []


def test_a_record_captured_after_the_workshop_ended_stays_unmapped():
    windows = build_windows([LIVE])
    plan = decide(
        "m1",
        "misc.jpg",
        [(RUNG_PARENT, [None]), (RUNG_WINDOW, windows_containing(at(30), windows))],
    )
    assert plan.workshopId is None
    assert plan.reason == REASON_NO_EVIDENCE
