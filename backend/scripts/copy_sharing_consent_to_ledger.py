from __future__ import annotations

import argparse
import asyncio
import csv
import io
import sys
from collections import Counter
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.services import naming
from app.transcription import ledger
from scripts import qv2_guard

DESCRIPTION = "Copy every ArtisanSharingConsent answer into the Consent ledger as a CROSS_PORTAL_SHARING row."
TABLE = "ArtisanSharingConsent"
FALLBACK_NOTE = "Copied from ArtisanSharingConsent; the account that recorded it is no longer on record."
ROW = "row"
APPLY_WAIT = timedelta(seconds=15)
APPLY_TIMEOUT = timedelta(minutes=15)
ROWS_SQL = (
    'SELECT s."artisanId", s."granted", s."note", s."recordedById", s."recordedAt", s."updatedAt", '
    '(u."id" IS NOT NULL) AS "actorExists", '
    "EXISTS (SELECT 1 FROM \"Consent\" c WHERE c.\"subjectType\" = 'ARTISAN' "
    "AND c.\"subjectId\" = s.\"artisanId\" AND c.\"purpose\" = 'CROSS_PORTAL_SHARING') AS copied "
    'FROM "ArtisanSharingConsent" s LEFT JOIN "User" u ON u."id" = s."recordedById" '
    'ORDER BY s."updatedAt", s."artisanId"'
)


def _aware(value: Any) -> datetime | None:
    if isinstance(value, str):
        value = datetime.fromisoformat(value)
    if isinstance(value, datetime) and value.tzinfo is None:
        return value.replace(tzinfo=UTC)
    return value if isinstance(value, datetime) else None


def mapped(row: dict[str, Any]) -> dict[str, Any]:
    stamp = _aware(row.get("updatedAt")) or _aware(row.get("recordedAt"))
    return {
        "subject_type": ledger.ARTISAN,
        "subject_id": str(row["artisanId"]),
        "purpose": ledger.CROSS_PORTAL_SHARING,
        "state": ledger.GRANTED if row.get("granted") else ledger.REFUSED,
        "basis": ledger.VERBAL_RECORDED,
        "source": ledger.SOURCE_RESEARCHER,
        "note": row.get("note"),
        "actor_id": str(row.get("recordedById") or ""),
        "recorded_at": stamp,
        "migrated_from": ledger.legacy_key(TABLE, f"{row['artisanId']}:{stamp.isoformat() if stamp else ''}"),
    }


def plan(rows: list[dict[str, Any]]) -> dict[str, Any]:
    counts: Counter[tuple[str, str]] = Counter()
    to_copy: list[tuple[dict[str, Any], bool]] = []
    copied = 0
    for row in rows:
        if row.get("copied"):
            copied += 1
            continue
        needs_actor = not (row.get("recordedById") and row.get("actorExists"))
        target = mapped(row)
        to_copy.append((target, needs_actor))
        counts[(target["state"], "fallback actor" if needs_actor else "as recorded")] += 1
    return {"total": len(rows), "copied": copied, "to_copy": to_copy, "counts": counts}


def report(p: dict[str, Any]) -> str:
    buffer = io.StringIO()
    writer = csv.writer(buffer, lineterminator="\n")
    writer.writerow(["state", "actor", "rowsToCopy"])
    for (state, actor), n in sorted(p["counts"].items()):
        writer.writerow([state, actor, n])
    writer.writerow(["TOTAL to copy", "", len(p["to_copy"])])
    writer.writerow(["already in the ledger", "", p["copied"]])
    writer.writerow(["ArtisanSharingConsent rows in all", "", p["total"]])
    writer.writerow(["ArtisanSharingConsent rows changed or deleted", "none", ""])
    writer.writerow([ROW, "copiedFrom", "state", "actor"])
    for target, needs_actor in p["to_copy"]:
        writer.writerow([ROW, target["migrated_from"], target["state"], "fallback actor" if needs_actor else "as recorded"])
    return buffer.getvalue()


def approved_rows(approved_path: str | None) -> tuple[str, str, set[str]]:
    if not approved_path:
        raise qv2_guard.Refused("--apply needs --approved-report <the dry-run report carrying the owner's Approved-by line>")
    path = Path(approved_path)
    if not path.exists():
        raise qv2_guard.Refused(f"approved report {path} does not exist")
    text = path.read_text(encoding="utf-8")
    match = qv2_guard.APPROVAL.search(text)
    if not match:
        raise qv2_guard.Refused("the report carries no 'Approved-by: <owner email> <YYYY-MM-DD>' line")
    rows = csv.reader(io.StringIO(qv2_guard.strip_approval(text)))
    keys = {line[1] for line in rows if len(line) >= 2 and line[0] == ROW and line[1] != "copiedFrom"}
    return match.group(1), match.group(2), keys


def unapproved(p: dict[str, Any], keys: set[str]) -> int:
    return sum(1 for target, _ in p["to_copy"] if target["migrated_from"] not in keys)


async def apply(client: Any, p: dict[str, Any], fallback_actor_id: str | None) -> int:
    written = 0
    for target, needs_actor in p["to_copy"]:
        row = dict(target)
        if needs_actor:
            if not fallback_actor_id:
                raise qv2_guard.Refused("rows name no account that still exists; pass --fallback-actor-email")
            row["actor_id"] = fallback_actor_id
            row["note"] = " ".join(part for part in ((row.get("note") or "").strip(), FALLBACK_NOTE) if part)
        if await ledger.append(client, **row) is not None:
            written += 1
    return written


async def run(args: argparse.Namespace) -> int:
    url = qv2_guard.database_url(args)
    qv2_guard.check_host(url, args.allow_host)
    client = await qv2_guard.connect(url)
    try:
        async with client.tx() as tx:
            await qv2_guard.assert_read_only(tx)
            text = report(plan([dict(r) for r in await tx.query_raw(ROWS_SQL)]))
        name = naming.export_filename(entity="Artisan", what="Sharing-Consent-Ledger-Dry-Run-Report", ext="csv")
        if not args.apply:
            qv2_guard.write_report(args.out, name, text)
            print(text)
            print("DRY RUN: nothing was written. The owner approves the report before --apply.")
            return 0
        approver, day, keys = approved_rows(args.approved_report)
        fallback_id = None
        email = (args.fallback_actor_email or approver).strip().lower()
        users = await client.query_raw('SELECT "id" FROM "User" WHERE lower("email") = $1', email)
        if users:
            fallback_id = str(users[0]["id"])
        async with client.tx(max_wait=APPLY_WAIT, timeout=APPLY_TIMEOUT) as tx:
            fresh = plan([dict(r) for r in await tx.query_raw(ROWS_SQL)])
            missing = unapproved(fresh, keys)
            if missing:
                raise qv2_guard.Refused(
                    f"{missing} rows to copy are not in the approved report; run the dry run again and have it approved"
                )
            written = await apply(tx, fresh, fallback_id)
        print(f"APPLIED (approved by {approver} on {day}): {written} sharing answers copied into the ledger.")
        return 0
    finally:
        await client.disconnect()


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=DESCRIPTION)
    qv2_guard.add_common_arguments(parser)
    parser.add_argument(
        "--fallback-actor-email",
        default=None,
        help="the account rows naming no existing account are attributed to (defaults to the approver)",
    )
    return asyncio.run(run(parser.parse_args(argv)))


if __name__ == "__main__":
    raise SystemExit(main())
