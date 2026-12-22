from __future__ import annotations

from collections.abc import Iterable, Mapping
from datetime import UTC, datetime, timedelta
from typing import Any, Final, Literal
from uuid import uuid4

NOT_RECORDED = "NOT_RECORDED"
GRANTED = "GRANTED"
REFUSED: Final = "REFUSED"
STATES = (NOT_RECORDED, GRANTED, REFUSED)
DECISIONS = (GRANTED, REFUSED)

ARTISAN = "ARTISAN"
WORKSHOP = "WORKSHOP"
USER = "USER"
RECORDING = "RECORDING"
SUBJECT_TYPES = (ARTISAN, WORKSHOP, USER, RECORDING)

EXTERNAL_PROCESSING = "EXTERNAL_PROCESSING"
CROSS_PORTAL_SHARING = "CROSS_PORTAL_SHARING"
USAGE_ANALYTICS = "USAGE_ANALYTICS"
PUBLICATION = "PUBLICATION"
PURPOSES = (EXTERNAL_PROCESSING, CROSS_PORTAL_SHARING, USAGE_ANALYTICS, PUBLICATION)

VERBAL_RECORDED = "VERBAL_RECORDED"
VERBAL_WITNESSED = "VERBAL_WITNESSED"
SIGNED_FORM = "SIGNED_FORM"
OWNER_ATTESTATION = "OWNER_ATTESTATION"
PRETICKED_UNCHANGED = "PRETICKED_UNCHANGED"
UNASKED_DEFAULT = "UNASKED_DEFAULT"
ACTIVE_BASES = (VERBAL_RECORDED, VERBAL_WITNESSED, SIGNED_FORM, OWNER_ATTESTATION)
WRITTEN_BASES = (*ACTIVE_BASES, PRETICKED_UNCHANGED)
BASES = (*WRITTEN_BASES, UNASKED_DEFAULT)

SOURCE_RESEARCHER = "researcher"
SOURCE_OWNER = "owner attestation"

ALLOW: Final = "ALLOW"
AWAITING: Final = "AWAITING"
Verdict = Literal["ALLOW", "AWAITING", "REFUSED"]

COLUMNS = (
    '"subjectId", "state"::text AS state, "basis"::text AS basis, "source", "recordedAt", '
    '"createdAt", "actorId", "note", "evidenceMediaId", "version", "migratedFrom"'
)


def legacy_key(table: str, row_id: str) -> str:
    return f"{table}:{row_id}"



def _state(row: Any) -> str | None:
    if row is None:
        return None
    if isinstance(row, str):
        return row
    value = row.get("state") if isinstance(row, Mapping) else getattr(row, "state", None)
    return None if value is None else str(getattr(value, "value", value))


def _moment(row: Any) -> datetime | None:
    if row is None or isinstance(row, str):
        return None
    value = row.get("recordedAt") if isinstance(row, Mapping) else getattr(row, "recordedAt", None)
    if isinstance(value, str):
        try:
            value = datetime.fromisoformat(value)
        except ValueError:
            return None
    if not isinstance(value, datetime):
        return None
    return value if value.tzinfo is not None else value.replace(tzinfo=UTC)


def decide(recording: Any, subjects: Iterable[Any]) -> Verdict:
    rows = list(subjects)
    own = _state(recording)
    if own == REFUSED:
        return REFUSED
    refusals = [row for row in rows if _state(row) == REFUSED]
    if own == GRANTED:
        granted_at = _moment(recording)
        if granted_at is not None and any(
            (refused_at := _moment(row)) is not None and refused_at > granted_at for row in refusals
        ):
            return REFUSED
        return ALLOW
    if refusals:
        return REFUSED
    return ALLOW


def state_for(verdict: str) -> str:
    return {ALLOW: GRANTED, REFUSED: REFUSED}.get(verdict, NOT_RECORDED)


def basis_of(row: Any) -> str | None:
    if row is None:
        return UNASKED_DEFAULT
    value = row.get("basis") if isinstance(row, Mapping) else getattr(row, "basis", None)
    return None if value is None else str(getattr(value, "value", value))


def _refuse_preticked(subject_type: str, state: str) -> None:
    if state != GRANTED:
        raise ValueError("a box left ticked is a grant; a refusal is always an answer somebody gave")
    if subject_type == RECORDING:
        raise ValueError("a recording's own grant outranks its artisans' refusals, so it is never pre-ticked")



def _utc_text(moment: datetime) -> str:
    aware = moment if moment.tzinfo is not None else moment.replace(tzinfo=UTC)
    return aware.astimezone(UTC).replace(tzinfo=None).isoformat(timespec="milliseconds")


async def current_states(
    client: Any, subject_type: str, subject_ids: Iterable[str], *, purpose: str = EXTERNAL_PROCESSING
) -> dict[str, dict[str, Any]]:
    ids = list(dict.fromkeys(str(i) for i in subject_ids if i))
    if not ids:
        return {}
    rows = await client.query_raw(
        f"SELECT {COLUMNS} FROM consent_current_v "
        'WHERE "subjectType" = $1::"ConsentSubjectType" AND "purpose" = $2::"ConsentPurpose" '
        'AND "subjectId" = ANY($3::text[])',
        subject_type,
        purpose,
        ids,
    )
    return {str(row["subjectId"]): dict(row) for row in rows}


async def history(
    client: Any, subject_type: str, subject_id: str, *, purpose: str = EXTERNAL_PROCESSING
) -> list[dict[str, Any]]:
    rows = await client.query_raw(
        f'SELECT "id", {COLUMNS} FROM "Consent" '
        'WHERE "subjectType" = $1::"ConsentSubjectType" AND "purpose" = $2::"ConsentPurpose" '
        'AND "subjectId" = $3 ORDER BY "recordedAt" ASC, "createdAt" ASC',
        subject_type,
        purpose,
        subject_id,
    )
    return [dict(row) for row in rows]


async def append(
    client: Any,
    *,
    subject_type: str,
    subject_id: str,
    state: str,
    basis: str,
    actor_id: str,
    purpose: str = EXTERNAL_PROCESSING,
    source: str = SOURCE_RESEARCHER,
    note: str | None = None,
    evidence_media_id: str | None = None,
    recorded_at: datetime | None = None,
    version: int = 1,
    migrated_from: str | None = None,
) -> dict[str, Any] | None:
    if subject_type not in SUBJECT_TYPES:
        raise ValueError(f"unknown consent subject {subject_type!r}")
    if purpose not in PURPOSES:
        raise ValueError(f"unknown consent purpose {purpose!r}")
    if state not in DECISIONS:
        raise ValueError("a consent records GRANTED or REFUSED; NOT_RECORDED is the absence of one")
    if basis == UNASKED_DEFAULT:
        raise ValueError("UNASKED_DEFAULT is what a reader reports when nobody answered; it is never written")
    if basis not in WRITTEN_BASES:
        raise ValueError(f"unknown consent basis {basis!r}")
    if not str(subject_id or "").strip() or not str(actor_id or "").strip():
        raise ValueError("a consent names its subject and the person who recorded it")
    when = recorded_at or datetime.now(UTC)
    if basis == PRETICKED_UNCHANGED:
        _refuse_preticked(subject_type, state)
        if await current_states(client, subject_type, [subject_id], purpose=purpose):
            return None
    row_id = uuid4().hex
    for _ in range(5):
        written = await client.execute_raw(
            'INSERT INTO "Consent" ("id", "subjectType", "subjectId", "purpose", "state", "basis", '
            '"source", "version", "note", "evidenceMediaId", "actorId", "recordedAt", "migratedFrom") '
            'VALUES ($1, $2::"ConsentSubjectType", $3, $4::"ConsentPurpose", $5::"ConsentState", '
            '$6::"ConsentBasis", $7, $8, $9, $10, $11, $12::timestamp, $13) ON CONFLICT DO NOTHING',
            row_id,
            subject_type,
            subject_id,
            purpose,
            state,
            basis,
            source,
            version,
            (note or "").strip() or None,
            evidence_media_id,
            actor_id,
            _utc_text(when),
            migrated_from,
        )
        if written:
            return {"id": row_id, "recordedAt": when}
        if migrated_from is not None:
            copied = await client.query_raw(
                'SELECT 1 FROM "Consent" WHERE "migratedFrom" = $1', migrated_from
            )
            if copied:
                return None
        when = when + timedelta(milliseconds=1)
    raise RuntimeError("the consent ledger refused five moments in a row; nothing was recorded")
