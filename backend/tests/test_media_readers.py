from __future__ import annotations

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
READS = re.compile(r'\.mediafile\.(?:find_many|find_first|count|group_by|query)|(?:FROM|JOIN) \\?"MediaFile\\?"')
FILTER = re.compile(r"\b(?:LIVE_MEDIA|LIVE_MEDIA_SQL|live_media_where|is_live)\b")
MIGRATION = ROOT / "prisma/migrations/20270101090000_transcribe_recordings/migration.sql"

WITHOUT_FILTER = {
    "only the files of one interview": {
        "api/routes/answer_drafts.py",
        "api/routes/questionnaire.py",
        "questionnaire/answers.py",
        "questionnaire/corpus.py",
        "questionnaire/coverage.py",
        "questionnaire/filters.py",
        "questionnaire/recordings.py",
        "questionnaire/review.py",
        "questionnaire/sessions.py",
        "services/questionnaire_consolidation.py",
    },
    "only the files of one record or workshop": {
        "api/routes/artisan_cards.py",
        "api/routes/processes.py",
        "services/artisan_card_store.py",
        "services/artisan_merge.py",
        "services/completeness.py",
        "services/design_workshop_reader_media.py",
        "services/design_workshop_review_aids.py",
        "services/design_workshops.py",
        "services/dictation_consent.py",
        "services/field_visit_report/people.py",
        "services/workshop_transcripts.py",
    },
    "ids that were filtered or checked before this read": {
        "api/routes/data_browser.py",
        "api/routes/design_workshops.py",
        "api/routes/questionnaire_v2.py",
        "api/routes/transcript_data.py",
        "api/routes/transcript_insights.py",
        "api/routes/transcripts.py",
        "questionnaire/chips.py",
        "services/data_explorer/sorting.py",
        "services/data_explorer/walk.py",
        "services/datareport/build.py",
        "services/datareport/sheets/core_answers.py",
        "services/datareport/sheets/core_media.py",
        "services/datareport/sheets/core_transcripts.py",
        "services/datareport/sheets/extras_common.py",
        "services/datareport/thumbnails.py",
        "services/dw_outcomes.py",
        "services/field_voices/sources.py",
        "services/field_voices_portal.py",
        "services/search_query.py",
        "services/stage_assist.py",
        "services/themes/cards.py",
        "services/themes/codebooks.py",
        "services/themes/matrix.py",
    },
    "consent and its withdrawal reach every file": {
        "services/consent_gate.py",
        "services/consent_refusal_effects.py",
        "services/field_voices/withdrawals.py",
        "services/questionnaire_consent.py",
    },
    "the queue works on every file, its own recordings included": {
        "scripts/queue_pending_translations.py",
        "services/questionnaire_transcription.py",
        "services/transcript_backfill.py",
        "services/transcription_enqueue.py",
    },
    "the index drops what may not be found": {
        "services/search_indexer.py",
    },
    "the page of these recordings itself": {
        "services/transcribe_recordings.py",
    },
}


def test_every_reader_of_media_uses_the_one_filter_or_says_why_not() -> None:
    known = {name for names in WITHOUT_FILTER.values() for name in names}
    forgot = []
    for path in sorted((ROOT / "app").rglob("*.py")):
        name = path.relative_to(ROOT / "app").as_posix()
        text = path.read_text("utf-8")
        if READS.search(text) and not FILTER.search(text) and name not in known:
            forgot.append(name)
    assert forgot == [], f"use live_media_where or LIVE_MEDIA_SQL of app/questionnaire/live.py: {forgot}"


def test_the_migration_only_adds() -> None:
    statements = [s.strip() for s in MIGRATION.read_text("utf-8").split(";") if s.strip()]
    adds = re.compile(r'CREATE TABLE |CREATE INDEX |ALTER TABLE "\w+" (?:ADD COLUMN |ENABLE ROW LEVEL SECURITY)')
    assert [s for s in statements if not adds.match(s)] == []
