from __future__ import annotations

import json
import pathlib
from datetime import datetime
from types import SimpleNamespace
from typing import Any

import pytest
from pydantic import ValidationError

from app.api.routes import artisans as artisan_routes
from app.api.routes import questionnaire as q_routes
from app.schemas.records import ArtisanCreate
from app.services import linked_names

pytestmark = pytest.mark.anyio

ROOT = pathlib.Path(__file__).resolve().parents[2]
VALID_AADHAAR = "234123412346"
LOCATION = {"latitude": 26.8, "longitude": 75.5, "state": "Rajasthan", "district": "Jaipur"}


@pytest.fixture(scope="module")
def anyio_backend():
    return "asyncio"


def test_transcript_answer_text_runs_the_shared_vectors():
    table = json.loads((ROOT / "shared" / "transcript-answer-vectors.json").read_text(encoding="utf-8"))
    assert len(table["vectors"]) >= 5
    for row in table["vectors"]:
        assert q_routes.transcript_answer_text(row["transcript"]) == row["answer"], row


def _clip(**kwargs: Any) -> SimpleNamespace:
    base = {"id": None, "extraMetadata": None, "caption": None, "transcriptText": None, "createdAt": datetime(2026, 10, 1)}
    base.update(kwargs)
    return SimpleNamespace(**base)


def _q(qid: str, code: str, order: int, prompt: str, lineage: str | None = None) -> SimpleNamespace:
    return SimpleNamespace(id=qid, sectionCode=code, sortOrder=order, prompt=prompt, lineageId=lineage or qid)


QUESTIONS = [
    _q("q-d3", "D", 3, "How is the clay prepared?"),
    _q("q-d30", "D", 30, "Who sells it?"),
    _q("q-a1", "A", 1, "What is your name?"),
    _q("q-resp1", "RESP", 1, "Who answered?"),
]


def test_a_section_take_or_a_foreign_question_answers_nothing():
    assert q_routes.clip_question_id(_clip(caption="Section audio: D RAW MATERIALS"), QUESTIONS) is None
    assert q_routes.clip_question_id(_clip(extraMetadata={"questionId": "other-instrument"}), QUESTIONS) is None
    assert q_routes.clip_question_id(_clip(caption="Field media"), QUESTIONS) is None


def test_m20_a_clip_is_placed_by_its_link_never_by_its_position():
    reordered = [_q("q-clay", "D", 7, "How is the clay prepared?"), _q("q-kiln", "D", 3, "Who built the kiln?")]
    assert q_routes.clip_question_id(_clip(caption="Question audio: D3 How is the clay prepared?"), reordered) == "q-clay"
    assert q_routes.clip_question_id(_clip(caption="Question audio: D3"), reordered) is None
    assert q_routes.clip_question_id(_clip(caption="Question audio: D3 - A question since deleted"), reordered) is None
    linked = [{"askedQuestionId": None, "questionLineageId": "q-kiln"}]
    assert q_routes.clip_question_id(_clip(caption="Question audio: D3 How is the clay prepared?"), reordered, linked) == "q-kiln"
    rows = [_clip(id="m-1", caption="Question audio: D3", transcriptText="The kiln was built by my father.")]
    assert q_routes.question_clip_transcripts(rows, reordered, {"m-1": linked}) == {"q-kiln": "The kiln was built by my father."}
    assert q_routes.question_clip_transcripts(rows, reordered) == {}


async def test_apply_transcripts_fills_only_the_empty_answers(monkeypatch):
    interview = SimpleNamespace(id="i-1", questionnaireId="inst")
    media = [
        _clip(caption="Question audio: D3 - How is the clay prepared?", transcriptText="**Speaker 1:** Clay from the river."),
        _clip(caption="Question audio: A1 - What is your name?", transcriptText="Typed already, do not touch"),
        _clip(caption="Section audio: D RAW", transcriptText="a whole section"),
    ]
    answered = [SimpleNamespace(questionId="q-a1", answerText="Ramesh")]
    questions = [QUESTIONS[0], QUESTIONS[2]]
    captured: dict[str, Any] = {}

    async def fake_require(model, record_id):
        return interview

    async def fake_gather(*reads):
        for read in reads:
            read.close()
        return media, answered, questions

    async def fake_upsert(interview_id, fills, user, questionnaire_id):
        captured["fills"] = [(f.questionId, f.answerText, f.answerSource) for f in fills]
        captured["instrument"] = questionnaire_id

    class _Interviews:
        async def find_unique(self, where):
            return interview

    class _Any:
        def find_many(self, where, **_):
            async def _rows():
                return []

            return _rows()

    async def fake_hydrate(rows, relations):
        return None

    async def fake_guard(record, user, data, record_type, **_):
        captured["guarded"] = (record_type, data)
        return True

    monkeypatch.setattr(q_routes, "require_record", fake_require)
    monkeypatch.setattr(q_routes, "gather_reads", fake_gather)
    monkeypatch.setattr(q_routes, "upsert_responses", fake_upsert)
    monkeypatch.setattr(q_routes, "guard_record_edit", fake_guard)
    monkeypatch.setattr(q_routes, "hydrate_relations", fake_hydrate)
    monkeypatch.setattr(q_routes, "public_encode", lambda row, viewer=None: {"id": row.id})
    monkeypatch.setattr(
        q_routes,
        "db",
        SimpleNamespace(
            questionnaireinterview=_Interviews(),
            mediafile=_Any(),
            questionnaireresponse=_Any(),
            questionnairequestion=_Any(),
            questionnairerecording=_Any(),
        ),
    )
    result = await q_routes.apply_interview_transcripts("i-1", current_user=SimpleNamespace(id="u-9", role="ADMIN"))
    assert captured["fills"] == [("q-d3", "Speaker 1: Clay from the river.", "TRANSCRIPT")]
    assert captured["instrument"] == "inst"
    assert captured["guarded"] == ("questionnaire", {"transcriptAnswers": {"q-d3": "Speaker 1: Clay from the river."}})
    assert result == {"applied": 1, "skipped": 1, "interview": {"id": "i-1"}}


class _Rows:
    def __init__(self, rows: dict[str, Any]):
        self.rows = rows

    async def find_unique(self, where: dict[str, Any], include: Any = None) -> Any:
        return self.rows.get(where["id"])


def _patch_links(monkeypatch):
    artisan = SimpleNamespace(id="a-1", name="Ramesh Chhipa", place="Bagru", craftId="c-1")
    crafts = {"c-1": SimpleNamespace(id="c-1", name="Block Printing"), "c-2": SimpleNamespace(id="c-2", name="Dabu")}
    monkeypatch.setattr(linked_names, "db", SimpleNamespace(artisan=_Rows({"a-1": artisan}), craft=_Rows(crafts)))


async def test_an_unlinked_create_keeps_its_typed_names_and_an_edit_without_links_changes_nothing(monkeypatch):
    _patch_links(monkeypatch)
    typed = {"craftName": "Weaving", "artisanName": "Sita", "place": "Kutch"}
    assert await linked_names.fill_product_names(dict(typed)) == typed
    stored = SimpleNamespace(craftId="c-1", artisanId="a-1")
    assert await linked_names.fill_product_names({"remarks": "x"}, stored=stored) == {"remarks": "x"}


def _artisan(**kwargs: Any) -> ArtisanCreate:
    body: dict[str, Any] = {
        "name": "Ramesh",
        "place": "Bagru",
        "dos": "1. Print",
        "donts": "1. Rush",
        "craftId": "c-1",
        "location": LOCATION,
    }
    body.update(kwargs)
    return ArtisanCreate(**body)


def test_a_new_artisan_needs_an_aadhaar_or_the_explicit_outcome():
    with pytest.raises(ValidationError, match="12-digit Aadhaar"):
        _artisan()
    with pytest.raises(ValidationError, match="12-digit Aadhaar"):
        _artisan(aadhaarNumber="   ")
    declined = _artisan(aadhaarNotShared=True)
    assert declined.aadhaarNumber is None and declined.aadhaarNotShared is True


def test_a_bad_number_is_still_refused():
    with pytest.raises(ValidationError):
        _artisan(aadhaarNumber="123412341234")


def test_the_migration_is_additive_and_matches_the_schema():
    sql = (ROOT / "backend" / "prisma" / "migrations" / "20261020121500_web_capture_fields" / "migration.sql").read_text(
        encoding="utf-8"
    )
    statements = [line for line in sql.splitlines() if line.strip() and not line.startswith("--")]
    assert all(line.startswith("ALTER TABLE") and " ADD COLUMN " in line for line in statements), statements
    assert '"aadhaarNotShared" BOOLEAN NOT NULL DEFAULT false' in sql
    schema = (ROOT / "backend" / "prisma" / "schema.prisma").read_text(encoding="utf-8")
    for column in ("aadhaarNotShared Boolean", "artisanField    String?", "answerSource String?"):
        assert column in schema


def _drive_apply(monkeypatch, interview: Any) -> dict[str, Any]:
    captured: dict[str, Any] = {"updates": []}
    media = [_clip(caption="Question audio: D3 - How is the clay prepared?", transcriptText="Clay from the river.")]
    questions = [QUESTIONS[0]]

    async def fake_require(model, record_id):
        return interview

    async def fake_gather(*reads):
        for read in reads:
            read.close()
        return media, [], questions

    async def fake_upsert(interview_id, fills, user, questionnaire_id):
        captured["fills"] = [f.questionId for f in fills]

    async def fake_guard(record, user, data, record_type, **_):
        captured["guarded"] = data
        return True

    class _Interviews:
        async def find_unique(self, where):
            return interview

        async def update(self, where, data):
            captured["updates"].append(data)

    class _Any:
        def find_many(self, where, **_):
            async def _rows():
                return []

            return _rows()

    async def fake_hydrate(rows, relations):
        return None

    monkeypatch.setattr(q_routes, "require_record", fake_require)
    monkeypatch.setattr(q_routes, "gather_reads", fake_gather)
    monkeypatch.setattr(q_routes, "upsert_responses", fake_upsert)
    monkeypatch.setattr(q_routes, "guard_record_edit", fake_guard)
    monkeypatch.setattr(q_routes, "hydrate_relations", fake_hydrate)
    monkeypatch.setattr(q_routes, "public_encode", lambda row, viewer=None: {"id": row.id})
    monkeypatch.setattr(
        q_routes,
        "db",
        SimpleNamespace(
            questionnaireinterview=_Interviews(),
            mediafile=_Any(),
            questionnaireresponse=_Any(),
            questionnairequestion=_Any(),
            questionnairerecording=_Any(),
        ),
    )
    return captured


def _sitting(**kwargs: Any) -> SimpleNamespace:
    base = {"id": "i-1", "questionnaireId": "inst", "createdById": "u-1", "status": "PENDING", "extraMetadata": None}
    base.update(kwargs)
    return SimpleNamespace(**base)


async def test_apply_transcripts_refuses_a_volunteer_before_reading_anything(monkeypatch):
    from fastapi import HTTPException

    captured = _drive_apply(monkeypatch, _sitting())
    volunteer = SimpleNamespace(id="u-5", role="CROWDSOURCE_VOLUNTEER", canReview=False)
    with pytest.raises(HTTPException) as refused:
        await q_routes.apply_interview_transcripts("i-1", current_user=volunteer)
    assert refused.value.status_code == 403
    assert "fills" not in captured and "guarded" not in captured


async def test_apply_transcripts_runs_the_edit_gate_with_the_filled_answers(monkeypatch):
    captured = _drive_apply(monkeypatch, _sitting(status="APPROVED"))
    reviewer = SimpleNamespace(id="u-7", role="FIELD_CONTRIBUTOR", canReview=False)
    await q_routes.apply_interview_transcripts("i-1", current_user=reviewer)
    assert captured["guarded"] == {"transcriptAnswers": {"q-d3": "Clay from the river."}}
    assert captured["fills"] == ["q-d3"]
    assert captured["updates"] == []


async def test_a_linked_create_the_records_cannot_name_is_refused(monkeypatch):
    from fastapi import HTTPException

    craftless = SimpleNamespace(id="a-2", name="Sita", place="", craftId=None)
    monkeypatch.setattr(linked_names, "db", SimpleNamespace(artisan=_Rows({"a-2": craftless}), craft=_Rows({})))
    with pytest.raises(HTTPException, match="craft") as refused:
        await linked_names.fill_product_names({"artisanId": "a-2", "craftName": None, "artisanName": None, "place": "Kutch"})
    assert refused.value.status_code == 422
    with pytest.raises(HTTPException, match="place"):
        await linked_names.fill_product_names({"artisanId": "a-2", "craftName": "Weaving", "artisanName": None, "place": None})
    kept = await linked_names.fill_product_names(
        {"artisanId": "a-2", "craftName": "Weaving", "artisanName": None, "place": "Kutch"}
    )
    assert kept["craftName"] == "Weaving" and kept["place"] == "Kutch" and kept["artisanName"] == "Sita"


def test_the_outcome_cannot_wipe_a_stored_number_or_drop_without_one():
    from fastapi import HTTPException

    on_file = SimpleNamespace(aadhaarNumber=VALID_AADHAAR, aadhaarNotShared=False)
    with pytest.raises(HTTPException, match="on file") as refused:
        artisan_routes.reconcile_aadhaar_not_shared({"aadhaarNotShared": True}, stored=on_file)
    assert refused.value.status_code == 422
    flagged = SimpleNamespace(aadhaarNumber=None, aadhaarNotShared=True)
    with pytest.raises(HTTPException, match="12-digit Aadhaar"):
        artisan_routes.reconcile_aadhaar_not_shared({"aadhaarNotShared": False}, stored=flagged)
    with pytest.raises(HTTPException, match="12-digit Aadhaar"):
        artisan_routes.reconcile_aadhaar_not_shared({"aadhaarNotShared": False, "aadhaarNumber": None}, stored=flagged)
    assert artisan_routes.reconcile_aadhaar_not_shared(
        {"aadhaarNumber": VALID_AADHAAR, "aadhaarNotShared": False}, stored=flagged
    ) == {"aadhaarNumber": VALID_AADHAAR, "aadhaarNotShared": False}
    assert artisan_routes.reconcile_aadhaar_not_shared({"phone": "x"}, stored=flagged) == {"phone": "x"}
    assert artisan_routes.reconcile_aadhaar_not_shared({"aadhaarNotShared": True}, stored=flagged)["aadhaarNumber"] is None
    fingerprinted = SimpleNamespace(aadhaarNumber=None, aadhaarFingerprint="ab" * 32, aadhaarNotShared=False)
    with pytest.raises(HTTPException) as refused_fp:
        artisan_routes.reconcile_aadhaar_not_shared({"aadhaarNotShared": True}, stored=fingerprinted)
    assert refused_fp.value.status_code == 422
    assert artisan_routes.reconcile_aadhaar_not_shared({"aadhaarNumber": VALID_AADHAAR}, stored=fingerprinted) == {
        "aadhaarNumber": VALID_AADHAAR
    }
