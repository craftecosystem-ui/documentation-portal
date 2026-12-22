ALTER TABLE "ThemeTag" DROP CONSTRAINT IF EXISTS "ThemeTag_answerId_fkey";

ALTER TABLE "ThemeTag" DROP CONSTRAINT IF EXISTS "ThemeTag_answerRevisionId_fkey";

ALTER TABLE "ThemeSuggestionRun" ADD COLUMN IF NOT EXISTS "doneMediaIds" TEXT[] DEFAULT ARRAY[]::TEXT[];

ALTER TABLE "ThemeSuggestionRun" ADD COLUMN IF NOT EXISTS "skippedMediaIds" TEXT[] DEFAULT ARRAY[]::TEXT[];

DELETE FROM "ThemeTag" t USING (
    SELECT "id", row_number() OVER (
        PARTITION BY "themeId", "mediaFileId", "startTurnId", "endTurnId"
        ORDER BY ("status" = 'ACCEPTED') DESC, "createdAt", "id"
    ) AS n
    FROM "ThemeTag"
    WHERE "mediaFileId" IS NOT NULL AND "startTurnId" IS NOT NULL AND "endTurnId" IS NOT NULL
) d
WHERE t."id" = d."id" AND d.n > 1;

DELETE FROM "ThemeTag" t USING (
    SELECT "id", row_number() OVER (
        PARTITION BY "themeId", "answerId"
        ORDER BY ("status" = 'ACCEPTED') DESC, "createdAt", "id"
    ) AS n
    FROM "ThemeTag"
    WHERE "answerId" IS NOT NULL
) d
WHERE t."id" = d."id" AND d.n > 1;

CREATE UNIQUE INDEX IF NOT EXISTS "ThemeTag_themeId_mediaFileId_startTurnId_endTurnId_key" ON "ThemeTag"("themeId", "mediaFileId", "startTurnId", "endTurnId");

CREATE UNIQUE INDEX IF NOT EXISTS "ThemeTag_themeId_answerId_key" ON "ThemeTag"("themeId", "answerId");
