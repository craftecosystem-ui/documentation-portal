from __future__ import annotations

import asyncio
import re
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

import pytest

from app.transcription import ledger

BACKEND = Path(__file__).resolve().parents[1]
MIGRATION = BACKEND / "prisma" / "migrations" / "20261103090000_one_consent_store" / "migration.sql"
T0 = datetime(2026, 10, 18, 0, 0, tzinfo=UTC)


def _row(state: str, at: datetime | None = None) -> dict[str, Any]:
    return {"state": state, "recordedAt": at}


def test_no_answer_is_consent_assumed_by_default_and_is_sent() -> None:
    assert ledger.decide(None, []) == ledger.ALLOW
    assert ledger.decide(None, [None]) == ledger.ALLOW
    assert ledger.decide(None, [_row("GRANTED"), None]) == ledger.ALLOW
    assert ledger.decide(None, ["NOT_RECORDED", None]) == ledger.ALLOW


def test_any_refusal_refuses_and_a_later_grant_allows_again() -> None:
    assert ledger.decide(None, [_row("GRANTED"), "GRANTED"]) == ledger.ALLOW
    assert ledger.decide(None, [_row("GRANTED"), _row("REFUSED")]) == ledger.REFUSED
    assert ledger.decide(None, [None, _row("REFUSED")]) == ledger.REFUSED, "one refusal among the unanswered"
    assert ledger.decide(None, [None, _row("GRANTED", T0 + timedelta(days=1))]) == ledger.ALLOW


def test_the_recordings_own_refusal_wins_over_every_grant() -> None:
    assert ledger.decide(_row("REFUSED", T0), [_row("GRANTED", T0)]) == ledger.REFUSED
    assert ledger.decide("REFUSED", []) == ledger.REFUSED


def test_the_recordings_own_grant_allows_unless_a_subject_refused_after_it() -> None:
    later = T0 + timedelta(days=2)
    earlier = T0 - timedelta(days=2)
    assert ledger.decide(_row("GRANTED", T0), []) == ledger.ALLOW
    assert ledger.decide(_row("GRANTED", T0), [_row("REFUSED", earlier)]) == ledger.ALLOW
    assert ledger.decide(_row("GRANTED", T0), [_row("REFUSED", later)]) == ledger.REFUSED
    assert ledger.decide(_row("GRANTED", T0), [_row("REFUSED", later.isoformat())]) == ledger.REFUSED
    assert ledger.decide("GRANTED", ["REFUSED"]) == ledger.ALLOW


class _Ledger:
    def __init__(self) -> None:
        self.rows: list[tuple[Any, ...]] = []

    async def execute_raw(self, _sql: str, *args: Any) -> int:
        natural = (args[1], args[2], args[3], args[6], args[11])
        migrated = args[12]
        if any(row[:5] == natural for row in self.rows) or (
            migrated is not None and any(row[5] == migrated for row in self.rows)
        ):
            return 0
        self.rows.append((*natural, migrated, args[4]))
        return 1

    async def query_raw(self, sql: str, *args: Any) -> list[dict[str, Any]]:
        if "consent_current_v" in sql:
            subject_type, purpose, ids = args
            return [
                {"subjectId": row[1], "state": row[6]}
                for row in self.rows
                if row[0] == subject_type and row[2] == purpose and row[1] in ids
            ]
        (migrated,) = args
        return [{"x": 1}] if any(row[5] == migrated for row in self.rows) else []


def _append(client: _Ledger, **kwargs: Any) -> Any:
    base = {
        "subject_type": ledger.ARTISAN,
        "subject_id": "a-1",
        "state": ledger.GRANTED,
        "basis": ledger.VERBAL_RECORDED,
        "actor_id": "u-1",
        "recorded_at": T0,
    }
    return asyncio.run(ledger.append(client, **{**base, **kwargs}))


def test_two_answers_in_one_millisecond_are_both_kept() -> None:
    client = _Ledger()
    first = _append(client)
    second = _append(client, state=ledger.REFUSED)
    assert first["recordedAt"] == T0
    assert second["recordedAt"] == T0 + timedelta(milliseconds=1)
    assert [row[6] for row in client.rows] == ["GRANTED", "REFUSED"]


@pytest.mark.parametrize(
    "bad",
    [
        {"state": "NOT_RECORDED"},
        {"basis": "GUESSED"},
        {"subject_id": " "},
        {"basis": "UNASKED_DEFAULT"},
        {"basis": "PRETICKED_UNCHANGED", "state": "REFUSED"},
        {"basis": "PRETICKED_UNCHANGED", "subject_type": "RECORDING"},
    ],
)
def test_a_row_that_says_nothing_is_refused(bad: dict[str, Any]) -> None:
    with pytest.raises(ValueError):
        _append(_Ledger(), **bad)


def test_a_box_left_ticked_never_overrides_an_answer_on_file() -> None:
    client = _Ledger()
    _append(client, state=ledger.REFUSED)
    assert _append(client, basis=ledger.PRETICKED_UNCHANGED, recorded_at=T0 + timedelta(days=1)) is None
    assert [row[6] for row in client.rows] == ["REFUSED"]
    assert _append(client, subject_id="a-2", basis=ledger.PRETICKED_UNCHANGED) is not None


def test_the_migration_is_additive_and_safe_to_run_twice() -> None:
    sql = MIGRATION.read_text(encoding="utf-8")
    statements = [line for line in sql.splitlines() if line.strip() and not line.startswith("--")]
    assert not re.search(r"\b(DROP|RENAME|TRUNCATE|DELETE FROM|UPDATE)\b", "\n".join(statements), re.IGNORECASE)
    assert sql.count("EXCEPTION WHEN duplicate_object THEN NULL") == 4
    assert 'CREATE TABLE IF NOT EXISTS "Consent"' in sql
    assert 'ADD COLUMN IF NOT EXISTS "migratedFrom"' in sql
    assert sql.count("CREATE INDEX IF NOT EXISTS") + sql.count("CREATE UNIQUE INDEX IF NOT EXISTS") == 4
    assert "CREATE OR REPLACE VIEW consent_current_v" in sql
