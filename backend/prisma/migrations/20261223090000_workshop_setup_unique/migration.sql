WITH ranked AS (
  SELECT a."id", row_number() OVER (PARTITION BY a."workshopId" ORDER BY a."createdAt", a."id") AS n
  FROM "Artisan" a
  WHERE a."isPlaceholder" AND a."workshopId" IS NOT NULL
)
UPDATE "Artisan" SET "isPlaceholder" = false WHERE "id" IN (SELECT "id" FROM ranked WHERE n > 1);

WITH ranked AS (
  SELECT b."id",
    row_number() OVER (
      PARTITION BY b."workshopId"
      ORDER BY (q."id" IS NOT NULL AND q."isActive" AND q."deletedAt" IS NULL) DESC, b."createdAt", b."questionnaireId"
    ) AS n
  FROM "QuestionnaireBinding" b
  LEFT JOIN "Questionnaire" q ON q."id" = b."questionnaireId"
  WHERE b."isPrimary" AND b."workshopId" IS NOT NULL
)
UPDATE "QuestionnaireBinding" SET "isPrimary" = false WHERE "id" IN (SELECT "id" FROM ranked WHERE n > 1);

CREATE UNIQUE INDEX IF NOT EXISTS "Artisan_workshopId_placeholder_key" ON "Artisan"("workshopId") WHERE "isPlaceholder";

CREATE UNIQUE INDEX IF NOT EXISTS "QuestionnaireBinding_workshopId_primary_key" ON "QuestionnaireBinding"("workshopId") WHERE "isPrimary" AND "workshopId" IS NOT NULL;
