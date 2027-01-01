from __future__ import annotations

import asyncio
from collections.abc import AsyncIterator, Sequence
from typing import Any

from app.services.data_explorer.zipstream import StreamingZip

TEXT_WINDOW = 100


def render_bytes(doc: Any, fmt: str, track: str, timestamps: bool) -> bytes:
    from app.transcription.transcript import render

    if fmt in {"srt", "vtt"} and track == "both":
        track = "original"
    if fmt == "md":
        return render.copy_all(doc, track, timestamps=timestamps).encode("utf-8")
    if fmt == "docx":
        return render.docx(doc, track, timestamps=timestamps)
    if fmt == "srt":
        return render.srt(doc, track).encode("utf-8")
    if fmt == "vtt":
        return render.vtt(doc, track).encode("utf-8")
    if fmt == "pdf":
        return _pdf(doc, track, timestamps)
    if fmt == "xlsx":
        return _xlsx(doc, track)
    return render.copy_all(doc, track, timestamps=timestamps).replace("**", "").replace("## ", "").encode("utf-8")


def _pdf(doc: Any, track: str, timestamps: bool) -> bytes:
    from app.services.report_model import DocumentBuilder, ReportMeta
    from app.services.report_pdf import render_pdf
    from app.transcription.transcript import render

    pages = DocumentBuilder(meta=ReportMeta(title=doc.title))
    pages.heading(doc.title, numbered=False)
    for part in render.copy_all(doc, track, timestamps=timestamps).split("\n\n")[1:]:
        pages.para(part.replace("**", "").replace("## ", ""))
    return render_pdf(pages.build(), lambda _source: None)[0]


def _xlsx(doc: Any, track: str) -> bytes:
    import io

    import xlsxwriter

    from app.transcription.transcript import render

    columns = [
        ("Start", 10, lambda t: render.timestamp(t.start_ms)),
        ("End", 10, lambda t: render.timestamp(t.end_ms)),
        ("Speaker", 20, lambda t: render.clean_name(t.speaker_name)),
        *([("Original", 70, lambda t: t.text)] if track != "english" else []),
        *([("English", 70, render.english_of)] if track != "original" else []),
    ]
    buffer = io.BytesIO()
    with xlsxwriter.Workbook(buffer, {"in_memory": True}) as book:
        sheet = book.add_worksheet("Transcript")
        bold, wrap = book.add_format({"bold": True}), book.add_format({"text_wrap": True, "valign": "top"})
        sheet.freeze_panes(1, 0)
        for column, (title, width, value) in enumerate(columns):
            sheet.set_column(column, column, width)
            sheet.write_string(0, column, title, bold)
            for row, turn in enumerate(doc.turns, start=1):
                sheet.write_string(row, column, str(value(turn) or "")[:32_000], wrap)
    return buffer.getvalue()


def _timed(doc: Any) -> bool:
    return any(int(getattr(t, "end_ms", 0) or 0) > 0 for t in getattr(doc, "turns", []) or [])


def _has_english(doc: Any) -> bool:
    if (getattr(doc, "english_text", None) or "").strip():
        return True
    return any((getattr(t, "english", None) or "").strip() for t in getattr(doc, "turns", []) or [])


def _wanted(doc: Any, fmt: str, track: str, needs_timing: bool) -> bool:
    if needs_timing and not _timed(doc):
        return False
    return not (track == "english" and not _has_english(doc))


def one_transcript_files(media: Any, context: dict[str, Any], doc: Any) -> list[tuple[str, bytes]]:
    from app.services import transcript_export, transcript_pipeline

    out: list[tuple[str, bytes]] = []
    for what, _ext, fmt, track, stamps, needs in transcript_export.BUNDLE_FILES:
        if not _wanted(doc, fmt, track, needs):
            continue
        data = render_bytes(doc, fmt, track, stamps)
        if not data.strip():
            continue
        name = transcript_pipeline.download_name(media, context, fmt, track, what=what)
        out.append((name, data))
    return out


def bundle_name(media: Any, context: dict[str, Any]) -> str:
    from app.services import transcript_pipeline

    return transcript_pipeline.download_name(media, context, "zip", "both", what="Transcript-All-Formats")


async def one_transcript_zip(files: list[tuple[str, bytes]]) -> AsyncIterator[bytes]:
    archive = StreamingZip()
    for name, data in files:
        out = await asyncio.to_thread(archive.add_bytes, name, data)
        if out:
            yield out
    yield await asyncio.to_thread(archive.close)


def _text_ids(files: Sequence[dict[str, Any] | None], start: int, first: str) -> list[str]:
    wanted = [first]
    for entry in files[start : start + TEXT_WINDOW]:
        if entry is not None and entry.get("_fill") and entry.get("mediaId"):
            wanted.append(str(entry["mediaId"]))
    return list(dict.fromkeys(wanted))


async def folder_zip(
    files: list[dict[str, Any]], load_doc: Any, *, load_texts: Any = None, readable: Any = None
) -> AsyncIterator[bytes]:
    archive = StreamingZip()
    cached: tuple[str, Any] | None = None
    texts: dict[str, str] = {}
    fetched: set[str] = set()
    written = 0
    for index, entry in enumerate(files):
        files[index] = None  # type: ignore[call-overload]
        if entry is None:
            continue
        path = str(entry.get("path") or "")
        content = entry.get("content")
        spec = entry.get("transcriptFile")
        media_id = str(entry.get("mediaId") or "")
        data: bytes | None = None
        if spec and media_id:
            if readable is not None and media_id not in readable:
                continue
            if cached is None or cached[0] != media_id:
                cached = (media_id, await load_doc(media_id))
            doc = cached[1]
            if doc is None:
                continue
            if not _wanted(doc, spec["format"], spec["track"], spec["format"] in {"srt", "vtt"}):
                continue
            data = await asyncio.to_thread(
                render_bytes, doc, spec["format"], spec["track"], bool(spec.get("timestamps"))
            )
        elif isinstance(content, str) and media_id:
            data = content.encode("utf-8")
        elif entry.get("_fill") and media_id and load_texts is not None:
            if media_id not in fetched:
                batch = _text_ids(files, index + 1, media_id)
                fetched.update(batch)
                texts.update(await load_texts(batch))
            data = str(texts.pop(media_id, "") or "").encode("utf-8")
        if not data or not data.strip():
            continue
        out = await asyncio.to_thread(archive.add_bytes, path, data)
        written += 1
        if out:
            yield out
    if not written:
        out = archive.add_bytes("No transcripts.txt", b"This folder has no transcripts yet.\n")
        if out:
            yield out
    yield await asyncio.to_thread(archive.close)
