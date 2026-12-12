from __future__ import annotations

import asyncio
import io
import os
import re
import tempfile
import tracemalloc
import warnings
import zipfile
from pathlib import Path
from typing import Any

import pytest

from app.services.datareport import build, contract, writer
from app.services.datareport.contract import ROW_KIND, Column, Link, Sheet
from tests import report_fixtures as rf

openpyxl = pytest.importorskip("openpyxl")


def _render(options: contract.ReportOptions | None = None, **kw: Any) -> tuple[bytes, contract.ReportContext]:
    ctx = rf.context(options, **kw)
    payload = asyncio.run(build.render(ctx))
    return payload, ctx


def _book(payload: bytes) -> Any:
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")
        return openpyxl.load_workbook(io.BytesIO(payload))


def _rows(ws: Any) -> list[list[Any]]:
    return [list(r) for r in ws.iter_rows(values_only=True)]


def _header(ws: Any) -> list[str]:
    return [c for c in _rows(ws)[writer.TOP] if c is not None]


def test_the_workbook_is_valid_and_round_trips() -> None:
    payload, _ctx = _render()
    found = rf.validate(payload)
    assert found["tables"]
    book = _book(payload)
    assert book.sheetnames[0] == "Overview"
    assert book.sheetnames[-1] == "Data dictionary"
    for name in ("Workshops", "Artisans", "Transcripts", "Media"):
        assert name in book.sheetnames
    for ws in book.worksheets:
        for table in ws.tables.values():
            first, _ = table.ref.split(":")
            row = ws[first][0].row if hasattr(ws[first], "__iter__") else ws[first].row
            header = [c.value for c in ws[row]][: len(table.tableColumns)]
            start = openpyxl.utils.column_index_from_string("".join(ch for ch in first if ch.isalpha())) - 1
            header = [c.value for c in ws[row]][start : start + len(table.tableColumns)]
            assert header == [col.name for col in table.tableColumns], (ws.title, table.name)


def test_cells_that_look_like_formulas_or_hold_control_characters_stay_text() -> None:
    payload, _ctx = _render()
    ws = _book(payload)["Transcripts"]
    texts = [c for r in _rows(ws) for c in r if isinstance(c, str)]
    assert any("=SUM(A1)" in t for t in texts)
    assert not any("\x07" in t for t in texts)
    with zipfile.ZipFile(io.BytesIO(payload)) as z:
        sheets = [z.read(n).decode() for n in z.namelist() if n.startswith("xl/worksheets/sheet")]
    assert not any("SUM(A1)" in s for s in sheets if "<f>" in s and "SUM(A1)" in s.split("<f>", 1)[1][:20])


def test_a_consent_refused_recording_shows_no_words() -> None:
    ctx = rf.context()
    for m in ctx.material["records"]["media"]:
        if m.id == "m0":
            m.transcriptWithheld = True
    payload = asyncio.run(build.render(ctx))
    ws = _book(payload)["Transcripts"]
    header = _header(ws)
    mine = [r for r in _rows(ws)[writer.TOP + 1 :] if r[0] == "talk-0.m4a"]
    assert mine and all(not r[header.index("Text")] for r in mine)
    assert all(str(r[header.index("Status")]).startswith("Withheld") for r in mine)


def test_a_required_column_is_never_queried_for_null() -> None:
    from app.services.datareport import schema, tables

    asked: list[tuple[str, str]] = []

    class Strict(rf.FakeDelegate):
        def __init__(self, model: str) -> None:
            super().__init__()
            self.model = model

        async def find_many(self, where: Any = None, take: int | None = None, **kw: Any) -> list[Any]:
            for name, cond in (where or {}).items():
                if cond is None:
                    asked.append((self.model, name))
            return await super().find_many(where, take, **kw)

    class StrictDB(rf.FakeDB):
        def __getattr__(self, name: str) -> Any:
            if name.startswith("_"):
                raise AttributeError(name)
            return self._tables.setdefault(name, Strict(name))

    for which in ("designer", "fieldRepository"):
        asked.clear()
        ctx = rf.context(db=StrictDB(raw=rf.turns_raw))
        ctx.portal = which
        asyncio.run(tables.load_store(ctx, ctx.shared["db"]))
        models = {m.lower(): m for m in schema.load(which)}
        for delegate, name in asked:
            field = schema.load(which)[models[delegate]].field(name)
            assert field is not None and field.optional, (which, delegate, name)


def test_secrets_never_reach_the_workbook() -> None:
    payload, _ctx = _render()
    with zipfile.ZipFile(io.BytesIO(payload)) as z:
        text = " ".join(z.read(n).decode("utf-8", "ignore") for n in z.namelist() if n.endswith(".xml"))
    words = set(re.findall(r"<t[^>]*>([^<]*)</t>", text))
    assert "Aadhaar last" not in text
    assert "secret" not in words and "1234" not in words


def _plain_context() -> contract.ReportContext:
    return rf.context()


def _write_rows(path: str, count: int) -> None:
    ctx = _plain_context()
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


def test_a_hundred_thousand_rows_stay_within_memory() -> None:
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


def test_sheet_titles_are_valid_and_unique() -> None:
    used: set[str] = set()
    names = [writer.sheet_title(n, used) for n in ("A/B: c?", "History", "x" * 40, "x" * 40, "'quoted'")]
    assert all(0 < len(n) <= 31 for n in names)
    assert len({n.lower() for n in names}) == len(names)
    assert "history" not in {n.lower() for n in names}
    assert not any(set(n) & set("[]:*?/\\") for n in names)


def _production_shaped(path: str = "") -> contract.ReportContext:
    from datetime import UTC, datetime
    from types import SimpleNamespace as N

    now = datetime(2026, 11, 5, 10, 30, tzinfo=UTC)
    statuses = ("APPROVED", "PENDING", "NEEDS_REVISION", "REJECTED")
    ctx = rf.context(contract.ReportOptions(extras={"everything": True}))
    records = ctx.material["records"]
    for i, artisan in enumerate(records["artisans"]):
        artisan.status = statuses[i % len(statuses)]
    records["workshops"].append(N(id="w2", title="Sanganer dabu", status="REJECTED", createdAt=now, createdById="u1", locationId=None, place="Sanganer"))
    records["products"] = [N(id=f"p{i}", productName=f"Indigo stole {i}", artisanId=f"a{i}", workshopId="w1", status=statuses[i], createdAt=now, createdById="u1", locationId=None) for i in range(3)]
    records["processes"] = [N(id="pr1", name="Dabu resist", productId="p0", status="PENDING", createdAt=now, createdById="u1")]
    records["tools"] = [N(id=f"t{i}", toolkitName=f"Block {i}", artisanId=f"a{i}", status=statuses[i + 1], createdAt=now, createdById="u1", locationId=None) for i in range(2)]
    records["interviews"] = [N(id=f"i{i}", title=f"Sitting {i}", workshopId="w1", status=statuses[i], createdAt=now, createdById="u1", locationId=None, questionnaireId="q1") for i in range(2)]
    records["media"][1].linkedRecordType = "product"
    records["media"][1].linkedRecordId = "p0"
    records["media"][3].questionnaireInterviewId = "i0"
    ctx.path = path
    ctx.shared["db"] = rf.FakeDB(
        {
            "ProcessStep": [N(id="s1", processId="pr1", sortOrder=1, name="Mud paste", createdAt=now)],
            "WorkshopArtisan": [N(workshopId="w1", artisanId=f"a{i}", createdAt=now) for i in range(3)],
            "QuestionnaireInterviewArtisan": [N(interviewId="i0", artisanId="a0", createdAt=now, sortOrder=0), N(interviewId="i1", artisanId="a1", createdAt=now, sortOrder=0)],
            "Questionnaire": [N(id="q1", title="Craft questionnaire", createdAt=now), N(id="q2", title="Unused questionnaire", createdAt=now)],
            "QuestionnaireQuestion": [N(id="qq1", questionnaireId="q1", prompt="Which dye do you use?", sectionCode="A", isActive=True, lineageId="qq1", createdAt=now)],
            "QuestionnaireResponse": [N(id="r1", interviewId="i0", questionId="qq1", answerText="Indigo", createdAt=now, updatedAt=now, answeredById="u1")],
            "QuestionnaireRecording": [N(id="rec1", mediaFileId="m0", capturedAt=now, createdAt=now, recordedById="u1", removedAt=None), N(id="rec2", mediaFileId="m2", capturedAt=now, createdAt=now, recordedById="u1", removedAt=None)],
            "QuestionnaireRecordingTarget": [N(recordingId="rec1", targetKey="Q:qq1", questionLineageId="qq1", sectionId=None)],
            "QuestionnaireRecordingSubject": [N(recordingId="rec1", artisanId="a0")],
        },
        raw=rf.turns_raw,
    )
    return ctx


def test_every_questionnaire_is_in_a_dataset_root_report_for_someone_who_sees_everything() -> None:
    root = _production_shaped("")
    asyncio.run(build.render(root))
    assert {q.id for q in root.shared["store"].rows["Questionnaire"]} == {"q1", "q2"}
    folder = _production_shaped("by-workshop/w1")
    asyncio.run(build.render(folder))
    assert {q.id for q in folder.shared["store"].rows["Questionnaire"]} == {"q1"}
    narrow = _production_shaped("")
    narrow.scope.records = {"createdById": "u1"}
    asyncio.run(build.render(narrow))
    assert {q.id for q in narrow.shared["store"].rows["Questionnaire"]} == {"q1"}
