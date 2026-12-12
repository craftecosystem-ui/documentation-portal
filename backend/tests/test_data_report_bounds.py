from __future__ import annotations

import asyncio
from datetime import UTC, datetime
from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import HTTPException

from app.api.routes import data_browser
from app.services.data_explorer import report_cache
from tests import report_fixtures
from tests.report_worker import body, running_worker

ADMIN = SimpleNamespace(id="admin-1", role="MASTER_ADMIN", canDownloadDataset=True)


def _report(**kwargs: Any) -> Any:
    return data_browser.data_report(
        **{"path": "", "format": "json", "status_value": None, "current_user": ADMIN, **kwargs}
    )


class _Delegate:
    def __init__(self, rows: list[Any] | None = None) -> None:
        self.rows = rows or []
        self.calls: list[dict[str, Any]] = []

    async def find_many(self, **kwargs: Any) -> list[Any]:
        self.calls.append(kwargs)
        return self.rows

    async def group_by(self, **kwargs: Any) -> list[Any]:
        self.calls.append(kwargs)
        return [{"id": "m1", "createdAt": datetime(2026, 11, 1, tzinfo=UTC)}]


def _fake_db(monkeypatch: pytest.MonkeyPatch) -> SimpleNamespace:
    sql: list[str] = []

    async def query_raw(query: str, *args: Any) -> list[dict[str, Any]]:
        sql.append(query)
        return [
            {
                "id": "m1", "originalFilename": "talk.m4a", "mediaType": "AUDIO", "sizeBytes": "2048",
                "url": None, "linkedRecordType": None, "linkedRecordId": None,
                "recordedAt": "2026-11-01T10:00:00Z", "createdAt": "2026-11-01T10:00:00+00:00",
                "uploadedById": "u1", "artisanId": None, "craftId": None, "workshopId": None,
                "productId": None, "toolId": None, "questionnaireInterviewId": None,
                "designWorkshopId": None, "hasTranscript": True,
            }
        ]

    fake = SimpleNamespace(
        mediafile=_Delegate(),
        user=_Delegate([SimpleNamespace(id="u1", name="Asha")]),
        productdocumentation=_Delegate(),
        tooldocumentation=_Delegate(),
        artisan=_Delegate(),
        workshop=_Delegate(),
        craft=_Delegate(),
        questionnaireinterview=_Delegate(),
        query_raw=query_raw,
        sql=sql,
    )
    monkeypatch.setattr(data_browser, "db", fake)
    return fake


def _projection(query: str) -> str:
    head = query.split(' FROM "MediaFile"', 1)[0]
    return head.replace(data_browser._HAS_TRANSCRIPT, "")


def test_the_media_query_names_its_columns_and_never_the_transcript(monkeypatch):
    fake = _fake_db(monkeypatch)
    scope = data_browser.Scope(records={}, media={})

    rows = asyncio.run(data_browser._report_media(None, scope))

    picked = fake.mediafile.calls[0]
    assert picked["by"] == ["id", "createdAt"] and "include" not in picked
    assert len(fake.sql) == 1
    for heavy in ("transcriptText", "transcriptSegments", "transcriptSummary", "extraMetadata", "*"):
        assert heavy not in _projection(fake.sql[0]), heavy
    (m,) = rows
    assert not hasattr(m, "transcriptText")
    assert m.hasTranscript is True and m.sizeBytes == 2048
    assert isinstance(m.createdAt, datetime) and m.uploadedBy.name == "Asha"


def test_the_transcripts_sheet_prints_the_words_it_was_handed_not_a_column(monkeypatch):
    _fake_db(monkeypatch)
    rows = asyncio.run(data_browser._report_media(None, data_browser.Scope(records={}, media={})))

    sheet = data_browser._transcript_sheet(rows, {}, {}, texts={"m1": "**Asha:** clay and gum"})

    assert sheet["rows"][0][-1] == "**Asha:** clay and gum"
    assert sheet["rows"][0][0] == "talk.m4a"


def _material_stub(monkeypatch, slow: Any) -> None:
    async def version(_db: Any) -> str:
        return "v1"

    async def scope(_user: Any, *_args: Any) -> Any:
        return data_browser.Scope(records={}, media={})

    async def records(_segs: Any, _scope: Any) -> dict[str, list[Any]]:
        return {key: [] for key in data_browser._REPORT_KEYS}

    monkeypatch.setattr(data_browser.report_cache, "data_version", version)
    monkeypatch.setattr(data_browser, "_scope_for", scope)
    monkeypatch.setattr(data_browser, "_report_material", slow)
    monkeypatch.setattr(data_browser, "_report_records", records)
    monkeypatch.setattr(data_browser, "db", report_fixtures.FakeDB())


def _built(rows: int = 3) -> dict[str, Any]:
    sheet = data_browser._sheet("Tools", "#000000", ["Tool"], [[f"tool {i}"] for i in range(rows)])
    return {"sheets": [sheet], "level": "Repository", "builtAt": "2026-11-05T10:00:00+05:30"}


def test_a_second_report_for_another_folder_waits_its_turn_instead_of_failing(monkeypatch):
    monkeypatch.setattr(data_browser, "REPORT_QUEUE", report_cache.ReportQueue(wait=5))
    calls: list[str] = []

    async def story() -> tuple[Any, Any]:
        started = asyncio.Event()
        release = asyncio.Event()

        async def slow(norm: str, *_args: Any) -> Any:
            calls.append(norm)
            if norm == "by-workshop/a":
                started.set()
                await release.wait()
            return _built()

        _material_stub(monkeypatch, slow)
        async with running_worker({ADMIN.id: ADMIN}):
            first = asyncio.create_task(_report(path="by-workshop/a"))
            await started.wait()
            second = asyncio.create_task(_report(path="by-workshop/b", format="xlsx"))
            for _ in range(500):
                if data_browser.REPORT_QUEUE.waiting == 1:
                    break
                await asyncio.sleep(0.01)
            assert not second.done()
            assert data_browser.REPORT_QUEUE.waiting == 1
            release.set()
            return await first, await second

    done, queued = asyncio.run(story())
    assert done.status_code == 200 and queued.status_code == 200
    assert body(queued)[:2] == b"PK"
    assert calls == ["by-workshop/a", "by-workshop/b"]
    assert not data_browser.REPORT_QUEUE.locked()


def test_a_full_queue_says_when_to_come_back(monkeypatch):
    monkeypatch.setattr(data_browser, "REPORT_QUEUE", report_cache.ReportQueue(depth=0, wait=5))

    async def story() -> HTTPException:
        started = asyncio.Event()
        release = asyncio.Event()

        async def slow(*_args: Any) -> Any:
            started.set()
            await release.wait()
            return _built()

        _material_stub(monkeypatch, slow)
        first = asyncio.create_task(_report(path="by-workshop/a"))
        await started.wait()
        with pytest.raises(HTTPException) as refused:
            await _report(path="by-workshop/b")
        release.set()
        await first
        return refused.value

    refused = asyncio.run(story())
    assert refused.status_code == 503
    assert refused.detail == data_browser.REPORT_BUSY
    assert refused.headers == {"Retry-After": str(report_cache.RETRY_AFTER_SECONDS)}


def test_a_failed_build_releases_the_queue(monkeypatch):
    async def broken(*_args: Any, **_kwargs: Any) -> Any:
        raise RuntimeError("boom")

    _material_stub(monkeypatch, broken)
    with pytest.raises(RuntimeError):
        asyncio.run(_report())
    assert not data_browser.REPORT_QUEUE.locked()
    assert data_browser.REPORT_QUEUE.waiting == 0
