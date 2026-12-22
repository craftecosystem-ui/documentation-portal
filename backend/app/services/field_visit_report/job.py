from __future__ import annotations

import asyncio
import logging
import time
from dataclasses import dataclass, field
from datetime import UTC, datetime
from typing import Any

from app.core.db import db
from app.services import transcript_pipeline as pipeline
from app.services.archive import cap, engine
from app.services.field_visit_report import contents, document, files, inputs, store, synthesis
from app.services.field_visit_report.inputs import Inputs, SectionInput
from app.services.text_format import count_noun
from app.transcription.transcript.insight import card_date

logger = logging.getLogger(__name__)

WORKER_ID = "queue-service"
PASS_SECONDS = 30.0
GONE = "The account that asked for this report is gone."
RETRYING = "The report could not be finished just now. It will try again shortly."
GAVE_UP = "The report could not be finished. Make it again."
SUMMARY_FAILED = "Summaries could not be written just now. It will try again shortly."
DAILY_SPENT = cap.ASKS_SPENT.format(limit=cap.ASK_DAILY_LIMIT)
RETRIED_REFUSALS = frozenset({"AI_UNAVAILABLE", "CONSENT_CHANGED"})
PENDING_LINE = "Summary to follow. Make the report again to add it."
HALTS = {
    "BUDGET_PAUSED": "This month's transcription budget is used up, so {n} without a summary. "
    "Make the report again when it resets.",
    "CAP": "Today's questions are used up, so {n} without a summary. Make the report again tomorrow to add them.",
    "UNAVAILABLE": "Summaries could not be written, so {n} without a summary. Make the report again later.",
}


@dataclass
class Progress:
    entries: list[dict[str, Any]]
    cost_usd: float
    model: str | None = None
    halt: str | None = None
    retry: bool = False
    wait_seconds: int | None = None
    left: list[SectionInput] = field(default_factory=list)


def _merge(facts: Inputs, entries: list[dict[str, Any]]) -> list[dict[str, Any]]:
    by_key = {e.get("inputs"): e for e in entries}
    return [by_key[s.key] for s in facts.sections if s.key in by_key]


async def _ask(requester: Any, facts: Inputs, progress: Progress, report_id: str, deadline: float) -> None:
    for section in list(progress.left):
        if time.monotonic() >= deadline:
            return
        try:
            written = await synthesis.write(requester, facts.workshop_id, section)
        except cap.ArchiveCapUnavailable as exc:
            if exc.detail == DAILY_SPENT:
                progress.halt = "CAP"
            else:
                progress.retry = True
                progress.wait_seconds = exc.retry_after_seconds
            return
        except engine.ArchiveRefused as exc:
            if exc.code in RETRIED_REFUSALS:
                progress.retry = True
                return
            progress.halt = "BUDGET_PAUSED" if exc.code == "BUDGET_PAUSED" else None
            if progress.halt:
                return
            progress.left.remove(section)
            continue
        progress.entries = _merge(facts, [*progress.entries, written.entry])
        progress.cost_usd += written.cost_usd
        progress.model = written.model or progress.model
        progress.left.remove(section)
        await store.save_sections(report_id, progress.entries, progress.cost_usd)


def _warnings(progress: Progress, facts: Inputs, rendered: files.Rendered) -> list[str]:
    out: list[str] = []
    if progress.halt and progress.left:
        out.append(HALTS[progress.halt].format(n=count_noun(len(progress.left), "section is", "sections are")))
    if facts.capped:
        out.append("This workshop has more recordings than one report reads, so the newest were used.")
    if rendered.dropped:
        out.append(f"{count_noun(len(rendered.dropped), 'picture')} could not be drawn and left out.")
    return out


async def _publish(row: Any, requester: Any, facts: Inputs, progress: Progress) -> None:
    gathered = await contents.collect(facts, requester)
    pending = PENDING_LINE if progress.halt and progress.left else None
    gathered.coverage["summariesPending"] = pending is not None
    gathered.coverage[store.SOURCES] = contents.sources(facts, progress.entries, gathered)
    await store.save_coverage(row.id, gathered.coverage)
    now = datetime.now(UTC)
    pictures, blobs = await asyncio.to_thread(files.load_pictures, gathered.photos, gathered.portraits)
    doc = document.build(
        gathered, progress.entries, pictures, requester=str(requester.name or ""), generated=card_date(now), pending=pending
    )
    rendered = await asyncio.to_thread(files.render, doc, blobs)
    await asyncio.to_thread(files.upload, row.workshopId, row.id, rendered)
    await store.finish(
        row.id,
        {
            "fileName": files.file_name(gathered.workshop, now),
            "storageKey": files.storage_key(row.workshopId, row.id, files.PDF),
            "fileSizeBytes": len(rendered.pdf),
            "pageCount": rendered.pages,
            "checksumSha256": rendered.checksum,
            "warnings": _warnings(progress, facts, rendered),
            "model": progress.model or row.model,
            "costUsd": progress.cost_usd,
        },
    )


async def _advance(report_id: str, deadline: float) -> None:
    row = await db.fieldvisitreport.find_unique(where={"id": report_id})
    if row is None or row.status != store.RUNNING:
        return
    requester = await db.user.find_unique(where={"id": row.requestedById}) if row.requestedById else None
    if requester is None:
        await store.fail(report_id, GONE)
        return
    facts = await inputs.gather(row.workshopId, requester)
    entries = await inputs.starting_sections(facts)
    progress = Progress(entries, float(row.costUsd or 0.0), row.model, left=inputs.missing(facts, entries))
    if progress.left and pipeline.enabled():
        await _ask(requester, facts, progress, report_id, deadline)
    if progress.retry and row.attempts < store.ATTEMPTS_MAX:
        await store.retry_later(report_id, SUMMARY_FAILED, wait_seconds=progress.wait_seconds)
        return
    if progress.retry:
        progress.halt = "UNAVAILABLE"
    if progress.left and pipeline.enabled() and not progress.halt and time.monotonic() >= deadline:
        await store.yield_turn(report_id)
        return
    await store.save_sections(report_id, progress.entries, progress.cost_usd)
    await _publish(row, requester, facts, progress)


async def run_next(deadline: float) -> bool:
    report_id = await store.claim(WORKER_ID)
    if report_id is None:
        return False
    try:
        await _advance(report_id, deadline)
    except Exception:
        logger.exception("field visit report %s: pass failed; retrying", report_id)
        await store.retry_later(report_id, RETRYING, final=GAVE_UP)
    return True


async def drain(*, recover_stale: bool) -> None:
    if recover_stale:
        await store.recover()
    deadline = time.monotonic() + PASS_SECONDS
    while time.monotonic() < deadline:
        if not await run_next(deadline):
            return
