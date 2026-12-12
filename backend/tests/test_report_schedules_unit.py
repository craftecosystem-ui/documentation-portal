from __future__ import annotations

import asyncio
from datetime import UTC, datetime, timedelta
from types import SimpleNamespace

import pytest

from app.core.config import get_settings
from app.services import report_schedules as rs

KOLKATA = "Asia/Kolkata"


def _row(**extra):
    data = {
        "id": "rs1",
        "savedViewId": "v1",
        "weekday": 0,
        "hourLocal": 8,
        "timezone": KOLKATA,
        "options": {},
        "pausedAt": None,
        "lastSlotAt": None,
        "retryAfter": None,
        "lastSentAt": None,
        "lastError": None,
        "lastFileName": None,
        "lastFileBytes": None,
        "lastAttached": None,
        "createdAt": datetime(2026, 11, 1, tzinfo=UTC),
        "savedView": SimpleNamespace(name="Bagru media", path="by-workshop/w1"),
    }
    data.update(extra)
    return SimpleNamespace(**data)


def test_due_only_once_per_slot():
    now = datetime(2026, 11, 9, 3, 0, tzinfo=UTC)
    slot = datetime(2026, 11, 9, 2, 30, tzinfo=UTC)
    assert rs.due_slot(_row(lastSlotAt=datetime(2026, 11, 2, 2, 30, tzinfo=UTC)), now) == slot
    assert rs.due_slot(_row(lastSlotAt=slot), now) is None
    assert rs.due_slot(_row(lastSlotAt=slot.replace(tzinfo=None)), now) is None


def test_paused_waiting_or_stale_schedules_are_not_due():
    now = datetime(2026, 11, 9, 3, 0, tzinfo=UTC)
    old = datetime(2026, 11, 2, 2, 30, tzinfo=UTC)
    assert rs.due_slot(_row(lastSlotAt=old, pausedAt=now), now) is None
    assert rs.due_slot(_row(lastSlotAt=old, retryAfter=now + timedelta(minutes=5)), now) is None
    assert rs.due_slot(_row(lastSlotAt=old, retryAfter=now - timedelta(minutes=5)), now) is not None
    late = datetime(2026, 11, 12, 3, 0, tzinfo=UTC)
    assert rs.due_slot(_row(lastSlotAt=old), late) is None


def test_settling_a_slot_never_moves_it_back():
    now = datetime(2026, 11, 9, 10, 0, tzinfo=UTC)
    sent_today = datetime(2026, 11, 9, 2, 30, tzinfo=UTC)
    moved = rs.settle_slot(_row(lastSlotAt=sent_today), now, 1, 8, KOLKATA)
    assert moved == sent_today
    fresh = rs.settle_slot(_row(lastSlotAt=None), now, 1, 8, KOLKATA)
    assert fresh == rs.latest_slot(now, 1, 8, KOLKATA)


@pytest.mark.parametrize("value", [-1, True, 1.0])
def test_weekday_is_checked(value):
    with pytest.raises(rs.Invalid):
        rs.weekday_of(value)


@pytest.mark.parametrize("value", [-1, "8", False])
def test_hour_is_checked(value):
    with pytest.raises(rs.Invalid):
        rs.hour_of(value)


def test_timezone_defaults_and_refuses_nonsense():
    assert rs.timezone_of(None) == KOLKATA
    assert rs.timezone_of("  ") == KOLKATA
    assert rs.timezone_of(KOLKATA) == KOLKATA
    for bad in ("Mars/Olympus", 5, "x" * 80):
        with pytest.raises(rs.Invalid):
            rs.timezone_of(bad)


def test_unsubscribe_tokens_are_stable_per_schedule_and_unguessable():
    first = rs.unsubscribe_token("rs1")
    assert first == rs.unsubscribe_token("rs1")
    assert first != rs.unsubscribe_token("rs2")
    assert len(first) >= 40
    assert rs.token_digest(first) != first
    assert rs.clean_token(" " + first + " ") == first
    assert rs.clean_token("") is None
    assert rs.clean_token("x" * 300) is None
    assert rs.clean_token("bad\ntoken") is None


def test_the_runner_stays_off_when_switched_off_or_without_mail():
    off = get_settings().model_copy(update={"report_schedules_enabled": False})
    assert asyncio.run(rs.run_report_schedules(force=True, settings=off)) == {
        "ran": False, "reason": "disabled"
    }
    no_mail = get_settings().model_copy(
        update={"report_schedules_enabled": True, "mail_from_address": None}
    )
    assert asyncio.run(rs.run_report_schedules(force=True, settings=no_mail))["reason"] == (
        "mail not configured"
    )
