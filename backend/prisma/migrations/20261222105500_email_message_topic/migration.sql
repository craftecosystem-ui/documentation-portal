ALTER TABLE "EmailMessage" ADD COLUMN IF NOT EXISTS "topic" TEXT;

CREATE INDEX IF NOT EXISTS "EmailMessage_topic_createdAt_idx" ON "EmailMessage"("topic", "createdAt");
