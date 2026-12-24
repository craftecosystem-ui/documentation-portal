from __future__ import annotations

import asyncio
import io
import os
import re
import shutil
import subprocess
import tempfile
import time
import tracemalloc
import warnings
import zipfile
from dataclasses import replace
from pathlib import Path
from typing import Any

import pytest

from app.services.datareport import build, contract, writer
from app.services.datareport.contract import ROW_KIND, Column, Link, Sheet
from tests import report_fixtures as rf

openpyxl = pytest.importorskip("openpyxl")

HEADER_ROW = writer.TOP + 1
RECORD_SHEETS = ("Workshops", "Artisans", "Products", "Processes", "Tools", "Questionnaire sittings", "Media", "Transcripts", "Answers", "Design workshops")
PROVENANCE_LABELS = ("Created on", "Updated on", "Created by", "Updated by", "Deleted on", "Deleted by", "More details", "Field provenance", "Checksum", "SHA-256 checksum", "Uploaded by", "Reviewed by", "Edited by", "Edited on", "Translation model", "Revision", "Version ID")
V014_TURN_ROWS = 19716
V014_EVERYTHING_ROWS = 33772


def parts_of(payload: bytes) -> dict[str, str]:
    with zipfile.ZipFile(io.BytesIO(payload)) as z:
        return {n: z.read(n).decode("utf-8") for n in z.namelist() if n.endswith((".xml", ".rels"))}


def sheet_parts(payload: bytes) -> dict[str, str]:
    parts = parts_of(payload)
    book = parts["xl/workbook.xml"]
    rels = parts["xl/_rels/workbook.xml.rels"]
    targets = {m.group(1): m.group(2) for m in re.finditer(r'Id="([^"]+)" [^>]*?Target="([^"]+)"', rels)}
    targets.update({m.group(2): m.group(1) for m in re.finditer(r'Target="([^"]+)" [^>]*?Id="([^"]+)"', rels)})
    out = {}
    for m in re.finditer(r'<sheet name="([^"]+)" sheetId="\d+"(?: state="hidden")? r:id="([^"]+)"', book):
        target = targets[m.group(2)].lstrip("/").removeprefix("xl/")
        out[m.group(1).replace("&amp;", "&").replace("&apos;", "'")] = parts[f"xl/{target}"]
    return out


def xml_bytes(payload: bytes) -> int:
    with zipfile.ZipFile(io.BytesIO(payload)) as z:
        return sum(i.file_size for i in z.infolist())


def budget_report(payload: bytes) -> dict[str, Any]:
    sheets = sheet_parts(payload)
    links = {name: xml.count("<hyperlink ") for name, xml in sheets.items()}
    formulas: list[tuple[str, str]] = []
    for name, xml in sheets.items():
        for m in re.finditer(r'<c r="([A-Z]+\d+)"[^>]*><f>(.*?)</f>', xml):
            formulas.append((name, m.group(2)))
    return {"links": links, "total": sum(links.values()), "formulas": formulas, "xml": xml_bytes(payload)}


def assert_budgets(payload: bytes) -> dict[str, Any]:
    found = budget_report(payload)
    for name, count in found["links"].items():
        assert count <= writer.LINKS_PER_SHEET, (name, count)
    assert found["total"] <= writer.LINKS_PER_BOOK, found["total"]
    for name, formula in found["formulas"]:
        assert formula.startswith("SUBTOTAL("), (name, formula)
    assert "HYPERLINK(" not in "".join(sheet_parts(payload).values())
    return found


def wrapped_styles(payload: bytes) -> set[int]:
    styles = parts_of(payload)["xl/styles.xml"]
    xfs = re.search(r"<cellXfs[^>]*>(.*?)</cellXfs>", styles, re.DOTALL)
    assert xfs
    out = set()
    for index, xf in enumerate(re.findall(r"<xf [^>]*?(?:/>|>.*?</xf>)", xfs.group(1), re.DOTALL)):
        if 'wrapText="1"' in xf:
            out.add(index)
    return out


def _row_number(attrs: str) -> int:
    found = re.search(r'\br="(\d+)"', attrs)
    assert found
    return int(found.group(1))


def assert_contract(payload: bytes) -> dict[str, Any]:
    assert payload[:4] == b"PK\x03\x04"
    assert rf.string_problems(payload) == []
    sheets = sheet_parts(payload)
    wrapped = wrapped_styles(payload)
    report: dict[str, Any] = {"sheets": {}, "tables": 0}
    sst = parts_of(payload).get("xl/sharedStrings.xml", "")
    for si in re.findall(r"<si>(.*?)</si>", sst, re.DOTALL):
        text = "".join(re.findall(r"<t[^>]*>(.*?)</t>", si, re.DOTALL))
        text = text.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        assert len(text) <= writer.CELL_LIMIT, (len(text), text[:80])
    for name, xml in sheets.items():
        tables = xml.count("<tablePart ")
        assert tables >= 1, f"{name} is not an Excel Table"
        report["tables"] += tables
        if name == "Overview":
            continue
        header = 4 if name in ("Data dictionary", "Chart data") else HEADER_ROW
        rows = re.findall(r"<row ([^>]*?)/?>", xml)
        for attrs in rows:
            r = _row_number(attrs)
            if r > header:
                assert 'customHeight="1"' in attrs and 'ht="' in attrs, f"{name} row {r} has no fixed height"
        sheet_format = re.search(r"<sheetFormatPr ([^>]*)/>", xml)
        assert sheet_format and 'customHeight="1"' in sheet_format.group(1), name
        for row in re.finditer(r'<row r="(\d+)"[^>]*>(.*?)</row>', xml, re.DOTALL):
            if int(row.group(1)) <= header:
                continue
            for style in re.findall(r'<c r="[A-Z]+\d+" s="(\d+)"', row.group(2)):
                assert int(style) not in wrapped, f"{name} row {row.group(1)} wraps"
        assert "<f>HYPERLINK" not in xml
        report["sheets"][name] = len(rows)
    assert report["tables"] >= len(sheets)
    assert "Provenance" in sheets
    return report


def assert_tables_cover_every_row(book: Any) -> None:
    for ws in book.worksheets:
        assert ws.tables, f"{ws.title} has no table"
        if ws.title == "Overview":
            continue
        last = max(int(re.sub(r"[A-Z]", "", t.ref.split(":")[1])) for t in ws.tables.values())
        assert last >= ws.max_row, (ws.title, last, ws.max_row)
        if ws.title not in ("Data dictionary", "Chart data"):
            first = min(int(re.sub(r"[A-Z]", "", t.ref.split(":")[0])) for t in ws.tables.values())
            assert first == HEADER_ROW, (ws.title, first)
        for table in ws.tables.values():
            assert table.tableStyleInfo is not None and table.tableStyleInfo.showRowStripes, (ws.title, table.name)
        if ws.title != "Chart data":
            assert ws.freeze_panes, ws.title


def assert_record_sheets_hold_no_provenance(book: Any) -> None:
    for name in RECORD_SHEETS:
        if name not in book.sheetnames:
            continue
        ws = book[name]
        header = _header(ws)
        bad = [h for h in header if h in PROVENANCE_LABELS]
        assert bad == [], (name, bad)
        ids = [h for h in header if h and (h.endswith(" ID") or h == "Record ID")]
        assert len(ids) <= 1, (name, ids)
        for dim in ws.column_dimensions.values():
            assert not dim.hidden, (name, dim.min, dim.max)
            assert not dim.outline_level, (name, dim.min, dim.max)
            if dim.width:
                assert dim.width <= writer.WIDTH_MAX + 1, (name, dim.min, dim.width)
    provenance = book["Provenance"]
    assert _header(provenance) == ["Sheet", "Record ID", "Field", "Value"]
    assert provenance.tables


def _book(payload: bytes, **kw: Any) -> Any:
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")
        return openpyxl.load_workbook(io.BytesIO(payload), **kw)


def _render(options: contract.ReportOptions | None = None, **kw: Any) -> build.Parts:
    ctx = rf.context(options, **kw)
    return asyncio.run(build.render_parts(ctx))


def _rows(ws: Any) -> list[list[Any]]:
    return [list(r) for r in ws.iter_rows(values_only=True)]


def _header(ws: Any) -> list[str]:
    return list(_rows(ws)[writer.TOP])


def test_the_default_report_keeps_every_budget_and_the_workbook_contract() -> None:
    parts = _render(contract.ReportOptions(extras={"everything": True}))
    found = assert_budgets(parts.main)
    assert found["xml"] < writer.XML_BUDGET
    assert_contract(parts.main)
    book = _book(parts.main)
    assert_tables_cover_every_row(book)
    assert_record_sheets_hold_no_provenance(book)


def _write(sheets: list[Sheet]) -> bytes:
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, "links.xlsx")
        book = writer.ReportWriter(path, rf.context())
        for sheet in sheets:
            state = book.begin(sheet, bundle_url=None)
            state.write_rows(list(sheet.rows))
            book.end(state)
        book.write_provenance()
        book.write_cover(everything_url=None, everything_files=0, everything_bytes=0, kpis=[], charts=[])
        book.write_dictionary()
        writer.close(book)
        return Path(path).read_bytes()


def test_data_rows_carry_no_formulas() -> None:
    parts = _render(contract.ReportOptions(extras={"everything": True}))
    found = budget_report(parts.main)
    book = _book(parts.main)
    for name, ws in [(n, book[n]) for n in book.sheetnames]:
        for row in ws.iter_rows(min_row=HEADER_ROW + 1):
            for cell in row:
                if isinstance(cell.value, str) and cell.value.startswith("="):
                    assert ws.cell(row=cell.row, column=1).value == "Total", (name, cell.coordinate, cell.value)
    assert all(f.startswith("SUBTOTAL(") for _n, f in found["formulas"])


def _link_sheet(rows: int) -> Sheet:
    columns = [Column("name", "Name", "text"), Column("open", "Open", "link"), Column("id", "ID", "id")]
    data = [{"name": f"Row {i}", "open": Link("Open", f"https://portal.example.org/data/go/open/artisan/a{i}"), "id": f"a{i}"} for i in range(rows)]
    return Sheet("many", "Many links", columns, data, count=rows)


def test_the_workbook_link_cap_holds_across_sheets() -> None:
    sheets = [replace(_link_sheet(4000), key=f"many{i}", name=f"Many {i}") for i in range(6)]
    payload = _write(sheets)
    found = assert_budgets(payload)
    assert found["total"] <= writer.LINKS_PER_BOOK
    book = _book(payload)
    texted = [name for name in book.sheetnames if name.startswith("Many") and "Open (web address)" in _header(book[name])]
    assert texted and "Many 0" not in texted


def _soffice() -> str | None:
    return shutil.which("soffice") or shutil.which("libreoffice")


def _convert(binary: str, source: str, tmp: str) -> float:
    started = time.monotonic()
    result = subprocess.run(
        [binary, "--headless", "--norestore", f"-env:UserInstallation=file://{tmp}/profile", "--convert-to", "csv", "--outdir", tmp, source],
        capture_output=True,
        text=True,
        timeout=600,
        check=False,
    )
    assert result.returncode == 0, result.stderr
    assert Path(source).with_suffix(".csv").is_file(), result.stdout + result.stderr
    return time.monotonic() - started


def test_libreoffice_and_openpyxl_open_the_workbook_without_repair() -> None:
    parts = _render(contract.ReportOptions(extras={"everything": True}))
    rf.validate(parts.main)
    with warnings.catch_warnings(record=True) as caught:
        warnings.simplefilter("always")
        openpyxl.load_workbook(io.BytesIO(parts.main), rich_text=True)
    assert [str(w.message) for w in caught if "extension" not in str(w.message).lower()] == []
    binary = _soffice()
    if binary is None:
        if os.environ.get("REQUIRE_LIBREOFFICE") == "1":
            pytest.fail("LibreOffice is required on CI but soffice is not on PATH")
        pytest.skip("LibreOffice is not installed here")
    with tempfile.TemporaryDirectory() as tmp:
        source = os.path.join(tmp, "book.xlsx")
        Path(source).write_bytes(parts.main)
        _convert(binary, source, tmp)


PRODUCTION = os.environ.get("REPORT_PRODUCTION") == "1"
LOAD_SECONDS = float(os.environ.get("REPORT_LOAD_SECONDS") or 45)
SCROLL_SECONDS = float(os.environ.get("REPORT_SCROLL_SECONDS") or 20)
CONVERT_SECONDS = float(os.environ.get("REPORT_CONVERT_SECONDS") or 90)
BUILD_SECONDS = float(os.environ.get("REPORT_BUILD_SECONDS") or 240)


@pytest.mark.skipif(not PRODUCTION, reason="the production-sized budget runs in its own CI job (REPORT_PRODUCTION=1)")
def test_a_production_sized_report_keeps_every_budget_and_opens_fast() -> None:
    from openpyxl.cell.rich_text import CellRichText, TextBlock

    ctx = rf.production_context()
    started = time.monotonic()
    parts = asyncio.run(build.render_parts(ctx))
    built_in = time.monotonic() - started
    out = Path(os.environ.get("REPORT_OUT") or tempfile.mkdtemp())
    out.mkdir(parents=True, exist_ok=True)
    (out / "after-main.xlsx").write_bytes(parts.main)
    assert not hasattr(parts, "companion")
    found = assert_budgets(parts.main)
    assert found["xml"] < writer.XML_BUDGET, found["xml"]
    contract_report = assert_contract(parts.main)
    started = time.monotonic()
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")
        book = openpyxl.load_workbook(io.BytesIO(parts.main))
    loaded = time.monotonic() - started
    assert_tables_cover_every_row(book)
    assert_record_sheets_hold_no_provenance(book)
    rows = {name: book[name].max_row for name in book.sheetnames}
    transcripts = book["Transcripts"]
    header = _header(transcripts)
    kinds = [r[header.index("Row")] for r in transcripts.iter_rows(min_row=HEADER_ROW + 1, values_only=True)]
    segments = sum(len(rf.production_turns(f"v-m{i}", 49)) for i in range(420))
    assert segments >= 20000
    assert kinds.count("Original") == segments and kinds.count("English translation") == segments
    assert kinds.count("Original") + kinds.count("English translation") >= V014_TURN_ROWS
    everything = rows["Everything"] - HEADER_ROW
    assert everything >= 34000 and everything >= V014_EVERYTHING_ROWS, everything
    started = time.monotonic()
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")
        lazy = openpyxl.load_workbook(io.BytesIO(parts.main), read_only=True)
        last = None
        for row in lazy["Transcripts"].iter_rows(values_only=True):
            last = row
        lazy.close()
    scrolled = time.monotonic() - started
    assert last is not None and last[0]
    rich = _book(parts.main, rich_text=True)["Transcripts"]
    text_col, row_col, speaker_col = header.index("Text") + 1, header.index("Row") + 1, header.index("Speaker") + 1
    checked = 0
    for r in range(HEADER_ROW + 1, min(rich.max_row, HEADER_ROW + 3000) + 1):
        if rich.cell(row=r, column=row_col).value in ("Original", "English translation"):
            value = rich.cell(row=r, column=text_col).value
            assert isinstance(value, CellRichText), r
            assert isinstance(value[0], TextBlock) and value[0].font.b and value[0].text == rich.cell(row=r, column=speaker_col).value, r
            checked += 1
    assert checked > 1000
    long_links = sum(1 for r in rich.iter_rows(min_row=HEADER_ROW + 1, min_col=text_col, max_col=text_col) for c in r if c.hyperlink is not None)
    assert long_links >= 420
    print(f"main: xml {found['xml'] / 1e6:.1f} MB, links {found['total']}, tables {contract_report['tables']} for {len(book.sheetnames)} sheets, formulas {len(found['formulas'])}")
    print(f"rows: Transcripts {rows['Transcripts']}, Everything {rows['Everything']}, Provenance {rows['Provenance']}")
    print(f"build {built_in:.1f}s, openpyxl load {loaded:.1f}s, Transcripts read to the last row {scrolled:.1f}s")
    assert built_in < BUILD_SECONDS, built_in
    assert loaded < LOAD_SECONDS, loaded
    assert scrolled < SCROLL_SECONDS, scrolled
    binary = _soffice()
    if binary is None:
        if os.environ.get("REQUIRE_LIBREOFFICE") == "1":
            pytest.fail("LibreOffice is required on CI but soffice is not on PATH")
        pytest.skip("LibreOffice is not installed here")
    with tempfile.TemporaryDirectory() as tmp:
        source = os.path.join(tmp, "main.xlsx")
        shutil.copy(out / "after-main.xlsx", source)
        seconds = _convert(binary, source, tmp)
        print(f"main: soffice --convert-to csv {seconds:.1f}s")
        assert seconds < CONVERT_SECONDS, seconds


def _write_rows(path: str, count: int) -> None:
    ctx = rf.context()
    book = writer.ReportWriter(path, ctx)
    columns = [
        Column("file", "File", "link"),
        Column("row", "Row", "text"),
        Column("start", "Start", "duration_ms", total="sum"),
        Column("text", "Text", "longtext"),
        Column("status", "Status", "status"),
        Column("size", "Size", "bytes", total="sum"),
        Column("when", "When", "datetime"),
        Column("id", "ID", "id", hidden=True),
    ]
    sheet = Sheet("big", "Big", columns, [], row_pairs=True, databar_columns=["size"])
    state = book.begin(sheet, bundle_url=None)
    batch: list[dict[str, Any]] = []
    from datetime import UTC, datetime

    moment = datetime(2026, 11, 5, tzinfo=UTC)
    for i in range(count):
        batch.append(
            {
                ROW_KIND: "original" if i % 2 == 0 else "translation",
                "file": Link(f"talk-{i}.m4a", f"https://portal.example.org/data?preview=m{i}"),
                "row": "Original" if i % 2 == 0 else "English translation",
                "start": i * 1000,
                "text": f"line {i} नील का रंग " * 3,
                "status": "Translated" if i % 3 else "Translating 40%",
                "size": i * 10,
                "when": moment,
                "id": f"id{i}",
            }
        )
        if len(batch) >= 5000:
            state.write_rows(batch)
            batch = []
    state.write_rows(batch)
    book.end(state)
    book.write_cover(everything_url=None, everything_files=0, everything_bytes=0, kpis=[("Rows", f"{count:,}", "")], charts=[])
    book.write_dictionary()
    writer.close(book)


@pytest.mark.skipif(not PRODUCTION, reason="the production-sized budget runs in its own CI job (REPORT_PRODUCTION=1)")
def test_a_production_sized_sheet_of_a_hundred_thousand_rows_stays_within_memory() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, "big.xlsx")
        tracemalloc.start()
        _write_rows(path, 100_000)
        _current, peak = tracemalloc.get_traced_memory()
        tracemalloc.stop()
        assert peak < 160 * 1024 * 1024, f"peak {peak / 1e6:.0f} MB"
        payload = Path(path).read_bytes()
    found = rf.validate(payload)
    assert any(t[1].endswith(str(100_000 + writer.TOP + 2)) for t in found["tables"])
    with zipfile.ZipFile(io.BytesIO(payload)) as z:
        big = max((z.read(n).decode() for n in z.namelist() if n.startswith("xl/worksheets/sheet")), key=len)
    assert big.count('customHeight="1"') >= 100_000
    assert big.count("<hyperlink ") <= writer.LINKS_PER_SHEET
    assert "HYPERLINK(" not in big
