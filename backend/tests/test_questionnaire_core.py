from __future__ import annotations

import json
from pathlib import Path
from types import SimpleNamespace

import pytest

from app import shared_vocab
from app.questionnaire import answer_lock, authoring, bindings, kinds, subjects

SHARED = Path(__file__).resolve().parents[2] / "shared"


def user(uid: str, role: str = "RESEARCHER", name: str = "Nandini") -> SimpleNamespace:
    return SimpleNamespace(id=uid, role=role, name=name)


@pytest.mark.parametrize("role", ["ADMIN", "MASTER_ADMIN", "MINISTRY_ADMIN"])
def test_a_content_admin_changes_any_form_and_restores(role: str) -> None:
    form = {"ownerId": "someone"}
    assert authoring.may_change_form(user("a", role), form)
    assert authoring.may_restore_form(user("a", role))
    assert authoring.may_delete_session(user("a", role)) and authoring.may_delete_recording(user("a", role))
    assert authoring.may_admin_act(user("a", role))


@pytest.mark.parametrize("role", ["RESEARCHER", "PROFESSOR", "DESIGNER", "VOLUNTEER", "REGIONAL_DIRECTOR"])
def test_the_author_and_only_the_author_changes_their_form(role: str) -> None:
    mine = {"ownerId": "me"}
    fr_form = {"createdById": "me"}
    theirs = SimpleNamespace(ownerId="other", createdById=None)
    assert authoring.may_change_form(user("me", role), mine)
    assert authoring.may_change_form(user("me", role), fr_form), "FR's createdById is the author"
    assert not authoring.may_change_form(user("me", role), theirs)
    assert not authoring.may_change_form(user("me", role), {"ownerId": None}), "no recorded author: content admins only"
    assert not authoring.may_restore_form(user("me", role))
    assert authoring.may_restore_form(user("me", role), mine), "the author restores their own form"
    assert not authoring.may_restore_form(user("me", role), theirs)
    assert not authoring.may_delete_session(user("me", role)), "sessions: content admins only, the author included"
    assert not authoring.may_delete_recording(user("me", role))
    assert not authoring.may_admin_act(user("me", role)), "sharing, defaults and bindings stay admin acts"


def test_an_answer_with_text_is_locked_to_others() -> None:
    current = {"text": "Wool from Bikaner", "actorId": "author", "origin": "TYPED"}
    assert answer_lock.answer_locked(current, user("stranger"), text="Silk", origin="TYPED")
    assert not answer_lock.answer_locked(current, user("author"), text="Silk"), "its author"
    assert not answer_lock.answer_locked(current, user("lead"), session_leads={"lead"}, text="Silk"), "a session lead"
    assert not answer_lock.answer_locked(current, user("x", "ADMIN"), text="Silk"), "an admin"
    assert not answer_lock.answer_locked(current, user("x", "MINISTRY_ADMIN"), text="Silk")
    assert answer_lock.answer_locked(current, user("x", "PROFESSOR"), text="Silk"), "rank alone is not authorship"
    assert (answer_lock.STATUS, answer_lock.CODE) == ("FORBIDDEN", "ANSWER_LOCKED")


def test_the_subject_key_is_exactly_one_owner() -> None:
    assert subjects.subject_key(artisan_id="a1") == "A:a1"
    assert subjects.subject_key(respondent_id="r1") == "R:r1"
    for bad in ({}, {"artisan_id": "a", "respondent_id": "r"}):
        with pytest.raises(ValueError):
            subjects.subject_key(**bad)
    assert subjects.parse_subject_key("R:r1") == ("R", "r1")
    assert subjects.subject_of({"artisanId": None, "respondentId": "r9"}) == "R:r9"
    assert subjects.artisan_ids(["A:1", "R:2", "A:3"]) == ["1", "3"]
    assert subjects.respondent_ids(["A:1", "R:2"]) == ["2"]
    for bad in ("", "X:1", "A:", "a1"):
        assert not subjects.is_subject_key(bad)


def test_kinds_match_the_shared_json() -> None:
    shared = json.loads((SHARED / "questionnaire-kinds.json").read_text(encoding="utf-8"))
    assert {k: v["label"] for k, v in shared["kinds"].items()} == kinds.KIND_LABELS
    for portal in ("designer-portal", "documentation-portal"):
        assert {k: v["stage"][portal] for k, v in shared["kinds"].items()} == kinds.STAGE_KEYS[portal]
    assert shared["notStatedLabel"] == kinds.NOT_STATED_LABEL
    assert kinds.coerce_kind(" market_survey ") == "MARKET_SURVEY" and kinds.coerce_kind("") is None
    with pytest.raises(ValueError):
        kinds.coerce_kind("OTHER")
    assert kinds.label_for(None) == "Kind not stated" and kinds.label_for("NEWER") == "NEWER"


def test_the_unify_vocabularies_match_the_shared_json() -> None:
    from app.questionnaire import common, coverage, schemas

    shared = json.loads((SHARED / "questionnaire-enums.json").read_text(encoding="utf-8"))
    enums = shared["enums"]
    assert enums["QuestionnaireKind"] == list(kinds.KIND_LABELS)
    assert enums["SectionStatus"] == list(kinds.SECTION_STATUSES)
    assert enums["RespondentKind"] == list(schemas.RESPONDENT_KINDS)
    assert enums["SessionSource"] == list(schemas.SESSION_SOURCES)
    assert enums["RecordBy"] == list(shared_vocab.RecordBy) == ["SECTION", "QUESTION"]
    assert enums["CoverageSource"] == [coverage.SOURCE_RECORDED, coverage.SOURCE_TYPED]
    assert enums["SubjectKeyPrefix"] == list(subjects.PREFIXES)
    assert enums["FormResolution"] == list(bindings.ORDER)
    assert enums["WorkshopType"] == list(bindings.WORKSHOP_TYPES)
    pending = shared["pending"].get("errorCodes", {}).get("add", [])
    assert set(pending) == set(common.UNIFY_MESSAGES) == set(common.UNIFY_STATUS)
    contract = json.loads((SHARED / "questionnaire-contract.json").read_text(encoding="utf-8"))
    assert set(contract["errorCodes"]) == set(common.MESSAGES) == set(common.STATUS), "the frozen list is what the server serves"
    assert {"ANSWER_LOCKED", "RESPONDENT_HAS_ROWS"} <= set(contract["errorCodes"]), "every client shows them now"
    assert not set(common.UNIFY_MESSAGES) & set(common.MESSAGES), "a pending code is already in the frozen list"


def test_an_answer_belongs_to_exactly_one_owner() -> None:
    from pydantic import ValidationError

    from app.questionnaire.schemas import AnswerItem, SessionCreate

    base = {"questionLineageId": "q1", "text": "t", "sessionId": "s1"}
    assert AnswerItem.model_validate({**base, "respondentId": "r1", "note": "said twice"}).respondentId == "r1"
    for bad in ({}, {"artisanId": "a1", "respondentId": "r1"}):
        with pytest.raises(ValidationError):
            AnswerItem.model_validate({**base, **bad})
    session = {"clientKey": "k", "questionnaireId": "q", "sessionDate": "2026-10-22"}
    assert SessionCreate.model_validate({**session, "respondents": [{"name": "Ravi"}]}).participants == []
    with pytest.raises(ValidationError):
        SessionCreate.model_validate(session)


def test_a_section_take_answers_every_question_and_a_typed_answer_inside_it_is_not_counted_twice() -> None:
    from app.questionnaire import coverage

    sections = [{"sectionId": "secB", "lineages": ["b1", "b2"]}, {"sectionId": "secD", "lineages": ["d1", "d2", "d3", "d4"]},
                {"sectionId": "secF", "lineages": ["f1", "f2", "f3"]}]
    progress = coverage.progress_of(sections, {"secD"}, {"d1", "f2", "b1", "gone"})
    assert progress["answeredQuestions"] == 6 and progress["totalQuestions"] == 9
    assert progress["sections"] == [
        {"sectionId": "secB", "answeredQuestions": 1, "totalQuestions": 2, "inSectionTake": False},
        {"sectionId": "secD", "answeredQuestions": 4, "totalQuestions": 4, "inSectionTake": True},
        {"sectionId": "secF", "answeredQuestions": 1, "totalQuestions": 3, "inSectionTake": False},
    ]
    assert coverage.answered(5, True, set(), {"a"}) == 5
    assert coverage.answered(5, False, {"a", "z"}, {"a", "b"}) == 1


def test_record_by_is_a_session_field_a_patch_can_change_and_never_null() -> None:
    from pydantic import ValidationError

    from app.questionnaire import schemas as S, sessions

    assert "recordBy" in sessions.PATCHABLE
    assert S.SessionCreate.model_fields["recordBy"].default == "SECTION"
    assert sessions._sent_details(S.SessionPatch(version=2, recordBy="QUESTION")) == {"recordBy": "QUESTION"}
    assert sessions._sent_details(S.SessionPatch(version=2, recordBy=None)) == {}
    with pytest.raises(ValidationError):
        S.SessionPatch(version=2, recordBy="ARTISAN")
