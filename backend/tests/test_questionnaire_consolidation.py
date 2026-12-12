from datetime import UTC, datetime
from types import SimpleNamespace

import pytest

from app.services import questionnaire_consolidation as qc
from app.services.questionnaire_consolidation import (
    CSV_COLUMNS,
    GROUP,
    consolidated_rows,
)

ARTISAN_ID = "artisan-subject"
OTHER_ID = "artisan-other"

W2 = "qnr_2nd_craft_toolkit_workshop"
def _dt(day: int) -> datetime:
    return datetime(2026, 6, day, 9, 0, tzinfo=UTC)


class _Delegate:
    def __init__(self, rows):
        self._rows = rows

    async def find_many(self, **_kwargs):
        return list(self._rows)

    async def find_unique(self, **_kwargs):
        return self._rows[0] if self._rows else None


class _Db:
    def __init__(self, **delegates):
        for name, rows in delegates.items():
            setattr(self, name, _Delegate(rows))


def _instrument(iid, title, order):
    return SimpleNamespace(id=iid, title=title, sortOrder=order, isActive=True)


def _section_row(sid, code, title, order, questionnaire_id=W2):
    return SimpleNamespace(
        id=sid,
        code=code,
        title=title,
        sortOrder=order,
        isActive=True,
        questionnaireId=questionnaire_id,
    )


def _question(qid, section_id, order, prompt, questionnaire_id=W2):
    return SimpleNamespace(
        id=qid,
        sectionId=section_id,
        sortOrder=order,
        prompt=prompt,
        questionnaireId=questionnaire_id,
    )


def _interview(iid, title, day, questionnaire_id=W2):
    return SimpleNamespace(
        id=iid,
        title=title,
        interviewDate=None,
        recordedAt=_dt(day),
        createdAt=_dt(day),
        status="APPROVED",
        questionnaireId=questionnaire_id,
        workshop=SimpleNamespace(title="Almora workshop"),
    )


def _response(rid, iid, qid, text, notes=None, by="Field worker"):
    return SimpleNamespace(
        id=rid,
        interviewId=iid,
        questionId=qid,
        answerText=text,
        notes=notes,
        answeredBy=SimpleNamespace(name=by),
    )


def _link(iid, aid, name):
    return SimpleNamespace(interviewId=iid, artisanId=aid, artisan=SimpleNamespace(name=name))


def _media(mid, iid, filename, day, extra=None, transcript="spoken answer"):
    return SimpleNamespace(
        id=mid,
        questionnaireInterviewId=iid,
        originalFilename=filename,
        mediaType="AUDIO",
        url=f"https://example.invalid/{mid}",
        transcriptText=transcript,
        transcriptStatus="COMPLETED",
        extraMetadata=extra,
        recordedAt=_dt(day),
        createdAt=_dt(day),
    )


def _build_db():
    sections = [
        _section_row("sec-a", "A", "Origin", 1),
        _section_row("sec-b", "B", "Family", 2),
    ]
    questions = [
        _question("q1", "sec-a", 1, "How did you learn the craft?"),
        _question("q2", "sec-a", 2, "Who taught you?"),
        _question("q3", "sec-b", 1, "Does your family practise it?"),
    ]
    interviews = [_interview("iv-solo", "Vikram alone", 20), _interview("iv-group", "Group of three", 24)]
    links = [
        _link("iv-solo", ARTISAN_ID, "Subject Artisan"),
        _link("iv-group", ARTISAN_ID, "Subject Artisan"),
        _link("iv-group", OTHER_ID, "Other Artisan"),
        _link("iv-group", "artisan-third", "Third Artisan"),
    ]
    responses = [
        _response("r1", "iv-solo", "q1", "From my father, at eleven."),
        _response("r2", "iv-group", "q1", "From my uncle, after school."),
        _response("r3", "iv-group", "q2", "My uncle.", notes="hesitant"),
    ]
    media = [
        _media("m1", "iv-solo", "B_SEC_SUBJECT_000102_2006.mp3", 20),
        _media("m2", "iv-group", "clip.mp3", 24, extra={"questionId": "q3"}),
        _media("m3", "iv-group", "QUESTIONNAIRE_nosection_AUD_1.mp3", 24),
    ]
    return _Db(
        artisan=[SimpleNamespace(id=ARTISAN_ID, name="Subject Artisan", place="Almora",
                                craft=SimpleNamespace(name="Cane and Bamboo"))],
        questionnaire=[_instrument(W2, "2nd Craft Toolkit Workshop", 1)],
        questionnairesection=sections,
        questionnairequestion=questions,
        questionnaireinterview=interviews,
        questionnaireinterviewartisan=links,
        questionnaireresponse=responses,
        mediafile=media,
    )


@pytest.fixture()
def payload(monkeypatch):
    monkeypatch.setattr(qc, "db", _build_db())
    user = SimpleNamespace(id="viewer", role="MASTER_ADMIN")
    import asyncio

    return asyncio.run(qc.consolidate_for_artisan(ARTISAN_ID, user))


def _section(payload, code):
    return next(s for s in payload["sections"] if s["code"] == code)


def _question_row(payload, code, qid):
    return next(q for q in _section(payload, code)["questions"] if q["id"] == qid)


def test_answers_from_every_interview_the_artisan_belongs_to_are_present(payload):
    assert payload["summary"]["interviewCount"] == 2
    assert payload["summary"]["typedAnswerCount"] == 3


def test_same_question_answered_differently_keeps_both_and_flags_the_conflict(payload):
    q1 = _question_row(payload, "A", "q1")
    assert q1["conflict"] is True
    assert len(q1["answers"]) == 2
    assert {a["answerText"] for a in q1["answers"]} == {
        "From my father, at eleven.",
        "From my uncle, after school.",
    }
    assert payload["summary"]["conflictCount"] == 1


def test_group_sitting_answer_is_not_attributed_to_the_artisan(payload):
    group = next(a for a in _question_row(payload, "A", "q1")["answers"] if a["interviewId"] == "iv-group")
    assert group["attribution"] == GROUP
    assert group["artisanCount"] == 3
    assert group["coParticipants"] == ["Other Artisan", "Third Artisan"]


def test_clip_naming_nothing_is_listed_as_unfiled_rather_than_dropped(payload):
    assert [r["mediaId"] for r in payload["unfiled"]] == ["m3"]
    assert payload["summary"]["unfiledRecordingCount"] == 1


def test_csv_row_width_matches_the_header(payload):
    rows = consolidated_rows(payload)
    assert rows
    assert all(len(row) == len(CSV_COLUMNS) for row in rows)


def test_payload_carries_no_identity_numbers(payload):
    import json

    blob = json.dumps(payload).lower()
    assert "aadhaar" not in blob
    assert "pehchan" not in blob
