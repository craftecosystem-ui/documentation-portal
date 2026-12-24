from __future__ import annotations

import argparse
import asyncio
import hashlib
import json
import pathlib
import sys
from collections import Counter
from dataclasses import dataclass, field
from typing import Any

from app.core.db import connect_db, db, disconnect_db
from app.services import (
    transcript_insights as insights,
    transcript_pipeline as pipeline,
    transcript_store as store,
)
from app.transcription.transcript import translate

WRITE = "write"
DONE = "done"
REPAIR = "repair"
STATES = (
    WRITE, DONE, REPAIR, "missing", "no_transcript", "no_insight", "changed", "edited", "queued",
    "consent", "transcript_changed", "quote_missing",
)
SHOWN_IDS = 20


@dataclass
class Plan:
    provider: str
    model_id: str
    entries: list[dict[str, Any]]


@dataclass
class Verdict:
    state: str
    media: Any = None
    turn_rows: list[Any] = field(default_factory=list)


def load_plan(path: pathlib.Path) -> Plan:
    data = json.loads(path.read_text(encoding="utf-8"))
    provider, model_id, entries = data.get("provider"), data.get("modelId"), data.get("insights")
    if not provider or not model_id or not isinstance(entries, list):
        raise SystemExit(f"{path} needs provider, modelId and an insights list")
    for entry in entries:
        missing = {"mediaId", "insightId", "insightVersion", "versionId", "fingerprint", "summaryLines", "quotes"} - set(entry)
        if missing:
            raise SystemExit(f"plan entry {entry.get('mediaId')} lacks {sorted(missing)}")
    return Plan(str(provider), str(model_id), entries)


def fingerprint(turn_rows: list[Any]) -> str:
    rows = [
        [r.id, pipeline._current_text(r), pipeline._current_english(r) or "", r.translationStatus]
        for r in turn_rows
    ]
    return hashlib.sha256(json.dumps(rows, ensure_ascii=False, separators=(",", ":")).encode()).hexdigest()


def quotes_hold(entry: dict[str, Any], turn_rows: list[Any]) -> bool:
    texts = {r.id: translate.normalise(pipeline._current_text(r)) for r in turn_rows}
    return all(
        (needle := translate.normalise(q.get("original") or "")) and needle in texts.get(q.get("turnId"), "")
        for q in entry["quotes"]
    )


def written_by_plan(row: Any, entry: dict[str, Any]) -> bool:
    return bool(
        row.version == int(entry["insightVersion"]) + 1
        and row.editedAt is None
        and list(row.summaryLines or []) == list(entry["summaryLines"])
        and [q.get("original") for q in row.quotes or []] == [q["original"] for q in entry["quotes"]]
    )


async def classify(entry: dict[str, Any], plan: Plan) -> Verdict:
    media = await db.mediafile.find_unique(where={"id": entry["mediaId"]})
    if media is None:
        return Verdict("missing")
    if str(media.transcriptStatus or "").upper() not in {"COMPLETED", "EMPTY"} or not insights.select_sources(media)[0]:
        return Verdict("no_transcript")
    current = await insights.current_insight(media.id)
    if current is None:
        return Verdict("no_insight")
    if written_by_plan(current, entry):
        same = current.provider == plan.provider and current.modelId == plan.model_id
        return Verdict(DONE if same else REPAIR, media)
    if current.id != entry["insightId"] or current.version != int(entry["insightVersion"]):
        return Verdict("changed")
    if current.editedAt is not None:
        return Verdict("edited")
    if await insights.active_job(media.id) is not None:
        return Verdict("queued")
    if await insights.consent_refusal(media) is not None:
        return Verdict("consent")
    version = await store.current_version(media.id)
    turn_rows = await store.turns_of(version.id) if version is not None and version.id == entry["versionId"] else []
    if not turn_rows or fingerprint(turn_rows) != entry["fingerprint"]:
        return Verdict("transcript_changed")
    if not quotes_hold(entry, turn_rows):
        return Verdict("quote_missing")
    return Verdict(WRITE, media, turn_rows)


def pass_result(entry: dict[str, Any], turn_rows: list[Any], model_id: str) -> translate.PassResult:
    result = translate.PassResult(
        primary_language=entry.get("primaryLanguage"),
        summary=list(entry["summaryLines"]),
        quotes=[{"turnId": q["turnId"], "original": q["original"], "english": q["english"]} for q in entry["quotes"]],
        model=model_id,
    )
    for row in turn_rows:
        text = pipeline._current_text(row)
        if not text.strip():
            continue
        english = pipeline._current_english(row)
        if row.translationStatus == translate.ALREADY_ENGLISH:
            result.translations[row.id] = translate.TurnOut(row.id, translate.ALREADY_ENGLISH, text)
        elif (english or "").strip():
            result.translations[row.id] = translate.TurnOut(row.id, translate.TRANSLATED, english)
        else:
            result.translations[row.id] = translate.TurnOut(row.id, translate.FAILED, None)
    return result


async def stamp(row_id: str, plan: Plan) -> None:
    await db.transcriptinsight.update(where={"id": row_id}, data={"provider": plan.provider, "modelId": plan.model_id})


async def write(entry: dict[str, Any], verdict: Verdict, plan: Plan) -> Any:
    labels = pipeline._speaker_labels(verdict.turn_rows, await store.speakers_of(verdict.media.id))
    result = pass_result(entry, verdict.turn_rows, plan.model_id)
    row = await pipeline._write_insight(verdict.media, result, verdict.turn_rows, labels, None)
    await stamp(row.id, plan)
    await pipeline._index(verdict.media.id)
    return row


async def verify(entry: dict[str, Any], plan: Plan) -> bool:
    media = await db.mediafile.find_unique(where={"id": entry["mediaId"]})
    current = await insights.current_insight(entry["mediaId"])
    previous = await db.transcriptinsight.find_unique(where={"id": entry["insightId"]})
    return bool(
        media is not None
        and current is not None
        and written_by_plan(current, entry)
        and current.provider == plan.provider
        and current.modelId == plan.model_id
        and current.sourceHash == insights.media_source_hash(media)
        and previous is not None
        and previous.supersededAt is not None
    )


def report(states: dict[str, list[str]], heading: str) -> None:
    print(heading)
    for state in STATES:
        ids = states.get(state, [])
        if ids:
            print(f"  {state:<19} {len(ids)}")
            if state not in (WRITE, DONE):
                for media_id in ids[:SHOWN_IDS]:
                    print(f"    {media_id}")
    print("STATE " + " ".join(f"{state}={len(states.get(state, []))}" for state in STATES))


async def apply_one(entry: dict[str, Any], plan: Plan) -> str:
    verdict = await classify(entry, plan)
    if verdict.state == REPAIR:
        current = await insights.current_insight(entry["mediaId"])
        await stamp(current.id, plan)
    elif verdict.state == WRITE:
        await write(entry, verdict, plan)
    else:
        return verdict.state
    return verdict.state if await verify(entry, plan) else "unverified"


async def run(plan: Plan, *, apply: bool, limit: int) -> int:
    states: dict[str, list[str]] = {}
    work: list[dict[str, Any]] = []
    for entry in plan.entries:
        verdict = await classify(entry, plan)
        states.setdefault(verdict.state, []).append(entry["mediaId"])
        if verdict.state in (WRITE, REPAIR):
            work.append(entry)
    report(states, f"MODE: {'APPLY' if apply else 'PLAN (no changes)'}; {len(plan.entries)} summaries in the plan")
    if not apply:
        return 0
    outcome: Counter[str] = Counter()
    for entry in work[:limit] if limit else work:
        state = await apply_one(entry, plan)
        outcome[state] += 1
        if state not in (WRITE, REPAIR):
            print(f"  not written, {state}: {entry['mediaId']}")
    print(
        f"written={outcome[WRITE]} repaired={outcome[REPAIR]} unverified={outcome['unverified']} "
        f"skipped={sum(n for s, n in outcome.items() if s not in (WRITE, REPAIR, 'unverified'))}"
    )
    return 1 if outcome["unverified"] else 0


async def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Write prepared interview summaries as new summary versions.")
    parser.add_argument("--plan", required=True, type=pathlib.Path, help="decrypted plan JSON")
    parser.add_argument("--apply", action="store_true", help="write (default: print the plan only)")
    parser.add_argument("--limit", type=int, default=0, help="write at most N (0 writes all)")
    args = parser.parse_args(argv)
    plan = load_plan(args.plan)
    await connect_db()
    try:
        return await run(plan, apply=args.apply, limit=max(args.limit, 0))
    finally:
        await disconnect_db()


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
