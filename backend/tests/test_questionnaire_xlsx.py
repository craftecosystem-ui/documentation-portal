import re
import xml.etree.ElementTree as ET
import zipfile
from io import BytesIO

import pytest
from openpyxl import Workbook

from app.services.questionnaire_xlsx import (
    MAX_PROMPT_CHARS,
    QuestionnaireXlsxError,
    build_pro_forma,
    build_question_set_workbook,
    build_questionnaire_workbook,
    parse_questionnaire_workbook,
)

MAIN = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"
_ILLEGAL = re.compile(
    "[\x00-\x08\x0b\x0c\x0e-\x1f"
    f"{chr(0xD800)}-{chr(0xDFFF)}"
    f"{chr(0xFDD0)}-{chr(0xFDEF)}"
    + "".join(chr(p * 0x10000 + o) for p in range(17) for o in (0xFFFE, 0xFFFF))
    + "]"
)
_CHAR_REF = re.compile(r"&#(\d+);")

DIRTY = "Bell\x07 null\x00 vtab\x0b half-emoji \ud83d noncharacter ￾﷐\U0001FFFE end"

LONG_PROMPT = "तानाबाना बुनाई की प्रक्रिया बहुत पुरानी है। " * 900

ANSWER_SENTINEL = "SENTINEL-ANSWER-DO-NOT-EXPORT-22-years"
RESPONDENT_SENTINEL = "SENTINEL-RESPONDENT-Ramesh-Devi"


def _sections(*, with_answers: bool = False) -> list[dict]:
    answers = {RESPONDENT_SENTINEL: ANSWER_SENTINEL} if with_answers else {}
    return [
        {
            "code": "A",
            "title": "Weaver's tools [2024]",
            "questions": [
                {
                    "id": "q-tools-1",
                    "prompt": "How long have you practised this craft?",
                    "helpText": "=Count from the first year they worked unsupervised.",
                    "isRequired": True,
                    "answers": dict(answers),
                    "answerNotes": {},
                },
                {
                    "id": "q-tools-2",
                    "prompt": DIRTY,
                    "helpText": "चरखा / spinning wheel 🧵",
                    "isRequired": False,
                    "answers": {},
                    "answerNotes": dict(answers) if with_answers else {},
                },
            ],
        },
        {
            "code": "B",
            "title": "Materials",
            "questions": [
                {
                    "id": "q-mat-1",
                    "prompt": LONG_PROMPT,
                    "helpText": None,
                    "isRequired": False,
                    "answers": {},
                    "answerNotes": {},
                },
                {
                    "id": "q-mat-2",
                    "prompt": "#REF!",
                    "helpText": "==== read this ====",
                    "isRequired": True,
                    "answers": {},
                    "answerNotes": {},
                },
            ],
        },
        {"code": "C", "title": "Selling", "questions": []},
    ]


def _instrument(**kwargs) -> bytes:
    payload = {
        "title": "Craft toolkit questionnaire 🧵",
        "description": DIRTY,
        "questionnaire_id": "qnr-1",
        "version": 3,
        "sections": _sections(),
        "entry_labels": [],
    }
    payload.update(kwargs)
    return build_questionnaire_workbook(**payload)


def _question_set(**kwargs) -> bytes:
    payload = {
        "title": "Craft toolkit questionnaire 🧵",
        "description": "A description",
        "sections": _sections(),
        "source_title": "2nd Craft Toolkit Workshop",
        "exported_on": "2026-09-13",
    }
    payload.update(kwargs)
    return build_question_set_workbook(**payload)


@pytest.fixture(scope="module")
def workbooks() -> dict[str, bytes]:
    return {
        "pro-forma": build_pro_forma(),
        "instrument": _instrument(),
        "question set": _question_set(),
    }


def _parts(data: bytes) -> dict[str, bytes]:
    with zipfile.ZipFile(BytesIO(data)) as archive:
        return {name: archive.read(name) for name in archive.namelist()}


def test_no_illegal_codepoint_reaches_the_xml(workbooks):
    for label, data in workbooks.items():
        for name, blob in _parts(data).items():
            text = blob.decode("utf-8", "surrogatepass")
            assert not _ILLEGAL.search(text), f"{label}: illegal codepoint in {name}"
            for ref in _CHAR_REF.findall(text):
                assert not _ILLEGAL.match(chr(int(ref))), f"{label}: &#{ref}; in {name}"


def test_no_text_cell_was_written_as_a_formula(workbooks):
    for label, data in workbooks.items():
        for name, blob in _parts(data).items():
            if not name.startswith("xl/worksheets/"):
                continue
            root = ET.fromstring(blob)
            assert not list(root.iter(f"{MAIN}f")), f"{label}: a formula cell in {name}"


def test_generate_then_parse_is_an_identity():
    parsed = parse_questionnaire_workbook(_instrument())
    assert parsed.questionnaireId == "qnr-1"
    assert [section.code for section in parsed.sections] == ["A", "B", "C"]
    prompts = [q.prompt for section in parsed.sections for q in section.questions]
    assert "How long have you practised this craft?" in prompts
    assert [
        q.questionId for section in parsed.sections for q in section.questions
    ] == ["q-tools-1", "q-tools-2", "q-mat-1"]
    required = [q.isRequired for section in parsed.sections for q in section.questions]
    assert required == [True, False, False]
    assert all(len(p) <= MAX_PROMPT_CHARS for p in prompts)


def _typed_workbook(rows: list[list], header: list[str], *, title_block: int = 0) -> bytes:
    wb = Workbook()
    sheet = wb.active
    sheet.title = "Sheet1"
    for index in range(title_block):
        sheet.cell(row=index + 1, column=1, value=f"Craft toolkit — draft {index}")
    for column, label in enumerate(header, start=1):
        sheet.cell(row=title_block + 1, column=column, value=label)
    for offset, row in enumerate(rows, start=title_block + 2):
        for column, value in enumerate(row, start=1):
            if value is not None:
                sheet.cell(row=offset, column=column, value=value)
    buffer = BytesIO()
    wb.save(buffer)
    return buffer.getvalue()


def test_a_row_with_an_unreadable_question_is_reported_rather_than_dropped():
    parsed = parse_questionnaire_workbook(
        _typed_workbook(
            header=["Section Title", "Question ID", "Question", "Help text", "Required"],
            rows=[
                ["About", "q-1", "How long have you practised this craft?", "", "Yes"],
                [None, None, None, None, None],
                [None, "q-2", "#REF!", "Ask before the loom is warped.", "Yes"],
            ],
        )
    )
    assert [q.questionId for q in parsed.sections[0].questions] == ["q-1"]
    problems = [p for p in parsed.problems if "no readable question" in p.reason]
    assert len(problems) == 1, [p.reason for p in parsed.problems]
    assert problems[0].row == 4
    assert problems[0].severity == "error"
    assert "q-2" in (problems[0].value or "")


def test_a_workbook_with_no_question_column_raises_QuestionnaireXlsxError():
    with pytest.raises(QuestionnaireXlsxError) as excinfo:
        parse_questionnaire_workbook(
            _typed_workbook(header=["Name", "Notes"], rows=[["Ramesh", "a note"]])
        )
    assert "Question" in str(excinfo.value)


def _grep_whole_zip(data: bytes, needle: str) -> list[str]:
    encoded = needle.encode("utf-8")
    with zipfile.ZipFile(BytesIO(data)) as archive:
        return [name for name in archive.namelist() if encoded in archive.read(name)]


def test_the_question_set_carries_no_answer_anywhere_in_the_zip():
    data = build_question_set_workbook(
        title="Craft toolkit questionnaire",
        description="A description",
        sections=_sections(with_answers=True),
        source_title="2nd Craft Toolkit Workshop",
        exported_on="2026-09-13",
    )
    assert _grep_whole_zip(data, ANSWER_SENTINEL) == []
    assert _grep_whole_zip(data, RESPONDENT_SENTINEL) == []


def test_the_instrument_workbook_carries_no_answer_anywhere_in_the_zip():
    data = _instrument(sections=_sections(with_answers=True), entry_labels=[])
    assert _grep_whole_zip(data, ANSWER_SENTINEL) == []
    assert _grep_whole_zip(data, RESPONDENT_SENTINEL) == []
