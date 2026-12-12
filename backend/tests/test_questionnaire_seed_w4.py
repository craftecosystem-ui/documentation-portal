import asyncio
from pathlib import Path

import pytest

from access_roster_fakes import FakeDb, install
from app.services.questionnaire_instruments import W3_ID, W3_TITLE, W4_ID, W4_TITLE
from app.services.questionnaire_seeding import seed_instrument

BACKEND_ROOT = Path(__file__).resolve().parents[1]
W3_CORPUS = BACKEND_ROOT / "app" / "data" / "questionnaire_questions_w3.json"
W4_CORPUS = BACKEND_ROOT / "app" / "data" / "questionnaire_questions_w4.json"
OWNER_ID = "cmqg22xf6000018qdavy2jvel"
@pytest.fixture()
def db(monkeypatch: pytest.MonkeyPatch) -> FakeDb:
    return install(monkeypatch, FakeDb())


def _seed(
    questionnaire_id: str,
    title: str,
    corpus: Path = W4_CORPUS,
    created_by_id: str | None = None,
):
    return asyncio.run(
        seed_instrument(
            questionnaire_id=questionnaire_id,
            title=title,
            description="An instrument",
            corpus_path=corpus,
            created_by_id=created_by_id,
        )
    )


def test_reseeding_the_fourth_instrument_changes_nothing(db: FakeDb) -> None:
    _seed(W4_ID, W4_TITLE, created_by_id=OWNER_ID)
    before = sorted(
        (q.id, q.sectionCode, q.sortOrder, q.prompt, getattr(q, "questionCode", None), q.isActive)
        for q in db.questionnairequestion.rows
    )
    _, again = _seed(W4_ID, W4_TITLE, created_by_id=OWNER_ID)

    after = sorted(
        (q.id, q.sectionCode, q.sortOrder, q.prompt, getattr(q, "questionCode", None), q.isActive)
        for q in db.questionnairequestion.rows
    )
    assert after == before
    assert {k: v for k, v in again.items() if v} == {}


def test_seeding_the_fourth_leaves_the_third_untouched(db: FakeDb) -> None:
    _seed(W3_ID, W3_TITLE, W3_CORPUS)
    before = sorted(
        (q.id, q.prompt, getattr(q, "questionCode", None), q.questionnaireId)
        for q in db.questionnairequestion.rows
        if q.questionnaireId == W3_ID
    )
    _seed(W4_ID, W4_TITLE, created_by_id=OWNER_ID)
    _, again = _seed(W4_ID, W4_TITLE, created_by_id=OWNER_ID)

    after = sorted(
        (q.id, q.prompt, getattr(q, "questionCode", None), q.questionnaireId)
        for q in db.questionnairequestion.rows
        if q.questionnaireId == W3_ID
    )
    assert after == before
    assert again["questions_created"] == 0 and again["sections_created"] == 0
