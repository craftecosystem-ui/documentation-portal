import importlib.machinery
import struct
import sys
import zlib
from typing import Self

import pytest

from app import ai_features
from app.ai_features.errors import (
    ProviderFailed,
)
from app.ai_features.settings import build_settings


def _png(width: int = 8, height: int = 6) -> bytes:
    raw = b"".join(b"\x00" + b"\x40\x60\x80" * width for _ in range(height))

    def chunk(tag: bytes, payload: bytes) -> bytes:
        return (
            struct.pack(">I", len(payload))
            + tag
            + payload
            + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)
        )

    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(raw, 6))
        + chunk(b"IEND", b"")
    )


class _StubResponse:
    def __init__(self, status_code: int, headers: dict[str, str], body: bytes) -> None:
        self.status_code = status_code
        self.headers = headers
        self._body = body

    def __enter__(self) -> Self:
        return self

    def __exit__(self, *_: object) -> bool:
        return False

    def iter_content(self, chunk_size: int = 8192):
        for start in range(0, len(self._body), chunk_size):
            yield self._body[start:start + chunk_size]


class _StubRequests:
    class RequestException(Exception):
        pass

    class Timeout(RequestException):
        pass

    def __init__(self, response: _StubResponse | Exception) -> None:
        self.response = response
        self.calls: list[dict] = []
        self.__spec__ = importlib.machinery.ModuleSpec("requests", None)

    def post(self, url: str, **kwargs):
        self.calls.append({"url": url, **kwargs})
        if isinstance(self.response, Exception):
            raise self.response
        return self.response


@pytest.fixture
def stub_requests(monkeypatch: pytest.MonkeyPatch):
    def install(response: _StubResponse | Exception) -> _StubRequests:
        stub = _StubRequests(response)
        monkeypatch.setitem(sys.modules, "requests", stub)
        return stub

    return install


def _hosted_settings(**overrides: str):
    base = {
        "AI_FEATURES_ENABLED": "true",
        "AI_BACKGROUND_REMOVAL_ENABLED": "true",
        "AI_BACKGROUND_REMOVAL_PROVIDER": "remove_bg",
        "REMOVE_BG_API_KEY": "test-key",
    }
    base.update(overrides)
    return build_settings(base)


def test_a_200_that_is_not_an_image_is_refused(stub_requests) -> None:
    stub_requests(_StubResponse(200, {"Content-Type": "application/json"}, b'{"ok":true}'))
    with pytest.raises(ProviderFailed) as caught:
        ai_features.remove_background(_png(), settings=_hosted_settings())
    assert "not an image" in caught.value.message


def test_an_endless_response_is_abandoned_rather_than_buffered(stub_requests) -> None:
    settings = _hosted_settings(AI_FEATURES_MAX_IMAGE_BYTES="2048")
    stub_requests(_StubResponse(200, {"Content-Type": "image/png"}, b"\x00" * (2048 * 4 + 1)))
    with pytest.raises(ProviderFailed) as caught:
        ai_features.remove_background(_png(), settings=settings)
    assert "abandoned" in caught.value.message
