import asyncio
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from fastapi import FastAPI

import app.api.routes.media as media_routes
from app.api.router import api_router
from app.core import deps


MB = 1024 * 1024

RESEARCHER = SimpleNamespace(
    id="user-1",
    email="researcher@example.test",
    name="Researcher",
    role="ADMIN",
)

_APP = FastAPI()
_APP.include_router(api_router)
_APP.dependency_overrides[deps.get_current_user] = lambda: RESEARCHER


def _post(path: str, *, files: Any = None, params: Any = None) -> httpx.Response:
    async def run() -> httpx.Response:
        transport = httpx.ASGITransport(app=_APP)
        async with httpx.AsyncClient(transport=transport, base_url="http://routes.test") as client:
            return await client.post(f"/api{path}", files=files, params=params)

    return asyncio.run(run())


class _Twin:
    def __init__(self, answer: dict[str, Any] | None = None) -> None:
        self.calls: list[tuple[tuple, dict]] = []
        self._answer = answer or {"available": True, "status": "COMPLETED"}

    async def __call__(self, *args: Any, **kwargs: Any) -> dict[str, Any]:
        self.calls.append((args, kwargs))
        return self._answer


@pytest.fixture
def transcriber(monkeypatch: pytest.MonkeyPatch) -> _Twin:
    twin = _Twin({"available": True, "status": "COMPLETED", "text": "hello"})
    monkeypatch.setattr(media_routes, "transcribe_audio_bytes", twin)

    async def _unpaused(*_a: Any, **_k: Any) -> bool:
        return False

    monkeypatch.setattr(media_routes, "load_transcription_paused", _unpaused)
    monkeypatch.setattr(media_routes.transcription, "is_paused", _unpaused)
    return twin


@pytest.fixture
def analyser(monkeypatch: pytest.MonkeyPatch) -> _Twin:
    twin = _Twin({"available": True, "status": "COMPLETED", "analysis": {"valueInches": 12}})
    monkeypatch.setattr(media_routes, "analyze_measurement_image_bytes", twin)
    return twin


def test_an_oversized_dictation_clip_is_refused_before_a_provider_is_paid(transcriber: _Twin):
    oversized = b"\x00" * (26 * MB)

    response = _post("/media/transcribe", files={"file": ("long.webm", oversized, "audio/webm")})

    assert response.status_code == 413, response.status_code
    detail = response.json()["detail"]
    assert "25 MB" in detail
    assert "recording" in detail
    assert transcriber.calls == []


def test_an_oversized_grid_sheet_photograph_is_refused_at_eight_megabytes(analyser: _Twin):
    oversized = b"\xff\xd8" + b"\x00" * (9 * MB)

    response = _post(
        "/media/analyze-measurement", files={"file": ("sheet.jpg", oversized, "image/jpeg")}
    )

    assert response.status_code == 413, response.status_code
    detail = response.json()["detail"]
    assert "8 MB" in detail
    assert "grid-sheet photograph" in detail
    assert analyser.calls == []
