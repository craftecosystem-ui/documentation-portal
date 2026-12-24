from __future__ import annotations

import asyncio
import hashlib
from types import SimpleNamespace
from typing import Any

import pytest

from app.services.data_explorer import isolate, walk


def test_manifest_lines_carry_a_digest_the_client_can_check(monkeypatch):
    good = "a" * 64

    async def query_raw(_sql: str, ids: list[str]) -> list[dict[str, Any]]:
        rows = {
            "m1": {"id": "m1", "contentSha256": good.upper(), "checksum": None},
            "m2": {"id": "m2", "contentSha256": None, "checksum": "b" * 64},
            "m3": {"id": "m3", "contentSha256": "not-a-digest", "checksum": None},
        }
        return [rows[i] for i in ids if i in rows]

    import app.core.db as core_db

    monkeypatch.setattr(core_db, "db", SimpleNamespace(query_raw=query_raw))
    files = [
        {"mediaId": "m1", "mediaType": "IMAGE", "sizeBytes": 10, "path": "a.jpg"},
        {"mediaId": "m2", "mediaType": "AUDIO", "sizeBytes": 20, "path": "b.mp4", "convertToMp4": True},
        {"mediaId": "m3", "mediaType": "VIDEO", "sizeBytes": 30, "path": "c.mp4"},
        {"mediaId": "m1", "content": "नील", "path": "a.md"},
        None,
    ]
    asyncio.run(walk.fill_digests(files))
    assert files[0]["sha256"] == good and files[0]["sizeBytes"] == 10
    assert files[1]["sha256"] is None and files[1]["originalSha256"] == "b" * 64
    assert files[2]["sha256"] is None
    raw = "नील".encode()
    assert files[3]["sha256"] == hashlib.sha256(raw).hexdigest() and files[3]["sizeBytes"] == len(raw)


def _media(**extra: Any) -> Any:
    base = {
        "id": "m1", "mediaType": "AUDIO", "objectKey": "media/u1/x/talk.m4a", "mimeType": "audio/mp4",
        "uploadedById": "u1", "removedAt": None, "cleanedObjectKey": None, "cleanedMimeType": None,
        "originalFilename": "talk.m4a",
    }
    return SimpleNamespace(**{**base, **extra})


def _switches(monkeypatch: pytest.MonkeyPatch, *, on: bool, key: bool, consent: bool = True) -> list[str]:
    from app.services import audio_isolation, managed_secrets, transcript_portal

    queued: list[str] = []

    async def enabled() -> bool:
        return on

    async def send(_media: Any) -> tuple[bool, str | None]:
        return consent, None if consent else "Consent was refused."

    async def enqueue(media_id: str) -> Any:
        queued.append(media_id)

    monkeypatch.setattr(audio_isolation, "enabled", enabled)
    monkeypatch.setattr(audio_isolation, "enqueue_if_enabled", enqueue)
    monkeypatch.setattr(managed_secrets, "peek_secret", lambda _name: "k" if key else None)
    monkeypatch.setattr(transcript_portal, "may_send_audio", send)
    return queued


def test_clear_voices_is_offered_only_when_switched_on_keyed_and_consented(monkeypatch):
    owner = SimpleNamespace(id="u1", role="RESEARCHER")
    stranger = SimpleNamespace(id="u2", role="RESEARCHER")
    _switches(monkeypatch, on=True, key=True)
    assert asyncio.run(isolate.can_isolate(owner, _media())) is True
    assert asyncio.run(isolate.can_isolate(stranger, _media())) is False
    assert asyncio.run(isolate.can_isolate(owner, _media(cleanedObjectKey="media/u1/y/clean.mp3"))) is False
    assert asyncio.run(isolate.can_isolate(owner, _media(mediaType="VIDEO"))) is False
    _switches(monkeypatch, on=False, key=True)
    assert asyncio.run(isolate.can_isolate(owner, _media())) is False
    _switches(monkeypatch, on=True, key=False)
    assert asyncio.run(isolate.can_isolate(owner, _media())) is False
    _switches(monkeypatch, on=True, key=True, consent=False)
    assert asyncio.run(isolate.can_isolate(owner, _media())) is False
