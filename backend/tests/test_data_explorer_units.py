from __future__ import annotations

import asyncio
import csv
import dataclasses
import io
import zipfile
from types import SimpleNamespace
from typing import Any

import pytest

from app.services.data_explorer import (
    browse,
    convert,
    downloads,
    report_tools,
    signing,
    stats,
    transcript_zip,
    tree,
    walk,
    zipstream,
)


class Row(SimpleNamespace):
    def __getattr__(self, name: str) -> Any:
        if name.startswith("__"):
            raise AttributeError(name)
        return None


def _media_entry(mid: str, media_type: str, name: str, size: int | None = 10, **extra: Any) -> dict[str, Any]:
    entry = {
        "name": name,
        "path": name,
        "kind": "file",
        "mediaId": mid,
        "mediaType": media_type,
        "sizeBytes": size,
        "url": f"https://bucket.example/{mid}",
        "originalFilename": name,
        "transcriptAvailable": False,
    }
    entry.update(extra)
    return entry


def test_a_signed_link_is_reused_inside_its_window_and_renewed_after():
    signing.forget()
    made: list[int] = []

    def sign() -> str:
        made.append(1)
        return f"https://signed.example/{len(made)}"

    first, age = signing.cached(("k", "x"), 3600, sign, now=1000.0)
    again, left = signing.cached(("k", "x"), 3600, sign, now=1000.0 + 600)
    later, _ = signing.cached(("k", "x"), 3600, sign, now=1000.0 + signing.REUSE_SECONDS + 1)
    assert first == again != later
    assert age == signing.REUSE_SECONDS
    assert left == signing.REUSE_SECONDS - 600
    assert len(made) == 2
    _short, short_age = signing.cached(("k", "short"), 900, sign, now=5.0)
    assert short_age == 450
    assert signing.redirect_headers(left)["Cache-Control"] == f"private, max-age={left}"
    signing.forget()
    assert signing.size() == 0


def test_table_search_matches_every_word_across_all_rows_not_the_preview():
    rows = [[f"row {i}", "plain"] for i in range(500)]
    rows.append(["Indigo dabu", "Bagru block"])
    sheet = {"name": "Products", "columns": ["Name", "Place"], "rows": rows, "prose": []}
    (found,) = report_tools.search([sheet], "dabu BAGRU")
    assert found["rows"] == [["Indigo dabu", "Bagru block"]]
    assert found["matchedRows"] == 1 and found["totalRows"] == 501
    (many,) = report_tools.search([sheet], "plain")
    assert many["matchedRows"] == 500 and len(many["rows"]) == report_tools.SEARCH_MAX_ROWS
    assert many["truncated"] is True


def test_a_sheet_downloads_as_csv_with_a_bom_in_bounded_chunks():
    rows = [[f"r{i}", "x" * 300] for i in range(2000)]
    sheet = {"name": "Big", "columns": ["Id", "Text"], "rows": rows, "prose": []}
    chunks = list(report_tools.csv_chunks(sheet))
    assert len(chunks) > 1
    assert max(len(c) for c in chunks) < 600_000
    text = b"".join(chunks).decode("utf-8")
    assert text.startswith("﻿")
    parsed = list(csv.reader(io.StringIO(text.lstrip("﻿"))))
    assert parsed[0] == ["Id", "Text"] and len(parsed) == 2001


def test_the_streaming_zip_is_readable_and_names_collisions():
    archive = zipstream.StreamingZip()
    out = bytearray()
    out += archive.add_bytes("a/one.txt", b"first")
    out += archive.add_bytes("a/one.txt", b"second")
    for part in archive.add_chunks("big.bin", (b"z" * 1000 for _ in range(50))):
        out += part
    out += archive.close()
    with zipfile.ZipFile(io.BytesIO(bytes(out))) as handle:
        names = handle.namelist()
        assert names == ["a/one.txt", "a/one (2).txt", "big.bin"]
        assert handle.read("a/one (2).txt") == b"second"
        assert len(handle.read("big.bin")) == 50_000
        assert handle.testzip() is None


def test_zip_entry_names_cannot_climb_out_of_the_archive():
    archive = zipstream.StreamingZip()
    assert archive.unique("../../etc/passwd") == "etc/passwd"
    assert archive.unique("") == "file"


def _walker(include: set[str] | None = None) -> walk.Walk:
    async def no_level(_path: str, _scope: Any) -> Any:
        return [], None

    return walk.Walk(no_level, SimpleNamespace(), include)


def test_audio_is_listed_as_mp4_with_its_real_name_kept_for_the_fallback():
    walker = _walker()
    walker.emit_entries([_media_entry("m1", "AUDIO", "Talk.m4a", 99)], "Folder", set())
    (entry,) = walker.files
    assert entry["path"] == "Folder/Talk.mp4"
    assert entry["originalPath"] == "Folder/Talk.m4a"
    assert entry["convertToMp4"] is True and entry["sizeBytes"] == 99


def test_a_media_file_reached_twice_is_listed_once_and_include_filters_types():
    walker = _walker({"images"})
    entries = [
        _media_entry("m1", "IMAGE", "Loom.jpg"),
        _media_entry("m1", "IMAGE", "Loom.jpg"),
        _media_entry("m2", "VIDEO", "Clip.mp4"),
        {"name": "details.txt", "path": "details.txt", "kind": "file", "content": "about"},
    ]
    walker.emit_entries(entries, "", set())
    assert [f["path"] for f in walker.files] == ["Loom.jpg"]


def test_a_transcript_without_its_text_is_marked_to_be_filled_later():
    walker = _walker({"transcripts"})
    walker.emit_entries(
        [_media_entry("m1", "AUDIO", "Talk.m4a", transcriptAvailable=True, _transcriptName="Talk.md")],
        "",
        set(),
    )
    (entry,) = walker.files
    assert entry["_fill"] == "m1" and entry["content"] is None
    assert walk.media_count(walker.files) == 0
    stats.annotate(walker.files)
    assert entry["typeToken"] == "transcripts"


def test_the_walk_stops_at_the_file_cap_and_says_so(monkeypatch):
    monkeypatch.setattr(walk, "MAX_MANIFEST_FILES", 5)
    walker = _walker()
    walker.emit_entries([_media_entry(f"m{i}", "IMAGE", f"p{i}.jpg") for i in range(9)], "", set())
    assert len(walker.files) == 5 and walker.truncated is True


LEVEL_CALLS: list[str] = []


async def _counted_level(path: str, _scope: Any) -> Any:
    LEVEL_CALLS.append(path)
    return [_media_entry("m-1", "IMAGE", "p.jpg")], None


@dataclasses.dataclass
class _WalkScope:
    records: dict[str, Any]


def _versions(monkeypatch: Any, *values: str) -> None:
    pending = list(values)

    async def version(_db: Any, _tables: Any = None) -> str:
        return pending.pop(0) if len(pending) > 1 else pending[0]

    monkeypatch.setattr(walk.report_cache, "data_version", version)


def test_a_repeat_walk_is_served_from_the_cache_until_the_data_changes(monkeypatch):
    monkeypatch.setenv(walk.CACHE_SWITCH, "1")
    walk.WALK_CACHE.clear()
    LEVEL_CALLS.clear()
    _versions(monkeypatch, "1:1", "1:1", "1:1", "1:2")
    scope = _WalkScope(records={})

    async def walked() -> tuple[list[dict[str, Any]], bool]:
        return await walk.manifest_files(_counted_level, scope, [("", "")], None, fill=False)

    async def run() -> list[Any]:
        first = await walked()
        second = await walked()
        second[0][0]["path"] = "changed"
        third = await walked()
        fourth = await walked()
        return [first, third, fourth]

    first, third, fourth = asyncio.run(run())
    assert first == third == fourth
    assert third[0][0]["path"] == "p.jpg"
    assert LEVEL_CALLS == ["", ""]


def test_a_local_listing_or_a_switched_off_cache_walks_every_time(monkeypatch):
    walk.WALK_CACHE.clear()
    LEVEL_CALLS.clear()
    _versions(monkeypatch, "1:1")
    scope = _WalkScope(records={})

    async def local(path: str, level_scope: Any) -> Any:
        return await _counted_level(path, level_scope)

    async def twice(level: Any) -> None:
        for _ in range(2):
            await walk.manifest_files(level, scope, [("", "")], None, fill=False)

    monkeypatch.setenv(walk.CACHE_SWITCH, "1")
    asyncio.run(twice(local))
    monkeypatch.setenv(walk.CACHE_SWITCH, "0")
    asyncio.run(twice(_counted_level))
    assert len(LEVEL_CALLS) == 4


def test_tree_pages_carry_links_and_leave_transcript_text_out_when_lean():
    entries = [
        {"name": "B", "path": "x/B", "kind": "folder"},
        _media_entry("img", "IMAGE", "a.jpg", _media=SimpleNamespace(mimeType="image/jpeg")),
        _media_entry("vid", "VIDEO", "c.mp4", transcriptAvailable=True),
        {"name": "t.transcript.md", "path": "t", "kind": "file", "content": "words", "mediaId": "aud", "_txMedia": "aud"},
        {"name": "details.txt", "path": "d", "kind": "file", "content": "about"},
    ]
    page, total, cursor = asyncio.run(tree.shape(entries, lean=True, limit=3))
    assert total == 5 and cursor == "3"
    assert [e["name"] for e in page] == ["B", "a.jpg", "c.mp4"]
    image = page[1]
    assert image["thumbnailPath"] == "/data/media/img/thumbnail"
    assert image["previewPath"] == "/data/media/img/preview"
    assert image["downloadPath"] == "/data/media/img/download"
    assert page[2]["transcriptPath"] == "/data/media/vid/transcript"
    rest, _total, done = asyncio.run(tree.shape(entries, lean=True, cursor=cursor, limit=3))
    assert done is None
    by_name = {e["name"]: e for e in rest}
    assert "content" not in by_name["t.transcript.md"]
    assert by_name["t.transcript.md"]["transcriptPath"] == "/data/media/aud/transcript"
    assert by_name["details.txt"]["content"] == "about"
    assert all(not k.startswith("_") for e in [*page, *rest] for k in e)


def test_svg_and_unknown_types_get_no_inline_preview():
    assert "previewPath" not in downloads.entry_links("s", "IMAGE", "image/svg+xml")
    assert "thumbnailPath" not in downloads.entry_links("s", "IMAGE", "image/svg+xml")
    assert set(downloads.entry_links("d", "OTHER")) == {"downloadPath"}
    assert "previewPath" in downloads.entry_links("p", "PDF", "application/pdf")
    pdf = SimpleNamespace(mediaType="PDF", mimeType="application/pdf")
    html = SimpleNamespace(mediaType="DOCUMENT", mimeType="text/html")
    assert downloads.previewable(pdf) and not downloads.previewable(html)


def test_svg_with_a_mime_parameter_is_still_refused_inline(monkeypatch):
    from fastapi import HTTPException

    for raw in ("image/svg+xml; charset=utf-8", " Image/SVG+XML;charset=UTF-8"):
        assert set(downloads.entry_links("s", "IMAGE", raw)) == {"downloadPath"}
        svg = Row(id="s", mediaType="IMAGE", mimeType=raw, objectKey="media/u/s.svg")
        assert not downloads.previewable(svg)
        with pytest.raises(HTTPException) as refused:
            downloads.preview_redirect(svg)
        assert refused.value.status_code == 415
        with pytest.raises(HTTPException) as no_thumb:
            asyncio.run(downloads.thumbnail_redirect(svg, 256))
        assert no_thumb.value.status_code == 404
    signed: list[str] = []
    monkeypatch.setattr(
        signing, "signed_get", lambda key, **kw: (signed.append(kw["mime_type"]) or f"https://bucket.example/{key}", 60)
    )
    png = Row(id="p", mediaType="IMAGE", mimeType="image/png; name=x", objectKey="media/u/p.png", originalFilename="p.png")
    assert downloads.preview_redirect(png).status_code == 307
    assert signed == ["image/png"]


def test_a_transcript_whose_consent_was_refused_is_withheld_even_without_legacy_text(monkeypatch):
    from fastapi import HTTPException

    from app.api.routes import data_explorer
    from app.services import transcript_export

    media = Row(id="m1", hasTranscript=False, transcriptText=None)
    rendered: list[str] = []

    async def media_for(user: Any, media_id: str, **kw: Any) -> Any:
        return media

    async def verdicts(ids: list[str], _client: Any) -> dict[str, str]:
        return dict.fromkeys(ids, transcript_export.WITHHELD)

    async def texts(ids: list[str]) -> dict[str, str]:
        return {}

    async def render_doc(row: Any) -> Any:
        rendered.append(str(row.id))
        raise AssertionError("a refused transcript must not be rendered")

    monkeypatch.setattr(data_explorer, "media_for", media_for)
    monkeypatch.setattr(transcript_export, "_verdicts", verdicts)
    monkeypatch.setattr(data_explorer.slim, "transcript_texts", texts)
    monkeypatch.setattr(data_explorer.transcript_pipeline, "enabled", lambda: True)
    monkeypatch.setattr(data_explorer.transcript_pipeline, "render_doc", render_doc)
    with pytest.raises(HTTPException) as refused:
        asyncio.run(data_explorer.media_transcript("m1", current_user=Row(id="u")))
    assert refused.value.status_code == 404
    assert rendered == []


def test_a_failed_conversion_sends_the_original_under_its_real_name(monkeypatch):
    signing.forget()
    monkeypatch.setattr(convert, "available", lambda: False)
    monkeypatch.setattr(
        signing, "signed_get", lambda key, **kw: (f"https://bucket.example/{key}?n={kw['filename']}", 900)
    )
    media = Row(
        id="m1",
        mediaType="AUDIO",
        mimeType="audio/ogg",
        sizeBytes=10,
        objectKey="media/u/abc/Talk.ogg",
        originalFilename="Talk.ogg",
        url=None,
        recordedAt=None,
        createdAt=None,
    )
    before = convert.snapshot().get("fallback", 0)
    response = asyncio.run(downloads.media_download(media, fmt="mp4", fallback=True))
    assert response.status_code == 307
    assert response.headers["X-Conversion"] == "original"
    assert response.headers["Cache-Control"] == "private, max-age=900"
    assert ".ogg" in response.headers["location"]
    assert convert.snapshot()["fallback"] == before + 1
    from fastapi import HTTPException

    with pytest.raises(HTTPException) as refused:
        asyncio.run(downloads.media_download(media, fmt="mp4", fallback=False))
    assert refused.value.status_code == 503


def test_folder_transcript_zip_writes_each_format_and_skips_unreadable_ones():
    files = [
        {"path": "A/Talk.md", "mediaId": "m1", "content": "legacy words"},
        {"path": "A/Talk.srt", "mediaId": "m2", "transcriptFile": {"format": "srt", "track": "original", "timestamps": True}},
        {"path": "A/Gone.md", "mediaId": "m3", "transcriptFile": {"format": "md", "track": "both", "timestamps": True}},
    ]
    doc = SimpleNamespace(turns=[SimpleNamespace(end_ms=1000, english="")], english_text=None)

    async def load_doc(media_id: str) -> Any:
        return doc if media_id == "m2" else None

    rendered: list[tuple[str, str]] = []

    def fake_render(_doc: Any, fmt: str, track: str, _stamps: bool) -> bytes:
        rendered.append((fmt, track))
        return b"1\n00:00:00,000 --> 00:00:01,000\nhi\n"

    original = transcript_zip.render_bytes
    transcript_zip.render_bytes = fake_render
    try:
        async def collect() -> bytes:
            return b"".join([part async for part in transcript_zip.folder_zip(files, load_doc)])

        data = asyncio.run(collect())
    finally:
        transcript_zip.render_bytes = original
    with zipfile.ZipFile(io.BytesIO(data)) as handle:
        assert sorted(handle.namelist()) == ["A/Talk.md", "A/Talk.srt"]
        assert handle.read("A/Talk.md") == b"legacy words"
    assert rendered == [("srt", "original")]


def test_browse_pages_flag_a_cut_list_and_search_every_row():
    assert browse.envelope(120, 1, 100) == {"total": 120, "page": 1, "pageSize": 100, "pages": 2, "truncated": True}
    assert browse.envelope(120, 2, 100)["truncated"] is False
    assert browse.page_args(None, 500) == (1, browse.PAGE_SIZE_MAX)
    scope = SimpleNamespace(records={"createdById": "u1"}, media={"uploadedById": "u1"})
    where = browse.where_for(browse.KINDS["media"], scope, "loom  video", None)
    assert {"removedAt": None} in where["AND"]
    assert {"uploadedById": "u1"} in where["AND"]
    words = next(part for part in where["AND"] if "AND" in part)["AND"]
    assert len(words) == 2
    craft = browse.where_for(browse.KINDS["craft"], scope, None, None)
    assert craft == {"mergedIntoId": None}
    interviews = browse.where_for(browse.KINDS["interview"], scope, None, ["w1"])
    assert {"workshopId": {"in": ["w1"]}} in interviews["AND"]
    assert {"deletedAt": None, "mergedIntoId": None} in interviews["AND"]


def test_a_browse_row_names_every_artisan_of_a_tool_head_first_and_finds_it_by_any_of_them():
    def link(aid: str, name: str) -> SimpleNamespace:
        return SimpleNamespace(artisanId=aid, artisan=SimpleNamespace(id=aid, name=name))

    grinder = SimpleNamespace(toolkitName="Grinder", artisanId="a0", artisanName="Salim", artisanLinks=[link("a1", "Fahim"), link("a2", "Moin Khan")])
    assert browse.label("tool", grinder) == "Grinder · Salim, Fahim, Moin Khan"
    linked_late = SimpleNamespace(toolkitName="Chisel", artisanId="a2", artisanName="Moin Khan", artisanLinks=[link("a1", "Fahim"), link("a2", "Moin Khan")])
    assert browse.label("tool", linked_late) == "Chisel · Moin Khan, Fahim", "the head leads even when linked after another"
    where = browse.where_for(browse.KINDS["tool"], SimpleNamespace(records=None), "moin", None)
    ors = where["AND"][0]["OR"]
    assert {"artisanLinks": {"some": {"artisan": {"is": {"name": {"contains": "moin", "mode": "insensitive"}}}}}} in ors
    assert {"artisanName": {"contains": "moin", "mode": "insensitive"}} in ors


def test_a_recording_over_the_conversion_ceiling_is_refused_or_sent_as_it_is(monkeypatch):
    from fastapi import HTTPException

    monkeypatch.setattr(convert, "available", lambda: True)
    monkeypatch.setattr(signing, "signed_get", lambda key, **kw: (f"https://bucket.example/{key}", 60))
    media = Row(
        id="big",
        mediaType="AUDIO",
        mimeType="audio/wav",
        sizeBytes=convert.MAX_SOURCE_BYTES + 1,
        objectKey="media/u/abc/Big.wav",
        originalFilename="Big.wav",
    )
    with pytest.raises(HTTPException) as refused:
        asyncio.run(downloads.media_download(media, fmt="mp4", fallback=False))
    assert refused.value.status_code == 413
    sent = asyncio.run(downloads.media_download(media, fmt="mp4", fallback=True))
    assert sent.headers["X-Conversion"] == "original"
    plain = asyncio.run(downloads.media_download(media, fmt="original", fallback=False))
    assert plain.status_code == 307 and plain.headers["X-Conversion"] == "none"


def test_a_transcript_page_keeps_filling_until_it_is_full_for_a_narrow_viewer(monkeypatch):
    from app.api.routes import transcript_data

    ids = [f"m{n:02d}" for n in range(1, 31)]
    pages: list[str | None] = []

    async def select_page(f, cursor, *, limit, client=None):
        pages.append(cursor)
        start = 0 if cursor is None else ids.index(cursor) + 1
        return ids[start : start + limit]

    async def visible_fn(user):
        async def visible(page):
            return {mid for mid in page if int(mid[1:]) % 3 == 0}

        return visible

    async def load(shown, *, sees_spend=False, client=None):
        return {mid: {"mediaId": mid} for mid in shown}

    async def filters(request):
        return SimpleNamespace(echo=dict)

    monkeypatch.setattr(transcript_data.transcript_export, "select_page", select_page)
    monkeypatch.setattr(transcript_data.transcript_export, "load", load)
    monkeypatch.setattr(transcript_data, "_visible_fn", visible_fn)
    monkeypatch.setattr(transcript_data, "_filters", filters)
    monkeypatch.setattr(transcript_data.transcript_portal, "may_see_spend", lambda user: False)

    first = asyncio.run(transcript_data.transcripts_page(request=None, cursor=None, limit=4, current_user=Row()))
    assert [i["mediaId"] for i in first["items"]] == ["m03", "m06", "m09", "m12"]
    assert first["nextCursor"] == "m12"
    second = asyncio.run(transcript_data.transcripts_page(request=None, cursor=first["nextCursor"], limit=4, current_user=Row()))
    assert [i["mediaId"] for i in second["items"]] == ["m15", "m18", "m21", "m24"]
    last = asyncio.run(transcript_data.transcripts_page(request=None, cursor=second["nextCursor"], limit=4, current_user=Row()))
    assert [i["mediaId"] for i in last["items"]] == ["m27", "m30"]
    assert last["nextCursor"] is None
    assert len(pages) == 8


def test_a_thumbnail_keeps_its_own_pixel_ceiling_and_leaves_the_global_one_alone(monkeypatch):
    from PIL import Image

    before = Image.MAX_IMAGE_PIXELS
    source = io.BytesIO()
    Image.new("RGB", (300, 300), (10, 20, 30)).save(source, format="PNG")
    monkeypatch.setattr(downloads, "THUMBNAIL_PIXELS_MAX", 300 * 300 - 1)
    with pytest.raises(downloads.ThumbnailTooLarge):
        downloads.render_thumbnail(source.getvalue(), 256)
    monkeypatch.setattr(downloads, "THUMBNAIL_PIXELS_MAX", 300 * 300)
    assert downloads.render_thumbnail(source.getvalue(), 256)
    assert before == Image.MAX_IMAGE_PIXELS


def test_a_folder_transcript_zip_reads_texts_in_batches_and_renders_off_the_event_loop(monkeypatch):
    import threading

    files: list[dict[str, Any]] = [
        {"path": f"A/Talk {n}.md", "mediaId": f"m{n}", "_fill": f"m{n}"} for n in range(250)
    ]
    files.append(
        {"path": "A/Doc.srt", "mediaId": "d1", "transcriptFile": {"format": "srt", "track": "original", "timestamps": True}}
    )
    calls: list[int] = []

    async def load_texts(ids: list[str]) -> dict[str, str]:
        calls.append(len(ids))
        return {mid: f"words of {mid}" for mid in ids}

    doc = SimpleNamespace(turns=[SimpleNamespace(end_ms=1000, english="")], english_text=None)

    async def load_doc(_mid: str) -> Any:
        return doc

    threads: list[bool] = []

    def fake_render(_doc: Any, _fmt: str, _track: str, _stamps: bool) -> bytes:
        threads.append(threading.current_thread() is threading.main_thread())
        return b"1\n00:00:00,000 --> 00:00:01,000\nhi\n"

    monkeypatch.setattr(transcript_zip, "render_bytes", fake_render)

    async def collect() -> bytes:
        return b"".join([part async for part in transcript_zip.folder_zip(files, load_doc, load_texts=load_texts)])

    data = asyncio.run(collect())
    with zipfile.ZipFile(io.BytesIO(data)) as handle:
        names = handle.namelist()
        assert len(names) == 251
        assert handle.read("A/Talk 249.md") == b"words of m249"
    assert sum(calls) == 250
    assert len(calls) <= -(-250 // transcript_zip.TEXT_WINDOW)
    assert threads == [False]


def _png_header(width: int, height: int) -> bytes:
    import struct
    import zlib

    body = b"IHDR" + struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    ihdr = struct.pack(">I", 13) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)
    end = struct.pack(">I", 0) + b"IEND" + struct.pack(">I", zlib.crc32(b"IEND") & 0xFFFFFFFF)
    return b"\x89PNG\r\n\x1a\n" + ihdr + end


def test_a_bomb_or_broken_image_is_unknown_and_never_raises() -> None:
    from app.services.data_explorer import facts

    assert facts.image_size(_png_header(60_000, 60_000)) == {}
    assert facts.image_size(b"\x89PNG\r\n\x1a\nbroken") == {}
    assert facts.image_size(b"%!PS-Adobe-3.0 EPSF-3.0\n%%BoundingBox: 0 0 10 10\n") == {}
    assert facts.image_size(_png_header(640, 480)) == {"width": 640, "height": 480}


def test_a_pdf_claiming_absurd_pages_or_broken_is_unknown_and_never_raises() -> None:
    from pypdf import PdfWriter

    from app.services.data_explorer import facts

    writer = PdfWriter()
    writer.add_blank_page(width=200, height=200)
    writer.add_blank_page(width=200, height=200)
    document = io.BytesIO()
    writer.write(document)
    forged = document.getvalue().replace(b"/Count 2", b"/Count 999999999")
    assert facts.pdf_pages(forged) == {}
    assert facts.pdf_pages(b"%PDF-1.7\nnot really a document") == {}
    assert facts.pdf_pages(document.getvalue()) == {"pages": 2}


def test_a_file_over_the_parse_ceiling_is_not_parsed(monkeypatch) -> None:
    from app.services.data_explorer import facts

    monkeypatch.setattr(facts, "PARSE_MAX_BYTES", 16)
    assert facts.image_size(_png_header(64, 48)) == {}
    assert facts.pdf_pages(b"%PDF-1.7\n" + b"0" * 64) == {}


def test_a_parse_that_hangs_is_recorded_unknown_within_the_wall_clock(monkeypatch) -> None:
    import threading
    import time

    from app.services import s3
    from app.services.data_explorer import facts

    release = threading.Event()
    remembered: list[Any] = []

    def hang(_media: Any, _path: str) -> dict[str, int]:
        release.wait(10)
        return {"pages": 3}

    async def fetched(*_args: Any, **_kwargs: Any) -> str:
        return "unused.fact"

    async def keep(media_id: str, found: Any) -> None:
        remembered.append((media_id, found))

    monkeypatch.setattr(facts, "measure_file", hang)
    monkeypatch.setattr(facts, "MEASURE_SECONDS", 0.05)
    monkeypatch.setattr(facts, "remember", keep)
    monkeypatch.setattr(s3, "download_to_temp_async", fetched)
    monkeypatch.setattr(s3, "discard_temp", lambda _path: None)
    media = SimpleNamespace(id="m-slow", mediaType="PDF", mimeType="application/pdf", objectKey="k")
    started = time.monotonic()
    try:
        assert asyncio.run(facts.measure(media)) == {}
        assert time.monotonic() - started < 5
        assert remembered == [("m-slow", {})]
        assert asyncio.run(facts.bounded_measure(media, "unused.fact")) == {}
    finally:
        release.set()
    deadline = time.monotonic() + 5
    while facts._stuck.is_set() and time.monotonic() < deadline:
        time.sleep(0.01)
    assert not facts._stuck.is_set()


def test_the_waveform_reads_only_this_portals_media_and_never_a_protocol_or_playlist() -> None:
    import os

    from app.services.data_explorer import peaks
    from app.transcription.audio import UnsafeInput

    hosts = {"media-bucket.s3.dualstack.ap-south-1.amazonaws.com"}
    for hostile in (
        "https://evil.example/talk.m3u8",
        "http://169.254.169.254/latest/meta-data/",
        "file:///etc/passwd",
        "ftp://media-bucket.s3.dualstack.ap-south-1.amazonaws.com/a.mp3",
        "http://media-bucket.s3.dualstack.ap-south-1.amazonaws.com/a.mp3",
        "https://user:pw@media-bucket.s3.dualstack.ap-south-1.amazonaws.com/a.mp3",
    ):
        with pytest.raises(UnsafeInput):
            peaks.ffmpeg_args(hostile, hosts)
    signed = "https://media-bucket.s3.dualstack.ap-south-1.amazonaws.com/media/u/a.m4a?X-Amz-Signature=x"
    args = peaks.ffmpeg_args(signed, hosts)
    assert args[args.index("-protocol_whitelist") + 1] == "https,tls,tcp"
    assert args.index("-protocol_whitelist") < args.index("-i")
    assert args[args.index("-i") + 1] == signed
    for odd in ("concat:/etc/passwd|/etc/hosts", "-filter_complex", "subfile,,start,0,end,0,,:/etc/passwd"):
        local = peaks.ffmpeg_args(odd)
        target = local[local.index("-i") + 1]
        assert os.path.isabs(target) and not target.startswith("-")
        assert local[local.index("-protocol_whitelist") + 1] == "file"
    formats = args[args.index("-format_whitelist") + 1].split(",")
    assert "hls" not in formats and "concat" not in formats and "mov" in formats
    assert args[args.index("-t") + 1] == str(peaks.MAX_SECONDS)


def test_a_refused_waveform_source_never_starts_ffmpeg(monkeypatch) -> None:
    import subprocess

    from app.services.data_explorer import peaks

    def must_not_start(*_args: Any, **_kwargs: Any) -> Any:
        raise AssertionError("ffmpeg was started for a refused source")

    monkeypatch.setattr(subprocess, "Popen", must_not_start)
    with pytest.raises(peaks.DecodeFailed):
        peaks.decode("https://evil.example/talk.m3u8", hosts={"media-bucket.s3.amazonaws.com"})


def test_the_waveform_trusts_the_configured_bucket_hosts(monkeypatch) -> None:
    from app.core.config import get_settings
    from app.services.data_explorer import peaks

    settings = get_settings()
    monkeypatch.setattr(settings, "aws_s3_bucket", "media-bucket")
    monkeypatch.setattr(settings, "aws_region", "ap-south-1")
    monkeypatch.setattr(settings, "aws_s3_endpoint", None)
    monkeypatch.setattr(settings, "aws_s3_public_base_url", "https://d1234.cloudfront.net/")
    hosts = set(peaks.media_hosts())
    assert {"media-bucket.s3.dualstack.ap-south-1.amazonaws.com", "d1234.cloudfront.net"} <= hosts
    assert not hosts & {"evil.example"}


def _route_calls(dependant: Any) -> set[Any]:
    found: set[Any] = set()
    for child in dependant.dependencies:
        if child.call is not None:
            found.add(child.call)
        found |= _route_calls(child)
    return found


def test_a_take_plays_in_place_for_anyone_who_may_read_it_and_the_rest_of_the_explorer_stays_gated() -> None:
    from app.api.routes import data_explorer
    from app.core.deps import get_current_user, require_dataset_downloader

    open_paths = {
        ("GET", "/data/media/{media_id}/preview"),
        ("GET", "/data/media/{media_id}/peaks"),
        ("POST", "/data/media/{media_id}/isolate"),
        ("GET", "/data/media/{media_id}/transcript"),
    }
    readable = {(next(iter(route.methods)), route.path): route for route in data_explorer.media_router.routes}
    assert set(readable) == open_paths
    for key, route in readable.items():
        calls = _route_calls(route.dependant)
        assert get_current_user in calls, key
        assert require_dataset_downloader not in calls, key
    assert require_dataset_downloader in {d.dependency for d in data_explorer.router.dependencies}
    gated = {(next(iter(route.methods)), route.path) for route in data_explorer.router.routes}
    assert not gated & open_paths
    assert ("GET", "/data/media/{media_id}/download") in gated


def test_a_researcher_reads_only_the_takes_the_transcript_rules_let_them_read(monkeypatch) -> None:
    from app.api.routes import data_explorer
    from app.services import transcript_portal

    rows = {"mine": Row(id="mine", removedAt=None), "theirs": Row(id="theirs", removedAt=None)}
    asked: list[Any] = []

    async def find_one(**kwargs: Any) -> Any:
        asked.append(kwargs["where"])
        wanted = kwargs["where"]["AND"][0]["id"]
        return rows.get(wanted)

    async def readable_ids(found: list[Any], viewer: Any) -> set[str]:
        return {str(r.id) for r in found if r.id == "mine"}

    async def no_scope(_user: Any) -> Any:
        raise AssertionError("a researcher never reaches the dataset scope")

    monkeypatch.setattr(data_explorer.slim, "find_one", find_one)
    monkeypatch.setattr(transcript_portal, "readable_ids", readable_ids)
    monkeypatch.setattr(data_explorer, "download_scope", no_scope)
    researcher = Row(id="u-r", role="RESEARCHER", canDownloadDataset=False)
    assert asyncio.run(data_explorer.media_for(researcher, "mine", named=False)).id == "mine"
    for refused in ("theirs", "missing"):
        with pytest.raises(Exception) as caught:
            asyncio.run(data_explorer.media_for(researcher, refused, named=False))
        assert getattr(caught.value, "status_code", None) == 404
    assert all({"removedAt": None, "apart": False} in where["AND"] for where in asked)
