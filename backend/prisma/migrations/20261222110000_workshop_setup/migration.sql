ALTER TABLE "EmailMessage" ADD COLUMN IF NOT EXISTS "dedupeKey" TEXT;

ALTER TABLE "Artisan" ADD COLUMN IF NOT EXISTS "isPlaceholder" BOOLEAN NOT NULL DEFAULT false;

CREATE UNIQUE INDEX IF NOT EXISTS "EmailMessage_dedupeKey_key" ON "EmailMessage"("dedupeKey");
