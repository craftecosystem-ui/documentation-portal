from __future__ import annotations

import asyncio

import pytest
from fastapi import HTTPException


def test_dictation_sends_nothing_while_paused(monkeypatch: pytest.MonkeyPatch) -> None:
    from app.api.routes import media
    from app.services import transcription_enqueue as transcription

    async def paused(*_a, **_k) -> bool:
        return True

    async def provider(*_a, **_k):
        raise AssertionError("audio left the server while paused")

    async def read(*_a, **_k):
        raise AssertionError("the body was read while paused")

    monkeypatch.setattr(transcription, "is_paused", paused)
    monkeypatch.setattr(media, "transcribe_audio_bytes", provider)
    monkeypatch.setattr(media, "read_upload_bounded", read)
    with pytest.raises(HTTPException) as refused:
        asyncio.run(media.transcribe_media_audio(request=None, file=None, current_user=object()))
    assert refused.value.status_code == 409 and refused.value.detail["code"] == "TRANSCRIPTION_PAUSED"
