import asyncio
import json
from pathlib import Path
from typing import Any

import pytest
from access_roster_fakes import FakeDb, install

from app.services import questionnaire_seeding as seeding
from app.services.questionnaire_instruments import W2_ID, W2_TITLE, W3_ID, W3_TITLE
from app.services.questionnaire_seeding import SeedRefused, seed_instrument

BACKEND_ROOT = Path(__file__).resolve().parents[1]
W3_CORPUS = BACKEND_ROOT / "app" / "data" / "questionnaire_questions_w3.json"


def _write_corpus(tmp_path: Path, sections: list[dict[str, Any]]) -> Path:
    path = tmp_path / "corpus.json"
    path.write_text(json.dumps(sections), encoding="utf-8")
    return path


def _corpus(*specs: tuple[str, str, int]) -> list[dict[str, Any]]:
    return [
        {
            "code": code,
            "title": title,
            "questions": [{"sortOrder": n, "prompt": f"{code}{n}?"} for n in range(1, count + 1)],
        }
        for code, title, count in specs
    ]


def _seed(db: FakeDb, corpus_path: Path, *, questionnaire_id: str = W3_ID, title: str = W3_TITLE):
    return asyncio.run(
        seed_instrument(
            questionnaire_id=questionnaire_id,
            title=title,
            description="An instrument",
            corpus_path=corpus_path,
        )
    )


@pytest.fixture()
def db(monkeypatch: pytest.MonkeyPatch) -> FakeDb:
    return install(monkeypatch, FakeDb())


def test_the_second_run_creates_nothing_updates_nothing_and_reorders_nothing(db: FakeDb) -> None:
    _, first = _seed(db, W3_CORPUS)
    assert (first["sections_created"], first["questions_created"]) == (22, 81)

    _, second = _seed(db, W3_CORPUS)

    for field in (
        "sections_created",
        "sections_updated",
        "sections_reordered",
        "questions_created",
        "questions_updated",
        "questions_left_alone",
    ):
        assert second[field] == 0, f"{field} was {second[field]} on the second run"


def test_seeding_the_third_instrument_does_not_touch_the_second(db: FakeDb, tmp_path: Path) -> None:
    w2 = _write_corpus(tmp_path, _corpus(("RESP", "Respondent", 2), ("A", "Personal details", 3)))
    _seed(db, w2, questionnaire_id=W2_ID, title=W2_TITLE)

    def snapshot() -> list[tuple]:
        return sorted(
            (row.id, row.code, row.title, row.sortOrder, row.questionnaireId)
            for row in db.questionnairesection.rows
            if row.questionnaireId == W2_ID
        ) + sorted(
            (row.id, row.prompt, row.sortOrder, row.sectionCode, row.questionnaireId)
            for row in db.questionnairequestion.rows
            if row.questionnaireId == W2_ID
        )

    before = snapshot()
    _seed(db, W3_CORPUS)

    assert snapshot() == before
    assert len([r for r in db.questionnairesection.rows if r.questionnaireId == W3_ID]) == 22


def test_an_answered_question_is_never_reworded_and_says_so(
    db: FakeDb, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    original = _write_corpus(tmp_path, _corpus(("A", "Origin", 1)))
    _seed(db, original)
    question = db.questionnairequestion.rows[0]
    asyncio.run(
        db.questionnaireresponse.create(
            data={"interviewId": "iv-1", "questionId": question.id, "answerText": "Twelve."}
        )
    )

    reworded = _write_corpus(
        tmp_path, [{"code": "A", "title": "Origin",
                    "questions": [{"sortOrder": 1, "prompt": "How many weavers work with you?"}]}]
    )
    _, counts = _seed(db, reworded)

    assert question.prompt == "A1?", "an answered question was reworded out from under its answer"
    assert counts["questions_left_alone"] == 1
    assert counts["questions_updated"] == 0
    out = capsys.readouterr().out
    assert "left alone (has answers)" in out
    assert "How many weavers work with you?" in out


def test_a_duplicate_code_in_the_corpus_is_refused_before_the_first_write(
    db: FakeDb, tmp_path: Path
) -> None:
    corpus = _write_corpus(tmp_path, _corpus(("A", "One", 1), ("A", "Also A", 1)))

    with pytest.raises(SeedRefused) as excinfo:
        _seed(db, corpus)

    assert "appears twice" in str(excinfo.value)
    for table in (
        db.questionnaire,
        db.questionnairesection,
        db.questionnairequestion,
        db.questionnaireresponse,
        db.questionnaireinterview,
    ):
        assert table.writes == []


def test_a_corpus_with_a_gap_in_its_sort_orders_is_refused(db: FakeDb, tmp_path: Path) -> None:
    corpus = _write_corpus(
        tmp_path,
        [{"code": "A", "title": "One",
          "questions": [{"sortOrder": 1, "prompt": "a"}, {"sortOrder": 3, "prompt": "b"}]}],
    )

    with pytest.raises(SeedRefused) as excinfo:
        _seed(db, corpus)

    assert "contiguous from 1" in str(excinfo.value)


def test_the_seeder_never_sets_is_default(db: FakeDb, tmp_path: Path) -> None:
    w2 = _write_corpus(tmp_path, _corpus(("RESP", "Respondent", 1)))
    _seed(db, w2, questionnaire_id=W2_ID, title=W2_TITLE)
    asyncio.run(db.questionnaire.update(where={"id": W2_ID}, data={"isDefault": True}))

    _seed(db, W3_CORPUS)

    defaults = [row.id for row in db.questionnaire.rows if row.isDefault]
    assert defaults == [W2_ID]
    assert seeding is not None
