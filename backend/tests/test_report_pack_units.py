from __future__ import annotations

import asyncio
import io
import zipfile
from datetime import UTC, datetime
from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import HTTPException
from pypdf import PdfReader

from app.services import transcript_pipeline
from app.services.datareport import pack, pdf_summary
from app.transcription.transcript.render import RenderDoc, RenderTurn


def _summary(**overrides: Any) -> pdf_summary.Summary:
    base: dict[str, Any] = {
        "portal_title": "Design Workshop",
        "folder": "Bagru block printing",
        "path": "by-workshop/w1",
        "generated_by": "Explorer Admin",
        "generated_at": datetime(2026, 11, 5, 10, 30, tzinfo=UTC),
        "data_version": "12:3456",
        "options": [("Answers", "Original and English")],
        "kpis": [("Files", "128", "3.2 GB"), ("Recordings", "36", ""), ("Coverage", "64%", "")],
        "media_by_type": [("Images", 80, 1 << 30), ("Audio recordings", 36, 1 << 28), ("Documents", 0, 0)],
        "transcript_status": [("Ready", 30, pdf_summary.GREEN), ("Failed", 2, pdf_summary.RED)],
        "sections": [pdf_summary.SectionBar("Identity", 10, 2, 1)],
        "coverage": [
            pdf_summary.Coverage(
                "Bagru",
                [(f"S{i}", f"Section {i}") for i in range(17)],
                [
                    pdf_summary.CoverageRow(f"Kamla {n}", "Dabu", 12, 40, 7, "3 of 4 ready", ["complete", "partial", "missing"] * 6)
                    for n in range(25)
                ],
            )
        ],
        "quotes": [
            pdf_summary.Quote("हम लोग नील से रंगते हैं।", "We dye with indigo.", "Kamla", "talk.m4a"),
            pdf_summary.Quote("Plain words", "", None, "clip.mp4"),
        ],
        "pack_files": pack.pack_contents("Report.xlsx", "Summary.pdf"),
    }
    base.update(overrides)
    return pdf_summary.Summary(**base)


def _doc(timed: bool, english: bool) -> RenderDoc:
    turns = [
        RenderTurn("t1", "Kamla", 0, 2500 if timed else 0, "नील से रंगते हैं", "We dye with indigo" if english else None),
        RenderTurn("t2", "Ravi", 2500 if timed else 0, 5200 if timed else 0, "हाँ", "Yes" if english else None),
    ]
    return RenderDoc(title="Talk", languages=["Hindi"], duration_ms=5200, speaker_count=2, turns=turns)


def _prepared(transcripts: list[tuple[str, str]]) -> pack.Prepared:
    return pack.Prepared(
        zip_name="Pack.zip",
        xlsx_name="Report.xlsx",
        xlsx=b"PK\x03\x04" + b"x" * (pack.XLSX_PIECE + 10),
        pdf_name="Summary.pdf",
        pdf=pdf_summary.build(_summary()),
        folder="Bagru",
        path="by-workshop/w1",
        generated_by="Explorer Admin",
        generated_at=datetime(2026, 11, 5, 10, 30, tzinfo=UTC),
        data_version="1:2",
        transcripts=transcripts,
        withheld=1,
        capped=False,
        files=3,
        bytes=4096,
        quotes=2,
        coverage=True,
    )


async def _collect(chunks: Any) -> bytes:
    return b"".join([chunk async for chunk in chunks])


def test_the_pack_zip_holds_the_workbook_summary_transcripts_and_a_readme(monkeypatch):
    monkeypatch.setattr(
        transcript_pipeline,
        "download_name",
        lambda media, context, fmt, track, what=None: f"{media.id}-{what}.{fmt}",
    )
    docs = {"m1": _doc(True, True), "m2": _doc(False, False)}

    async def load(media_id: str) -> Any:
        if media_id == "gone":
            return None
        if media_id == "boom":
            raise RuntimeError("render failed")
        return SimpleNamespace(id=media_id), docs[media_id], {}

    prepared = _prepared([("m1", "talk.m4a"), ("m2", "notes.m4a"), ("gone", "gone.m4a"), ("boom", "boom.m4a")])
    payload = asyncio.run(_collect(pack.stream(prepared, load)))
    archive = zipfile.ZipFile(io.BytesIO(payload))
    assert archive.testzip() is None
    names = archive.namelist()
    assert names[0] == "Report.xlsx" and names[-1] == "README.txt"
    assert archive.read("Report.xlsx").startswith(b"PK\x03\x04")
    assert archive.getinfo("Report.xlsx").compress_type == zipfile.ZIP_STORED
    PdfReader(io.BytesIO(archive.read("Summary.pdf")))
    assert "Transcripts/m1-Transcript-Bilingual.docx" in names
    assert "Transcripts/m1-Subtitles-With-Speakers.srt" in names
    assert "Transcripts/m1-Subtitles-With-Speakers-English.srt" in names
    assert "Transcripts/m2-Transcript-Bilingual.docx" in names
    assert not any(n.startswith("Transcripts/m2-") and n.endswith(".srt") for n in names)
    docx = zipfile.ZipFile(io.BytesIO(archive.read("Transcripts/m1-Transcript-Bilingual.docx")))
    assert "word/document.xml" in docx.namelist()
    srt = archive.read("Transcripts/m1-Subtitles-With-Speakers.srt").decode("utf-8")
    assert "00:00:00,000 --> 00:00:02,500" in srt
    readme = archive.read("README.txt").decode("utf-8")
    for name in names:
        assert name in readme, name
    assert "gone.m4a" in readme and "boom.m4a" in readme
    assert "consent" in readme
    assert prepared.xlsx == b"" and prepared.pdf == b""


def test_a_failed_workbook_never_becomes_a_pack():
    async def broken(user: Any, params: pack.PackParams) -> tuple[bytes, str]:
        return b'{"detail": "boom"}', "Report.xlsx"

    with pytest.raises(HTTPException) as caught:
        asyncio.run(pack.prepare(SimpleNamespace(name="A"), pack.PackParams(), xlsx_builder=broken))
    assert caught.value.status_code == 500


def test_bad_options_are_refused_before_any_work():
    async def never(user: Any, params: pack.PackParams) -> tuple[bytes, str]:
        raise AssertionError("must not build")

    with pytest.raises(HTTPException) as caught:
        asyncio.run(pack.prepare(SimpleNamespace(), pack.PackParams(answers="klingon"), xlsx_builder=never))
    assert caught.value.status_code == 422


def test_delivery_hooks_run_only_after_the_whole_zip_streamed(monkeypatch):
    monkeypatch.setattr(transcript_pipeline, "download_name", lambda media, context, fmt, track, what=None: f"{what}.{fmt}")
    calls: list[str] = []

    async def hook() -> None:
        calls.append("delivered")

    async def broken() -> None:
        raise RuntimeError("hook failed")

    async def load(media_id: str) -> Any:
        return SimpleNamespace(id=media_id), _doc(True, False), {}

    prepared = _prepared([("a", "a")])
    prepared.delivered = [broken, hook]

    async def run() -> None:
        chunks = pack.stream(prepared, load)
        await chunks.__anext__()
        assert calls == []
        async for _chunk in chunks:
            pass

    asyncio.run(run())
    assert calls == ["delivered"]
