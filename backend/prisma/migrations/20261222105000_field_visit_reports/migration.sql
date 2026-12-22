CREATE TABLE IF NOT EXISTS "FieldVisitReport" (
    "id" TEXT NOT NULL,
    "workshopId" TEXT NOT NULL,
    "status" "QueuedJobStatus" NOT NULL DEFAULT 'QUEUED',
    "questionnaireId" TEXT,
    "fileName" TEXT,
    "storageKey" TEXT,
    "fileSizeBytes" INTEGER,
    "pageCount" INTEGER,
    "checksumSha256" TEXT,
    "inputFingerprint" TEXT,
    "sections" JSONB,
    "coverage" JSONB,
    "warnings" TEXT[] DEFAULT ARRAY[]::TEXT[],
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

    CONSTRAINT "FieldVisitReport_pkey" PRIMARY KEY ("id")
);

CREATE INDEX IF NOT EXISTS "FieldVisitReport_workshopId_createdAt_idx" ON "FieldVisitReport"("workshopId", "createdAt");

CREATE INDEX IF NOT EXISTS "FieldVisitReport_status_runAfter_createdAt_idx" ON "FieldVisitReport"("status", "runAfter", "createdAt");

CREATE INDEX IF NOT EXISTS "FieldVisitReport_questionnaireId_idx" ON "FieldVisitReport"("questionnaireId");

CREATE UNIQUE INDEX IF NOT EXISTS "FieldVisitReport_requestedById_clientKey_key" ON "FieldVisitReport"("requestedById", "clientKey");

ALTER TABLE "FieldVisitReport" ADD CONSTRAINT "FieldVisitReport_workshopId_fkey" FOREIGN KEY ("workshopId") REFERENCES "Workshop"("id") ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "FieldVisitReport" ADD CONSTRAINT "FieldVisitReport_questionnaireId_fkey" FOREIGN KEY ("questionnaireId") REFERENCES "Questionnaire"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "FieldVisitReport" ADD CONSTRAINT "FieldVisitReport_requestedById_fkey" FOREIGN KEY ("requestedById") REFERENCES "User"("id") ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE "FieldVisitReport" ENABLE ROW LEVEL SECURITY;
