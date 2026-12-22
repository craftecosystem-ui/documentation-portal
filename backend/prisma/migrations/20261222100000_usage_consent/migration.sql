CREATE TYPE "UsageConsent" AS ENUM ('NOT_RECORDED', 'GRANTED', 'REFUSED');

CREATE TYPE "UsageConsentBasis" AS ENUM ('REQUIRED_AT_SIGN_IN', 'OFFERED_IN_SETTINGS', 'PRETICKED_AT_SIGN_IN', 'UNASKED_DEFAULT');

ALTER TABLE "User" ADD COLUMN IF NOT EXISTS "usageConsent" "UsageConsent" NOT NULL DEFAULT 'NOT_RECORDED';

ALTER TABLE "User" ADD COLUMN IF NOT EXISTS "usageConsentAt" TIMESTAMP(3);

ALTER TABLE "User" ADD COLUMN IF NOT EXISTS "usageConsentBasis" "UsageConsentBasis";

ALTER TABLE "User" ADD COLUMN IF NOT EXISTS "usageConsentVersion" TEXT;

ALTER TABLE "UsageEvent" ADD COLUMN IF NOT EXISTS "consentBasis" TEXT;

CREATE TABLE IF NOT EXISTS "UsageConsentDecision" (
    "id" TEXT NOT NULL,
    "userId" TEXT NOT NULL,
    "decision" "UsageConsent" NOT NULL,
    "basis" "UsageConsentBasis" NOT NULL,
    "noticeVersion" TEXT NOT NULL,
    "note" TEXT,
    "recordedAt" TIMESTAMP(3),
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "UsageConsentDecision_pkey" PRIMARY KEY ("id")
);

CREATE INDEX IF NOT EXISTS "UsageConsentDecision_userId_createdAt_idx" ON "UsageConsentDecision"("userId", "createdAt");

ALTER TABLE "UsageConsentDecision" ADD CONSTRAINT "UsageConsentDecision_userId_fkey" FOREIGN KEY ("userId") REFERENCES "User"("id") ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "UsageConsentDecision" ENABLE ROW LEVEL SECURITY;
