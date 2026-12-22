from __future__ import annotations

from collections.abc import Iterable

from app.core.db import db
from app.services.archive import answers, retrieval
from app.services.archive.scope import ARTISAN, Bind, Scope, clause

SUGGESTION = "SUGGESTION"
MACHINE_STATUSES = ["SUGGESTED", "REJECTED"]

CITING_ANSWERS_SQL = (
    'SELECT "id" FROM "ArchiveAnswer" WHERE "status" <> $1 AND "sourceMediaIds" && $2::text[]'
)

STALE_REPORTS_SQL = """
UPDATE "FieldVisitReport" r SET
  "sections" = '[]'::jsonb,
  "status" = CASE WHEN r."status" = 'FAILED' THEN r."status" ELSE 'QUEUED'::"QueuedJobStatus" END,
  "runAfter" = now(),
  "lockedAt" = NULL,
  "lockedBy" = NULL,
  "attempts" = CASE WHEN r."status" = 'FAILED' THEN r."attempts" ELSE 0 END,
  "error" = CASE WHEN r."status" = 'FAILED' THEN r."error" ELSE NULL END,
  "fileName" = NULL,
  "storageKey" = NULL,
  "fileSizeBytes" = NULL,
  "pageCount" = NULL,
  "checksumSha256" = NULL,
  "warnings" = ARRAY[]::text[],
  "finishedAt" = NULL,
  "updatedAt" = now()
WHERE EXISTS (
  SELECT 1 FROM jsonb_array_elements(
    CASE WHEN jsonb_typeof(r."sections") = 'array' THEN r."sections" ELSE '[]'::jsonb END
  ) e
  WHERE e->>'archiveAnswerId' = ANY($1::text[])
     OR EXISTS (
       SELECT 1 FROM jsonb_array_elements(
         CASE WHEN jsonb_typeof(e->'citations') = 'array' THEN e->'citations' ELSE '[]'::jsonb END
       ) c
       WHERE c->>'mediaId' = ANY($2::text[])
     )
)
"""

MACHINE_SUGGESTIONS_SQL = (
    'DELETE FROM "ThemeTag" WHERE "origin" = $1::"ThemeTagOrigin" AND "status"::text = ANY($2::text[]) '
    'AND "mediaFileId" = ANY($3::text[])'
)


async def artisan_media(artisan_id: str) -> list[str]:
    bind = Bind()
    linked = clause(Scope(ARTISAN, artisan_id), bind)
    one = bind(artisan_id)
    rows = await db.query_raw(
        f'SELECT m."id" FROM "MediaFile" m WHERE {linked} '
        'UNION SELECT r."mediaFileId" FROM "QuestionnaireRecording" r '
        'JOIN "QuestionnaireRecordingSubject" s ON s."recordingId" = r."id" '
        f'WHERE s."artisanId" = {one} '
        'UNION SELECT m."id" FROM "MediaFile" m JOIN "ProductDocumentation" p ON p."id" = m."productId" '
        f'WHERE p."artisanId" = {one} '
        'UNION SELECT m."id" FROM "MediaFile" m JOIN "ToolArtisan" t ON t."toolId" = m."toolId" '
        f'WHERE t."artisanId" = {one}',
        *bind.values,
    )
    return sorted({str(row["id"]) for row in rows if row.get("id")})


async def scope_media(scope: Scope) -> list[str]:
    bind = Bind()
    rows = await db.query_raw(f'SELECT m."id" FROM "MediaFile" m WHERE {clause(scope, bind)}', *bind.values)
    return sorted({str(row["id"]) for row in rows if row.get("id")})


async def withdraw(media_ids: Iterable[str]) -> None:
    ids = sorted({str(m) for m in media_ids if m})
    if not ids:
        return
    cited = [str(row["id"]) for row in await db.query_raw(CITING_ANSWERS_SQL, answers.DELETED, ids)]
    await db.execute_raw(STALE_REPORTS_SQL, cited, ids)
    for answer_id in cited:
        await answers.tombstone(answer_id)
    await db.execute_raw(MACHINE_SUGGESTIONS_SQL, SUGGESTION, MACHINE_STATUSES, ids)


async def _withdraw_unsendable(candidates: list[str]) -> None:
    allowed, _ = await retrieval.consented(candidates)
    still_sent = set(allowed)
    await withdraw(m for m in candidates if m not in still_sent)


async def after_artisan_refused(artisan_id: str) -> None:
    await _withdraw_unsendable(await artisan_media(artisan_id))


async def after_scope_refused(scope: Scope) -> None:
    await _withdraw_unsendable(await scope_media(scope))


async def after_recording_refused(media_id: str) -> None:
    await withdraw([media_id])
