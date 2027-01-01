from __future__ import annotations

import asyncio
import logging
import signal
import time
from collections.abc import Awaitable, Callable
from contextlib import suppress
from typing import Any

from app.core.config import get_settings
from app.core.db import connect_db, disconnect_db, ensure_db_connected
from app.questionnaire.sessions import maybe_close_stale_sessions
from app.services import artisan_duplicates, transcript_backfill, usage
from app.services.archive import engine as archive_engine
from app.services.email_outbox import process_next_email_jobs
from app.services.field_visit_report import job as field_visit_report_job
from app.services.media_queue import process_next_media_jobs, queue_work_due, run_insights_lane
from app.services.report_schedules import run_report_schedules
from app.services.search_indexer import (
    compact_queue as compact_search_queue,
    drain as drain_search_index,
    embed_pending as embed_search_documents,
)
from app.services.themes import suggest as theme_suggestions
from app.services.transcribe_recordings import purge_bin, tell_who_waited
from app.services.transcript_pipeline import lift_last_months_pause
from app.services.weekly_digest import run_weekly_digests
from app.services.workshop_auto_map import maybe_run_nightly_auto_map
from app.transcription import workdir

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
logger = logging.getLogger("app.worker")

SEARCH_INDEX_INTERVAL_SECONDS = 15.0
SEARCH_INDEX_BATCH = 100
SEARCH_EMBED_BATCH = 32
SEARCH_COMPACT_INTERVAL_SECONDS = 600.0

RECOVERY_INTERVAL_SECONDS = 60.0

_last_search_compaction = {"at": float("-inf")}


async def run_search_index_pass(settings: Any) -> None:
    if not settings.unified_search_enabled:
        now = time.monotonic()
        if now - _last_search_compaction["at"] >= SEARCH_COMPACT_INTERVAL_SECONDS:
            _last_search_compaction["at"] = now
            await compact_search_queue()
        return
    await drain_search_index(batch=SEARCH_INDEX_BATCH)
    await asyncio.sleep(0)
    await embed_search_documents(batch=SEARCH_EMBED_BATCH, settings=settings)


async def run_scheduled_reports(settings: Any) -> None:
    try:
        await run_report_schedules(settings=settings)
    except Exception:
        logger.exception("Scheduled report pass failed")


async def run_reports_lane(stop: asyncio.Event, settings: Any) -> None:
    from app.services.datareport import jobs as report_jobs

    await report_jobs.run_lane(stop, between=lambda: run_scheduled_reports(settings))


async def _wait_for_stop(stop: asyncio.Event, interval: float) -> None:
    with suppress(asyncio.TimeoutError):
        await asyncio.wait_for(stop.wait(), timeout=interval)


async def run_drain_lane(
    stop: asyncio.Event, name: str, drain: Callable[..., Awaitable[None]], interval: float
) -> None:
    last_recovery = float("-inf")
    while not stop.is_set():
        now = time.monotonic()
        recover = now - last_recovery >= RECOVERY_INTERVAL_SECONDS
        try:
            await drain(recover_stale=recover)
            if recover:
                last_recovery = now
        except Exception:
            logger.exception("%s pass failed; backing off", name)
        await _wait_for_stop(stop, interval)


def start_drain_lanes(stop: asyncio.Event, interval: float) -> list[asyncio.Task[None]]:
    lanes: list[tuple[str, Callable[..., Awaitable[None]]]] = [
        ("Archive answer", archive_engine.drain),
        ("Theme suggestion", theme_suggestions.drain),
        ("Field-visit report", field_visit_report_job.drain),
    ]
    return [
        asyncio.create_task(run_drain_lane(stop, name, drain, interval)) for name, drain in lanes
    ]


async def run_field_voices_lane(stop: asyncio.Event, settings: Any) -> None:
    from app.services import cross_portal
    from app.services.field_voices import refresh as field_voices_refresh

    if not cross_portal.field_voices_active(settings):
        await field_voices_refresh.run_quiet_lane(stop)
        return
    await field_voices_refresh.run_lane(stop, settings)


async def _run() -> None:
    settings = get_settings()
    interval = max(settings.media_queue_interval_seconds, 1.0)

    stop = asyncio.Event()
    loop = asyncio.get_running_loop()
    for sig in (signal.SIGTERM, signal.SIGINT):
        with suppress(NotImplementedError):
            loop.add_signal_handler(sig, stop.set)

    with suppress(Exception):
        await connect_db()

    logger.info("Media queue worker started (interval=%.1fs)", interval)
    with suppress(Exception):
        await asyncio.to_thread(workdir.on_worker_start)
    lane = asyncio.create_task(run_insights_lane(stop, settings))
    voices = asyncio.create_task(run_field_voices_lane(stop, settings))
    reports = asyncio.create_task(run_reports_lane(stop, settings))
    drains = start_drain_lanes(stop, interval)
    last_search_pass = 0.0
    try:
        while not stop.is_set():
            media_due, mail_due = True, True
            try:
                await ensure_db_connected()
                media_due, mail_due = await queue_work_due()
                if media_due:
                    await process_next_media_jobs(
                        limit=settings.media_queue_batch_size,
                        worker_id="queue-service",
                        settings=settings,
                        skip_insights=True,
                    )
            except Exception:
                logger.exception("Media queue iteration failed; backing off")
            try:
                if mail_due:
                    await process_next_email_jobs(worker_id="queue-service", settings=settings)
            except Exception:
                logger.exception("E-mail outbox iteration failed; backing off")
            try:
                await maybe_run_nightly_auto_map()
            except Exception:
                logger.exception("Nightly workshop filing failed; will retry")
            try:
                await run_weekly_digests(settings=settings)
            except Exception:
                logger.exception("Weekly digest pass failed")
            if time.monotonic() - last_search_pass >= SEARCH_INDEX_INTERVAL_SECONDS:
                last_search_pass = time.monotonic()
                try:
                    await run_search_index_pass(settings)
                except Exception:
                    logger.exception("Search index pass failed; backing off")
            try:
                await artisan_duplicates.maybe_run(settings)
            except Exception:
                logger.exception("Duplicate-artisan scan failed; it runs again tomorrow")
            try:
                await maybe_close_stale_sessions()
            except Exception:
                logger.exception("Nightly session close failed; will retry")
            try:
                await transcript_backfill.maybe_run()
            except Exception:
                logger.exception("Transcript backfill pass failed; it runs again later")
            try:
                await usage.purge_expired()
            except Exception:
                logger.exception("Usage retention purge failed; it runs again later")
            await purge_bin()
            await tell_who_waited()
            await lift_last_months_pause()
            with suppress(asyncio.TimeoutError):
                await asyncio.wait_for(stop.wait(), timeout=interval)
    finally:
        stop.set()
        lane.cancel()
        reports.cancel()
        voices.cancel()
        for task in drains:
            task.cancel()
        with suppress(asyncio.CancelledError, Exception):
            await lane
        with suppress(asyncio.CancelledError, Exception):
            await reports
        with suppress(asyncio.CancelledError, Exception):
            await voices
        for task in drains:
            with suppress(asyncio.CancelledError, Exception):
                await task
        await disconnect_db()
        logger.info("Media queue worker stopped")


def main() -> None:
    asyncio.run(_run())


if __name__ == "__main__":
    main()
