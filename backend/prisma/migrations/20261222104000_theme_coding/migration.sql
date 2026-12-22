CREATE TYPE "QueuedJobStatus" AS ENUM ('QUEUED', 'RUNNING', 'DONE', 'FAILED');

CREATE TYPE "ThemeScope" AS ENUM ('REPOSITORY', 'WORKSHOP', 'DESIGN_WORKSHOP', 'CRAFT');

CREATE TYPE "ThemeTagOrigin" AS ENUM ('RESEARCHER', 'SUGGESTION');

CREATE TYPE "ThemeTagStatus" AS ENUM ('SUGGESTED', 'ACCEPTED', 'REJECTED');

CREATE TABLE IF NOT EXISTS "ThemeCodebook" (
    "id" TEXT NOT NULL,
    "title" TEXT NOT NULL,
    "description" TEXT,
    "scope" "ThemeScope" NOT NULL,
    "scopeId" TEXT,
    "seedQuestionnaireId" TEXT,
    "createdById" TEXT,
    "archivedAt" TIMESTAMP(3),
    "version" INTEGER NOT NULL DEFAULT 0,
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updatedAt" TIMESTAMP(3) NOT NULL,

    CONSTRAINT "ThemeCodebook_pkey" PRIMARY KEY ("id")
);

CREATE TABLE IF NOT EXISTS "Theme" (
    "id" TEXT NOT NULL,
    "codebookId" TEXT NOT NULL,
    "parentId" TEXT,
    "name" TEXT NOT NULL,
    "description" TEXT,
    "colour" TEXT,
    "sortOrder" INTEGER NOT NULL DEFAULT 0,
    "sourceSectionId" TEXT,
    "createdById" TEXT,
    "retiredAt" TIMESTAMP(3),
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updatedAt" TIMESTAMP(3) NOT NULL,

    CONSTRAINT "Theme_pkey" PRIMARY KEY ("id")
);

CREATE TABLE IF NOT EXISTS "ThemeSuggestionRun" (
    "id" TEXT NOT NULL,
    "codebookId" TEXT NOT NULL,
    "mediaFileIds" TEXT[] DEFAULT ARRAY[]::TEXT[],
    "status" "QueuedJobStatus" NOT NULL DEFAULT 'QUEUED',
    "suggested" INTEGER NOT NULL DEFAULT 0,
    "withheld" INTEGER NOT NULL DEFAULT 0,
    "model" TEXT,
    "costUsd" DOUBLE PRECISION NOT NULL DEFAULT 0,
    "error" TEXT,
    "attempts" INTEGER NOT NULL DEFAULT 0,
    "runAfter" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "lockedAt" TIMESTAMP(3),
    "lockedBy" TEXT,
    "clientKey" TEXT,
    "requestedById" TEXT,
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "startedAt" TIMESTAMP(3),
    "finishedAt" TIMESTAMP(3),
    "updatedAt" TIMESTAMP(3) NOT NULL,

    CONSTRAINT "ThemeSuggestionRun_pkey" PRIMARY KEY ("id")
);

CREATE TABLE IF NOT EXISTS "ThemeTag" (
    "id" TEXT NOT NULL,
    "themeId" TEXT NOT NULL,
    "origin" "ThemeTagOrigin" NOT NULL,
    "status" "ThemeTagStatus" NOT NULL,
    "mediaFileId" TEXT,
    "versionId" TEXT,
    "startTurnId" TEXT,
    "endTurnId" TEXT,
    "startMs" INTEGER,
    "endMs" INTEGER,
    "quote" TEXT,
    "answerId" TEXT,
    "answerRevisionId" TEXT,
    "suggestionRunId" TEXT,
    "confidence" DOUBLE PRECISION,
    "rationale" TEXT,
    "note" TEXT,
    "createdById" TEXT,
    "decidedById" TEXT,
    "decidedAt" TIMESTAMP(3),
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updatedAt" TIMESTAMP(3) NOT NULL,

    CONSTRAINT "ThemeTag_pkey" PRIMARY KEY ("id")
);

CREATE INDEX IF NOT EXISTS "ThemeCodebook_scope_scopeId_idx" ON "ThemeCodebook"("scope", "scopeId");

CREATE INDEX IF NOT EXISTS "ThemeCodebook_seedQuestionnaireId_idx" ON "ThemeCodebook"("seedQuestionnaireId");

CREATE INDEX IF NOT EXISTS "ThemeCodebook_createdById_idx" ON "ThemeCodebook"("createdById");

CREATE INDEX IF NOT EXISTS "Theme_parentId_idx" ON "Theme"("parentId");

CREATE INDEX IF NOT EXISTS "Theme_createdById_idx" ON "Theme"("createdById");

CREATE INDEX IF NOT EXISTS "ThemeSuggestionRun_codebookId_createdAt_idx" ON "ThemeSuggestionRun"("codebookId", "createdAt");

CREATE INDEX IF NOT EXISTS "ThemeSuggestionRun_status_runAfter_createdAt_idx" ON "ThemeSuggestionRun"("status", "runAfter", "createdAt");

CREATE INDEX IF NOT EXISTS "ThemeTag_themeId_status_idx" ON "ThemeTag"("themeId", "status");

CREATE INDEX IF NOT EXISTS "ThemeTag_mediaFileId_idx" ON "ThemeTag"("mediaFileId");

CREATE INDEX IF NOT EXISTS "ThemeTag_versionId_idx" ON "ThemeTag"("versionId");

CREATE INDEX IF NOT EXISTS "ThemeTag_startTurnId_idx" ON "ThemeTag"("startTurnId");

CREATE INDEX IF NOT EXISTS "ThemeTag_endTurnId_idx" ON "ThemeTag"("endTurnId");

CREATE INDEX IF NOT EXISTS "ThemeTag_answerId_idx" ON "ThemeTag"("answerId");

CREATE INDEX IF NOT EXISTS "ThemeTag_answerRevisionId_idx" ON "ThemeTag"("answerRevisionId");

CREATE INDEX IF NOT EXISTS "ThemeTag_suggestionRunId_idx" ON "ThemeTag"("suggestionRunId");

CREATE INDEX IF NOT EXISTS "ThemeTag_createdById_idx" ON "ThemeTag"("createdById");

CREATE INDEX IF NOT EXISTS "ThemeTag_decidedById_idx" ON "ThemeTag"("decidedById");

CREATE INDEX IF NOT EXISTS "ThemeTag_status_createdAt_idx" ON "ThemeTag"("status", "createdAt");

CREATE UNIQUE INDEX IF NOT EXISTS "Theme_codebookId_name_key" ON "Theme"("codebookId", "name");

CREATE UNIQUE INDEX IF NOT EXISTS "ThemeSuggestionRun_requestedById_clientKey_key" ON "ThemeSuggestionRun"("requestedById", "clientKey");

ALTER TABLE "ThemeCodebook" ADD CONSTRAINT "ThemeCodebook_seedQuestionnaireId_fkey" FOREIGN KEY ("seedQuestionnaireId") REFERENCES "Questionnaire"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "ThemeCodebook" ADD CONSTRAINT "ThemeCodebook_createdById_fkey" FOREIGN KEY ("createdById") REFERENCES "User"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "Theme" ADD CONSTRAINT "Theme_codebookId_fkey" FOREIGN KEY ("codebookId") REFERENCES "ThemeCodebook"("id") ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "Theme" ADD CONSTRAINT "Theme_parentId_fkey" FOREIGN KEY ("parentId") REFERENCES "Theme"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "Theme" ADD CONSTRAINT "Theme_createdById_fkey" FOREIGN KEY ("createdById") REFERENCES "User"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "ThemeSuggestionRun" ADD CONSTRAINT "ThemeSuggestionRun_codebookId_fkey" FOREIGN KEY ("codebookId") REFERENCES "ThemeCodebook"("id") ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "ThemeSuggestionRun" ADD CONSTRAINT "ThemeSuggestionRun_requestedById_fkey" FOREIGN KEY ("requestedById") REFERENCES "User"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "ThemeTag" ADD CONSTRAINT "ThemeTag_themeId_fkey" FOREIGN KEY ("themeId") REFERENCES "Theme"("id") ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "ThemeTag" ADD CONSTRAINT "ThemeTag_mediaFileId_fkey" FOREIGN KEY ("mediaFileId") REFERENCES "MediaFile"("id") ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "ThemeTag" ADD CONSTRAINT "ThemeTag_versionId_fkey" FOREIGN KEY ("versionId") REFERENCES "TranscriptVersion"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "ThemeTag" ADD CONSTRAINT "ThemeTag_startTurnId_fkey" FOREIGN KEY ("startTurnId") REFERENCES "TranscriptTurn"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "ThemeTag" ADD CONSTRAINT "ThemeTag_endTurnId_fkey" FOREIGN KEY ("endTurnId") REFERENCES "TranscriptTurn"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "ThemeTag" ADD CONSTRAINT "ThemeTag_suggestionRunId_fkey" FOREIGN KEY ("suggestionRunId") REFERENCES "ThemeSuggestionRun"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "ThemeTag" ADD CONSTRAINT "ThemeTag_createdById_fkey" FOREIGN KEY ("createdById") REFERENCES "User"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "ThemeTag" ADD CONSTRAINT "ThemeTag_decidedById_fkey" FOREIGN KEY ("decidedById") REFERENCES "User"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "ThemeTag" ADD CONSTRAINT "ThemeTag_answerId_fkey" FOREIGN KEY ("answerId") REFERENCES "QuestionnaireAnswer"("id") ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "ThemeTag" ADD CONSTRAINT "ThemeTag_answerRevisionId_fkey" FOREIGN KEY ("answerRevisionId") REFERENCES "QuestionnaireAnswerRevision"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "ThemeTag" ADD CONSTRAINT "ThemeTag_one_target_check" CHECK (("mediaFileId" IS NOT NULL) <> ("answerId" IS NOT NULL));

ALTER TABLE "ThemeCodebook" ENABLE ROW LEVEL SECURITY;

ALTER TABLE "Theme" ENABLE ROW LEVEL SECURITY;

ALTER TABLE "ThemeSuggestionRun" ENABLE ROW LEVEL SECURITY;

ALTER TABLE "ThemeTag" ENABLE ROW LEVEL SECURITY;
