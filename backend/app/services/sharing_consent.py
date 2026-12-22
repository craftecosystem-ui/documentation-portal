from __future__ import annotations

from collections.abc import Iterable
from datetime import UTC, datetime
from typing import Any

from app.core.db import db
from app.services import job_supersede
from app.transcription import ledger

REFUSED_WHERE: dict[str, Any] = {"granted": False}


def refused_sql(artisan_ids_sql: str) -> str:
    return (
        'EXISTS (SELECT 1 FROM "ArtisanSharingConsent" c '
        f'WHERE c."artisanId" = ANY({artisan_ids_sql}) AND c."granted" = FALSE)'
    )


def shares(row: Any) -> bool:
    return row is None or bool(getattr(row, "granted", False))


async def refused_ids(artisan_ids: Iterable[str], *, client: Any = None) -> set[str]:
    ids = sorted({str(i) for i in artisan_ids if i})
    if not ids:
        return set()
    rows = await (client or db).artisansharingconsent.find_many(
        where={"artisanId": {"in": ids}, **REFUSED_WHERE}
    )
    return {row.artisanId for row in rows}


async def basis_for(artisan_id: str, row: Any, *, client: Any = None) -> str | None:
    current = await ledger.current_states(
        client or db, ledger.ARTISAN, [artisan_id], purpose=ledger.CROSS_PORTAL_SHARING
    )
    if artisan_id in current:
        return ledger.basis_of(current[artisan_id])
    return ledger.UNASKED_DEFAULT if row is None else None


async def record(
    artisan_id: str,
    *,
    granted: bool,
    basis: str,
    actor_id: str,
    note: str | None = None,
    client: Any = None,
) -> tuple[Any, bool]:
    preticked = basis == ledger.PRETICKED_UNCHANGED
    async with job_supersede.atomic(client or db) as target:
        existing = await target.artisansharingconsent.find_unique(where={"artisanId": artisan_id})
        if preticked and existing is not None:
            return existing, False
        written = await ledger.append(
            target,
            subject_type=ledger.ARTISAN,
            subject_id=artisan_id,
            state=ledger.GRANTED if granted else ledger.REFUSED,
            basis=basis,
            actor_id=actor_id,
            purpose=ledger.CROSS_PORTAL_SHARING,
            note=note,
        )
        if preticked and written is None:
            return existing, False
        data = {
            "granted": granted,
            "note": (note or "").strip() or None,
            "recordedById": actor_id,
            "recordedAt": datetime.now(UTC),
        }
        row = await target.artisansharingconsent.upsert(
            where={"artisanId": artisan_id},
            data={"create": {"artisanId": artisan_id, **data}, "update": data},
        )
        if not granted:
            await target.crossportalartisanlink.delete_many(where={"artisanId": artisan_id})
    return row, True
