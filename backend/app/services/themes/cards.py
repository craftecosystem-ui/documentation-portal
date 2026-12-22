from __future__ import annotations

from typing import Any

from app.core.db import db
from app.services.themes.wire import day, iso

_RECORDINGS_SQL = (
    'SELECT m."id", m."caption", m."originalFilename", m."recordedAt", m."mediaType"::text AS "mediaType", '
    'm."questionnaireInterviewId" AS "interviewId", qi."title" AS "interviewTitle", ma."name" AS "artisanName", '
    'coalesce((SELECT array_agg(ia."name" ORDER BY qa."sortOrder") FROM "QuestionnaireInterviewArtisan" qa '
    'JOIN "Artisan" ia ON ia."id" = qa."artisanId" WHERE qa."interviewId" = m."questionnaireInterviewId"), '
    'ARRAY[]::text[]) AS "interviewArtisans" '
    'FROM "MediaFile" m LEFT JOIN "QuestionnaireInterview" qi ON qi."id" = m."questionnaireInterviewId" '
    'AND qi."deletedAt" IS NULL LEFT JOIN "Artisan" ma ON ma."id" = m."artisanId" WHERE m."id" = ANY($1::text[])'
)

_ANSWERS_SQL = (
    'SELECT a."id", a."currentRevisionId", rv."text", rv."sessionId" AS "interviewId", si."title" AS "interviewTitle", '
    'si."sessionDate", coalesce(ar."name", rp."name") AS "who", q."prompt", q."displayCode", '
    'sec."title" AS "sectionTitle", q."sectionId" '
    'FROM "QuestionnaireAnswer" a JOIN "QuestionnaireAnswerRevision" rv ON rv."id" = a."currentRevisionId" '
    'JOIN "QuestionnaireInterview" si ON si."id" = rv."sessionId" '
    'LEFT JOIN "Artisan" ar ON ar."id" = a."artisanId" '
    'LEFT JOIN "QuestionnaireRespondent" rp ON rp."id" = a."respondentId" '
    'LEFT JOIN "QuestionnaireQuestion" q ON q."id" = rv."askedQuestionId" '
    'LEFT JOIN "QuestionnaireSection" sec ON sec."id" = q."sectionId" '
    'WHERE a."id" = ANY($1::text[])'
)


def _recording_card(row: dict[str, Any]) -> dict[str, Any]:
    artisans = [str(n) for n in (row.get("interviewArtisans") or []) if n]
    if not artisans and row.get("artisanName"):
        artisans = [str(row["artisanName"])]
    title = row.get("interviewTitle") or row.get("caption") or row.get("originalFilename") or ""
    return {
        "mediaId": str(row["id"]),
        "title": " ".join(str(title).split()),
        "recordedAt": iso(row.get("recordedAt")),
        "mediaType": row.get("mediaType"),
        "interviewId": str(row["interviewId"]) if row.get("interviewTitle") and row.get("interviewId") else None,
        "interviewTitle": row.get("interviewTitle"),
        "artisans": artisans,
    }


async def recordings(media_ids: list[str]) -> dict[str, dict[str, Any]]:
    wanted = list(dict.fromkeys(i for i in media_ids if i))
    if not wanted:
        return {}
    rows = await db.query_raw(_RECORDINGS_SQL, wanted)
    return {str(r["id"]): _recording_card(r) for r in rows}


def _answer_card(row: dict[str, Any]) -> dict[str, Any]:
    return {
        "answerId": str(row["id"]),
        "revisionId": str(row["currentRevisionId"]) if row.get("currentRevisionId") else None,
        "text": str(row.get("text") or ""),
        "question": str(row.get("prompt") or ""),
        "questionCode": row.get("displayCode"),
        "sectionId": str(row["sectionId"]) if row.get("sectionId") else None,
        "sectionTitle": row.get("sectionTitle"),
        "interviewId": str(row["interviewId"]),
        "interviewTitle": " ".join(str(row.get("interviewTitle") or "").split()),
        "interviewDate": day(row.get("sessionDate")),
        "who": row.get("who"),
    }


async def answers(answer_ids: list[str]) -> dict[str, dict[str, Any]]:
    wanted = list(dict.fromkeys(i for i in answer_ids if i))
    if not wanted:
        return {}
    rows = await db.query_raw(_ANSWERS_SQL, wanted)
    return {str(r["id"]): _answer_card(r) for r in rows}


_INTERVIEWS_SQL = (
    'SELECT qi."id", qi."title", qi."sessionDate", '
    'coalesce((SELECT array_agg(ia."name" ORDER BY qa."sortOrder") FROM "QuestionnaireInterviewArtisan" qa '
    'JOIN "Artisan" ia ON ia."id" = qa."artisanId" WHERE qa."interviewId" = qi."id"), ARRAY[]::text[]) AS "artisans" '
    'FROM "QuestionnaireInterview" qi WHERE qi."id" = ANY($1::text[]) AND qi."deletedAt" IS NULL'
)


async def interviews(interview_ids: list[str]) -> dict[str, dict[str, Any]]:
    wanted = list(dict.fromkeys(i for i in interview_ids if i))
    if not wanted:
        return {}
    rows = await db.query_raw(_INTERVIEWS_SQL, wanted)
    return {
        str(r["id"]): {
            "interviewId": str(r["id"]),
            "title": " ".join(str(r.get("title") or "").split()),
            "date": day(r.get("sessionDate")),
            "artisans": [str(n) for n in (r.get("artisans") or []) if n],
        }
        for r in rows
    }
