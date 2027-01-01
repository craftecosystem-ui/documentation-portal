from __future__ import annotations

import asyncio
import logging
from types import SimpleNamespace
from typing import Any

import pytest
from transcribe_recordings_fakes import NO_RECORDINGS

from app.api.routes import transcription_admin
from app.services import (
    app_settings,
    media_queue,
    transcribe_recordings,
    transcript_backfill,
    transcript_insights,
    transcript_pipeline,
)


def _row(mode: str | None) -> SimpleNamespace:
    return SimpleNamespace(transcriptionMode=mode)


class _Reached(Exception):
    pass


def test_no_automatic_translation_is_queued_while_transcribe_only(monkeypatch: pytest.MonkeyPatch) -> None:
    async def load() -> Any:
        return _row("RAW")

    async def tripwire(*_a: Any, **_k: Any) -> Any:
        raise AssertionError("a translation was queued while transcribe only")

    monkeypatch.setattr(transcript_insights, "db", NO_RECORDINGS)
    monkeypatch.setattr(transcript_insights, "enabled", lambda: True)
    monkeypatch.setattr(app_settings, "load_app_settings", load)
    monkeypatch.setattr(transcript_insights, "current_insight", tripwire)
    monkeypatch.setattr(transcript_insights, "enqueue", tripwire)
    assert asyncio.run(transcript_insights.enqueue_after_transcript("m1")) is None


def _insights_job_wiring(monkeypatch: pytest.MonkeyPatch, requester: str | None, mode: str) -> list[str]:
    stopped: list[str] = []

    async def requested(_job: Any) -> Any:
        return requester

    async def load() -> Any:
        return _row(mode)

    async def stop(*, job_id: str | None = None) -> int:
        stopped.append(str(job_id))
        return 1

    def reached(*_a: Any, **_k: Any) -> Any:
        raise _Reached

    async def reached_async(*_a: Any, **_k: Any) -> Any:
        raise _Reached

    monkeypatch.setattr(transcribe_recordings, "db", NO_RECORDINGS)
    monkeypatch.setattr(transcript_insights, "job_requester", requested)
    monkeypatch.setattr(media_queue, "load_app_settings", load)
    monkeypatch.setattr(transcript_pipeline, "stop_automatic_translation", stop)
    monkeypatch.setattr(transcript_insights, "current_insight", reached_async)
    monkeypatch.setattr(transcript_insights, "select_sources", reached)
    monkeypatch.setattr(transcript_insights, "consent_refusal", reached_async, raising=False)
    monkeypatch.setattr(transcript_pipeline, "generate", reached_async)
    return stopped


def test_a_queued_automatic_translation_stands_down_when_its_turn_comes(monkeypatch: pytest.MonkeyPatch) -> None:
    stopped = _insights_job_wiring(monkeypatch, None, "RAW")
    job = SimpleNamespace(id="job-auto", mediaFileId="m1")
    asyncio.run(media_queue._process_insights_job(job, SimpleNamespace(id="m1")))
    assert stopped == ["job-auto"]


def test_the_settings_route_sets_the_choice_stops_queued_translations_and_audits_it(
    monkeypatch: pytest.MonkeyPatch, caplog: pytest.LogCaptureFixture
) -> None:
    saved: list[tuple[bool, Any]] = []
    stopped: list[Any] = []

    async def save(on: bool, by: Any = None) -> Any:
        saved.append((on, by))
        return _row("REFINED_TRANSLATED" if on else "RAW")

    async def stop(*, job_id: Any = None) -> int:
        stopped.append(job_id)
        return 3

    async def state() -> dict[str, Any]:
        return {"transcribeOnly": bool(saved and not saved[-1][0])}

    monkeypatch.setattr(app_settings, "save_translation", save)
    monkeypatch.setattr(transcript_pipeline, "stop_automatic_translation", stop)
    monkeypatch.setattr(transcription_admin, "_state", state)
    transcript_backfill._estimate_cache.update(value={"costUsd": 9.0}, at=0.0)
    user = SimpleNamespace(id="admin1", email="admin@example.org")
    with caplog.at_level(logging.WARNING):
        answer = asyncio.run(
            transcription_admin.update_transcription_settings(
                transcription_admin.TranscriptionSettingsUpdate(transcribeOnly=True), user
            )
        )
    assert answer == {"transcribeOnly": True}
    assert saved == [(False, "admin1")] and stopped == [None]
    assert transcript_backfill._estimate_cache == {}, "the estimate is worked out again without translation"
    assert any("transcribeOnly=True" in r.getMessage() and "stoppedTranslations=3" in r.getMessage() for r in caplog.records)

    back = asyncio.run(
        transcription_admin.update_transcription_settings(
            transcription_admin.TranscriptionSettingsUpdate(transcribeOnly=False), user
        )
    )
    assert back == {"transcribeOnly": False}
    assert saved[-1] == (True, "admin1") and stopped == [None], "turning it on stops nothing and queues nothing"
