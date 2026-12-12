import asyncio
from types import SimpleNamespace

import pytest
import requests

from app.services import ai


class _Response:
    def __init__(self, status_code: int = 200, payload: dict | None = None, headers: dict | None = None,
                 text: str = "") -> None:
        self.status_code = status_code
        self.headers = headers or {}
        self.text = text
        self._payload = payload or {}

    def json(self) -> dict:
        return self._payload

    def raise_for_status(self) -> None:
        if self.status_code >= 400:
            raise requests.HTTPError(f"HTTP {self.status_code}", response=self)


class _Recorder:
    def __init__(self, responses: list) -> None:
        self._responses = list(responses)
        self.calls: list[dict] = []

    def __call__(self, url: str, **kwargs):
        self.calls.append({"url": url, **kwargs})
        nxt = self._responses.pop(0) if len(self._responses) > 1 else self._responses[0]
        if isinstance(nxt, Exception):
            raise nxt
        return nxt


@pytest.fixture
def post(monkeypatch: pytest.MonkeyPatch):
    def install(*responses) -> _Recorder:
        recorder = _Recorder(list(responses))
        monkeypatch.setattr(ai.requests, "post", recorder)
        monkeypatch.setattr(ai.managed_secrets, "peek_secret", lambda name: "test-key")
        return recorder

    return install


def _settings(**overrides) -> SimpleNamespace:
    base = {
        "elevenlabs_stt_model": "scribe_v1",
        "deepgram_stt_model": "nova-3",
        "openai_transcription_model": "whisper-1",
    }
    base.update(overrides)
    return SimpleNamespace(**base)


def _deepgram_payload(alternative: dict) -> dict:
    return {"results": {"channels": [{"alternatives": [alternative]}]}}


def test_elevenlabs_falls_back_to_scribe_v2_when_scribe_v3_refuses_the_request(post) -> None:
    recorder = post(
        _Response(422, text="model_id not available"),
        _Response(payload={"text": "bagru printing"}),
    )

    result = ai._post_elevenlabs_transcription(b"a", "a.webm", "audio/webm", _settings())

    assert result["status"] == "COMPLETED"
    assert result["model"] == "scribe_v2"
    first = dict(field for field in recorder.calls[0]["data"] if field[0] != "keyterms")
    assert first["model_id"] == "scribe_v3"
    second = dict(field for field in recorder.calls[1]["data"] if field[0] != "keyterms")
    assert second["model_id"] == "scribe_v2"
    assert second["diarize"] == "true"
    assert not [f for f in recorder.calls[1]["data"] if f[0] == "keyterms"]
    assert len(recorder.calls) == 2


def test_a_second_refusal_is_a_real_failure(post) -> None:
    post(_Response(400, text="nope"), _Response(400, text="still nope"))
    with pytest.raises(requests.HTTPError):
        ai._post_deepgram_transcription(b"a", "a.wav", "audio/wav", _settings())


def _transcribe(monkeypatch, order: list[str]) -> dict:
    async def _no_refresh() -> None:
        return None

    async def _order() -> list[str]:
        return order

    monkeypatch.setattr(ai.managed_secrets, "refresh_if_stale", _no_refresh)
    monkeypatch.setattr(ai.app_settings, "load_stt_provider_order", _order)
    return asyncio.run(ai.transcribe_audio_bytes(b"audio", "a.wav", "audio/wav", _settings()))


def test_a_rejected_key_hands_the_job_to_the_next_provider(monkeypatch, post) -> None:
    post(
        _Response(401, text="invalid api key"),
        _Response(payload=_deepgram_payload({"transcript": "sanganeri chhapai"})),
    )

    result = _transcribe(monkeypatch, ["elevenlabs", "deepgram", "whisper"])

    assert result["status"] == "COMPLETED"
    assert result["provider"] == "deepgram"
    assert result["text"] == "sanganeri chhapai"


def test_throttling_everywhere_defers_instead_of_failing(monkeypatch, post) -> None:
    post(_Response(429, headers={"Retry-After": "45"}, text="slow down"))

    result = _transcribe(monkeypatch, ["elevenlabs", "deepgram", "whisper"])

    assert result["status"] == "RATE_LIMITED"
    assert result["retryAfter"] == 45.0
    assert result["message"] == "Transcription is busy; it will retry automatically."


def test_an_unavailable_provider_defers_but_a_broken_one_fails(monkeypatch, post) -> None:
    post(_Response(503, text="overloaded"))
    assert _transcribe(monkeypatch, ["elevenlabs", "deepgram", "whisper"])["status"] == "RATE_LIMITED"

    post(_Response(500, text="internal error"))
    failed = _transcribe(monkeypatch, ["elevenlabs", "deepgram", "whisper"])
    assert failed["status"] == "FAILED"


def test_throttling_mixed_with_a_hard_failure_still_terminates(monkeypatch, post) -> None:
    post(
        _Response(429, text="slow down"),
        _Response(401, text="invalid key"),
        _Response(429, text="slow down"),
    )

    result = _transcribe(monkeypatch, ["elevenlabs", "deepgram", "whisper"])

    assert result["status"] == "FAILED"
    assert "Deepgram's key isn't working" in result["message"]
