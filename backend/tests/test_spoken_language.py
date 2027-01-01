from __future__ import annotations

import asyncio
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest
from transcribe_recordings_fakes import NO_RECORDINGS

from app.services import transcribe_recordings
from app.transcription import languages
from app.transcription.contract import SttOptions
from app.transcription.providers import elevenlabs


def _fields(choice: str, *, conservative: bool = False) -> list[tuple[str, str]]:
    return elevenlabs.ElevenLabs().fields(SttOptions(spoken_language=choice), conservative=conservative)


def test_the_chosen_language_is_sent_to_scribe_as_language_code() -> None:
    assert ("language_code", "or") in _fields("or")
    assert ("language_code", "or") in _fields("or", conservative=True)
    assert all(name != "language_code" for name, _ in _fields("auto"))
    assert all(name != languages.MULTILINGUAL_FIELD for name, _ in _fields("auto"))


def test_a_recording_is_transcribed_in_the_language_chosen_for_it(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    from app.services import transcript_pipeline, transcription_jobs

    sent: dict[str, Any] = {}

    class _Store:
        async def cache_get(self, *_a: Any) -> Any:
            return None

    class _Media:
        async def update(self, **_k: Any) -> Any:
            return None

    def _options(_settings: Any, **kwargs: Any) -> SttOptions:
        sent["options"] = kwargs
        return SttOptions(spoken_language=kwargs.get("spoken_language") or "auto")

    async def _transcribe(_content: Any, _name: str, _mime: str, _settings: Any, **kwargs: Any) -> dict[str, Any]:
        sent["call"] = kwargs
        return {"status": "FAILED", "message": "offline"}

    monkeypatch.setattr(transcribe_recordings, "db", NO_RECORDINGS)
    monkeypatch.setattr(transcription_jobs, "PrismaTranscriptionStore", _Store)
    monkeypatch.setattr(transcription_jobs, "db", SimpleNamespace(mediafile=_Media()))
    monkeypatch.setattr(transcription_jobs.ai, "transcription_options", _options)
    monkeypatch.setattr(transcript_pipeline, "accepts_keyterms", lambda _fn: False)
    audio = tmp_path / "take.m4a"
    audio.write_bytes(b"\x00" * 64)
    media = SimpleNamespace(
        id="m-1", originalFilename="take.m4a", mimeType="audio/mp4", mediaType="AUDIO", checksum=None,
        extraMetadata={"spokenLanguage": "or"}, locationId="loc-bihar",
    )
    asyncio.run(transcription_jobs.transcribe_recording(media, SimpleNamespace(), source_path=str(audio), transcribe=_transcribe))
    assert sent["call"]["spoken_language"] == "or"
    assert sent["options"]["spoken_language"] == "or"
    assert sent["call"]["language_bias"] == ["Odia"]


def test_retranscribing_creates_a_new_version_and_keeps_the_old_one(monkeypatch: pytest.MonkeyPatch) -> None:
    from app.services import transcript_store

    calls: dict[str, Any] = {}

    class _Versions:
        async def find_first(self, **_k: Any) -> Any:
            return SimpleNamespace(version=1)

        async def create(self, **kwargs: Any) -> Any:
            calls["create"] = kwargs["data"]
            return SimpleNamespace(id="v2", version=kwargs["data"]["version"])

        async def update_many(self, **kwargs: Any) -> Any:
            calls["supersede"] = kwargs
            return 1

        async def delete_many(self, **_k: Any) -> Any:
            raise AssertionError("an old version was deleted")

    class _Turns:
        async def create_many(self, **_k: Any) -> Any:
            return 1

    monkeypatch.setattr(transcript_store, "db", SimpleNamespace(transcriptversion=_Versions(), transcriptturn=_Turns()))
    from app.transcription.transcript.turns import turns_from_text

    row = asyncio.run(
        transcript_store.create_version(
            "m-1", turns_from_text("ନମସ୍କାର", detected="or", duration_ms=1_000),
            stt_provider="elevenlabs", stt_model="scribe_v3", detected="or", duration_ms=1_000,
        )
    )
    assert row.version == 2
    assert calls["create"]["detectedLanguage"] == "or"
    assert calls["supersede"]["where"] == {"mediaFileId": "m-1", "supersededAt": None, "version": {"lt": 2}}
    assert "supersededAt" in calls["supersede"]["data"]
