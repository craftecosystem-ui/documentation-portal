from __future__ import annotations

from typing import Any

from app.core.db import db
from app.questionnaire.live import LIVE_MEDIA_SQL
from app.services.themes import access, cards, codebooks, scope as scopes, tags as tag_views

RECORDINGS_PAGE = 30
ANSWERS_PAGE = 40
SENT_TYPES = ["AUDIO", "VIDEO"]

_COUNTS_SQL = (
    'SELECT t."mediaFileId" AS "key", count(*) FILTER (WHERE t."status" = \'ACCEPTED\')::int AS accepted, '
    'count(*) FILTER (WHERE t."status" = \'SUGGESTED\')::int AS suggested FROM "ThemeTag" t '
    'JOIN "Theme" th ON th."id" = t."themeId" WHERE th."codebookId" = $1 AND t."mediaFileId" = ANY($2::text[]) '
    'GROUP BY 1'
)


def _cursor(raw: str | None) -> tuple[str, str] | None:
    if not raw or "|" not in raw:
        return None
    moment, _sep, media_id = raw.partition("|")
    return (moment, media_id) if moment and media_id else None


async def recordings(codebook_id: str, viewer: Any, *, q: str | None, cursor: str | None) -> dict[str, Any]:
    codebook, _label = await codebooks.load_readable(codebook_id, viewer)
    bind = scopes.Bind()
    where = [
        LIVE_MEDIA_SQL,
        scopes.media_clause(scopes.of(codebook), bind),
        f'm."mediaType"::text = ANY({bind(SENT_TYPES)}::text[])',
        'm."status"::text <> \'REJECTED\'',
        'EXISTS (SELECT 1 FROM "TranscriptVersion" v WHERE v."mediaFileId" = m."id" '
        'AND v."supersededAt" IS NULL AND v."turnCount" > 0)',
    ]
    text = scopes.search_text(q)
    if text:
        pattern = bind(scopes.like_pattern(text))
        where.append(
            f'(coalesce(m."caption", \'\') ILIKE {pattern} OR m."originalFilename" ILIKE {pattern} OR '
            f'm."questionnaireInterviewId" IN (SELECT qi."id" FROM "QuestionnaireInterview" qi '
            f'WHERE qi."title" ILIKE {pattern}))'
        )
    after = _cursor(cursor)
    if after:
        where.append(f'(m."recordedAt", m."id") < ({bind(after[0])}::timestamp, {bind(after[1])})')
    rows = await db.query_raw(
        'SELECT m."id", to_char(m."recordedAt", \'YYYY-MM-DD"T"HH24:MI:SS.US\') AS "k" FROM "MediaFile" m '
        f'WHERE {" AND ".join(where)} ORDER BY m."recordedAt" DESC, m."id" DESC LIMIT {RECORDINGS_PAGE + 1}',
        *bind.values,
    )
    more = len(rows) > RECORDINGS_PAGE
    rows = rows[:RECORDINGS_PAGE]
    ids = [str(r["id"]) for r in rows]
    readable = await access.readable_media_ids(ids, viewer)
    shown = [i for i in ids if i in readable]
    found = await cards.recordings(shown)
    counts = {str(r["key"]): r for r in await db.query_raw(_COUNTS_SQL, codebook.id, shown)} if shown else {}
    last = rows[-1] if rows else None
    return {
        "items": [
            {
                **found[i],
                "counts": {
                    "accepted": int((counts.get(i) or {}).get("accepted") or 0),
                    "suggested": int((counts.get(i) or {}).get("suggested") or 0),
                },
            }
            for i in shown
            if i in found
        ],
        "nextCursor": f"{last['k']}|{last['id']}" if more and last else None,
    }


def _offset(cursor: str | None) -> int:
    try:
        return max(0, int(cursor or 0))
    except ValueError:
        return 0


async def answers(
    codebook_id: str, viewer: Any, *, interview_id: str | None, cursor: str | None
) -> dict[str, Any]:
    codebook, _label = await codebooks.load_readable(codebook_id, viewer)
    bind = scopes.Bind()
    where = [scopes.answer_clause(scopes.of(codebook), bind), 'length(btrim(rv."text")) > 0']
    if codebook.seedQuestionnaireId:
        where.append(f'a."questionnaireId" = {bind(codebook.seedQuestionnaireId)}')
    if interview_id:
        where.append(f'si."id" = {bind(interview_id)}')
    start = _offset(cursor)
    rows = await db.query_raw(
        'SELECT a."id" FROM "QuestionnaireAnswer" a '
        'JOIN "QuestionnaireAnswerRevision" rv ON rv."id" = a."currentRevisionId" '
        'JOIN "QuestionnaireInterview" si ON si."id" = rv."sessionId" AND si."deletedAt" IS NULL '
        'AND si."mergedIntoId" IS NULL '
        'LEFT JOIN "QuestionnaireQuestion" q ON q."id" = rv."askedQuestionId" '
        f'WHERE {" AND ".join(where)} '
        'ORDER BY coalesce(si."sessionDate", DATE \'1900-01-01\') DESC, si."id", coalesce(q."sortOrder", 0), a."id" '
        f'OFFSET {start} LIMIT {ANSWERS_PAGE + 1}',
        *bind.values,
    )
    more = len(rows) > ANSWERS_PAGE
    ids = [str(r["id"]) for r in rows[:ANSWERS_PAGE]]
    found = await cards.answers(ids)
    tagged = await db.themetag.find_many(
        where={"answerId": {"in": ids}, "theme": {"is": {"codebookId": codebook.id}}},
        include={"theme": {"include": {"codebook": True}}, "createdBy": True, "decidedBy": True, "version": True},
        order=[{"createdAt": "asc"}, {"id": "asc"}],
    ) if ids else []
    views = await tag_views.views(tagged, viewer)
    by_answer: dict[str, list[dict[str, Any]]] = {}
    for item in views:
        by_answer.setdefault(str(item["answerId"]), []).append(item)
    return {
        "items": [{**found[i], "tags": by_answer.get(i, [])} for i in ids if i in found],
        "nextCursor": str(start + ANSWERS_PAGE) if more else None,
    }
