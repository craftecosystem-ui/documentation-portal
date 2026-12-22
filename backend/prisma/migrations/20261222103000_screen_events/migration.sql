CREATE TABLE IF NOT EXISTS "ScreenEvent" (
    "id" TEXT NOT NULL,
    "userId" TEXT,
    "screen" TEXT NOT NULL,
    "action" TEXT NOT NULL,
    "clientApp" TEXT NOT NULL,
    "appVersion" TEXT,
    "durationMs" INTEGER,
    "consentState" TEXT,
    "consentBasis" TEXT,
    "occurredAt" TIMESTAMP(3) NOT NULL,
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "ScreenEvent_pkey" PRIMARY KEY ("id")
);

CREATE INDEX IF NOT EXISTS "ScreenEvent_screen_occurredAt_idx" ON "ScreenEvent"("screen", "occurredAt");

CREATE INDEX IF NOT EXISTS "ScreenEvent_userId_occurredAt_idx" ON "ScreenEvent"("userId", "occurredAt");

ALTER TABLE "ScreenEvent" ADD CONSTRAINT "ScreenEvent_userId_fkey" FOREIGN KEY ("userId") REFERENCES "User"("id") ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE "ScreenEvent" ENABLE ROW LEVEL SECURITY;
