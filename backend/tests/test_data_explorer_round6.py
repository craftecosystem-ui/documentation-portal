from __future__ import annotations

import asyncio
from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import HTTPException

from app.services import s3
from app.services.data_explorer import downloads, report_cache, signing


class Row(SimpleNamespace):
    def __getattr__(self, name: str) -> Any:
        if name.startswith("__"):
            raise AttributeError(name)
        return None


def _image() -> Row:
    return Row(id="img1", mediaType="IMAGE", mimeType="image/jpeg", objectKey="media/u/img1.jpg", originalFilename="a.jpg")


@pytest.fixture
def storage(monkeypatch: pytest.MonkeyPatch) -> dict[str, Any]:
    seen: dict[str, Any] = {"renders": 0, "puts": 0, "signed": []}
    monkeypatch.setattr(downloads, "_UNSTORED", type(downloads._UNSTORED)())
    monkeypatch.setattr(downloads, "_THUMB_SLOT", asyncio.Semaphore(1))
    monkeypatch.setattr(s3, "object_exists", lambda _key: None)

    async def render(_key: str, _edge: int) -> bytes:
        seen["renders"] += 1
        return b"webp"

    def denied(_key: str, _data: bytes, *, mime_type: str) -> None:
        seen["puts"] += 1
        raise RuntimeError("AccessDenied")

    monkeypatch.setattr(downloads, "_render_from_storage", render)
    monkeypatch.setattr(s3, "put_object_bytes", denied)
    monkeypatch.setattr(
        signing,
        "signed_get",
        lambda key, **kw: (seen["signed"].append((key, kw.get("inline"))) or f"https://bucket.example/{key}", 60),
    )
    return seen


def test_a_thumbnail_that_cannot_be_stored_falls_back_to_the_original(storage):
    response = asyncio.run(downloads.thumbnail_redirect(_image(), 256))
    assert response.status_code == 307
    assert response.headers["X-Thumbnail"] == "original"
    assert response.headers["location"] == "https://bucket.example/media/u/img1.jpg"
    assert storage["signed"] == [("media/u/img1.jpg", True)]


def test_busy_report_sheets_answer_503_with_retry_after(monkeypatch):
    from app.api.routes import data_report
    from app.services.datareport import build

    async def busy(*_a: Any, **_k: Any) -> Any:
        raise report_cache.ReportBusy(retry_after=9)

    monkeypatch.setattr(build, "catalog", busy)
    with pytest.raises(HTTPException) as refused:
        asyncio.run(data_report.report_sheets(path="", status_value=None, q=None, current_user=Row(id="u")))
    assert refused.value.status_code == 503
    assert refused.value.headers["Retry-After"] == "9"
