CREATE TABLE IF NOT EXISTS "ArchiveAnswer" (
    "id" TEXT NOT NULL,
    "askedById" TEXT NOT NULL,
    "scopeKind" TEXT NOT NULL,
    "scopeId" TEXT,
    "scopeIds" TEXT[] DEFAULT ARRAY[]::TEXT[],
    "scopeLabel" TEXT NOT NULL DEFAULT '',
    "sectionId" TEXT,
    "question" TEXT NOT NULL,
    "status" TEXT NOT NULL DEFAULT 'QUEUED',
    "covered" BOOLEAN NOT NULL DEFAULT false,
    "answer" TEXT NOT NULL DEFAULT '',
    "citations" JSONB NOT NULL DEFAULT '[]',
    "sourceMediaIds" TEXT[] DEFAULT ARRAY[]::TEXT[],
    "recordingCount" INTEGER NOT NULL DEFAULT 0,
    "passageCount" INTEGER NOT NULL DEFAULT 0,
    "withheldCount" INTEGER NOT NULL DEFAULT 0,
    "truncated" BOOLEAN NOT NULL DEFAULT false,
    "retrieval" TEXT,
    "model" TEXT,
    "costUsd" DOUBLE PRECISION NOT NULL DEFAULT 0,
    "error" TEXT,
    "attempts" INTEGER NOT NULL DEFAULT 0,
    "runAfter" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "shared" BOOLEAN NOT NULL DEFAULT false,
    "startedAt" TIMESTAMP(3),
    "finishedAt" TIMESTAMP(3),
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updatedAt" TIMESTAMP(3) NOT NULL,

    CONSTRAINT "ArchiveAnswer_pkey" PRIMARY KEY ("id")
);

CREATE INDEX IF NOT EXISTS "ArchiveAnswer_askedById_createdAt_idx" ON "ArchiveAnswer"("askedById", "createdAt" DESC);

CREATE INDEX IF NOT EXISTS "ArchiveAnswer_scopeKind_scopeId_createdAt_idx" ON "ArchiveAnswer"("scopeKind", "scopeId", "createdAt" DESC);

CREATE INDEX IF NOT EXISTS "ArchiveAnswer_status_createdAt_idx" ON "ArchiveAnswer"("status", "createdAt");

ALTER TABLE "ArchiveAnswer" ADD CONSTRAINT "ArchiveAnswer_askedById_fkey" FOREIGN KEY ("askedById") REFERENCES "User"("id") ON DELETE CASCADE ON UPDATE CASCADE;

CREATE INDEX IF NOT EXISTS "TranscriptTurn_archive_tsv_idx" ON "TranscriptTurn"
  USING gin ((to_tsvector('english'::regconfig, coalesce("editedText", "machineText") || ' ' || coalesce("editedEnglish", "machineEnglish", ''))));

ALTER TABLE "ArchiveAnswer" ENABLE ROW LEVEL SECURITY;
