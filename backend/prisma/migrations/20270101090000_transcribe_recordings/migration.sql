ALTER TABLE "AccessRoster" ADD COLUMN "transcribeRecordings" BOOLEAN;

ALTER TABLE "MediaFile" ADD COLUMN "apart" BOOLEAN NOT NULL DEFAULT false;

CREATE TABLE "TranscribeRecording" (
    "mediaFileId" TEXT NOT NULL,
    "title" TEXT,
    "titleByPerson" BOOLEAN NOT NULL DEFAULT false,
    "private" BOOLEAN NOT NULL DEFAULT false,
    CONSTRAINT "TranscribeRecording_pkey" PRIMARY KEY ("mediaFileId"),
    CONSTRAINT "TranscribeRecording_mediaFileId_fkey" FOREIGN KEY ("mediaFileId") REFERENCES "MediaFile"("id") ON DELETE CASCADE ON UPDATE CASCADE
);

CREATE TABLE "TranscribeRecordingShare" (
    "mediaFileId" TEXT NOT NULL,
    "userId" TEXT NOT NULL,
    "sharedById" TEXT,
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT "TranscribeRecordingShare_pkey" PRIMARY KEY ("mediaFileId", "userId"),
    CONSTRAINT "TranscribeRecordingShare_mediaFileId_fkey" FOREIGN KEY ("mediaFileId") REFERENCES "TranscribeRecording"("mediaFileId") ON DELETE CASCADE ON UPDATE CASCADE,
    CONSTRAINT "TranscribeRecordingShare_userId_fkey" FOREIGN KEY ("userId") REFERENCES "User"("id") ON DELETE CASCADE ON UPDATE CASCADE,
    CONSTRAINT "TranscribeRecordingShare_sharedById_fkey" FOREIGN KEY ("sharedById") REFERENCES "User"("id") ON DELETE SET NULL ON UPDATE CASCADE
);

CREATE INDEX "TranscribeRecordingShare_userId_idx" ON "TranscribeRecordingShare"("userId");

CREATE TABLE "TranscribeRecordingDownload" (
    "id" TEXT NOT NULL,
    "mediaFileId" TEXT NOT NULL,
    "userId" TEXT,
    "what" TEXT NOT NULL,
    "createdAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT "TranscribeRecordingDownload_pkey" PRIMARY KEY ("id"),
    CONSTRAINT "TranscribeRecordingDownload_mediaFileId_fkey" FOREIGN KEY ("mediaFileId") REFERENCES "TranscribeRecording"("mediaFileId") ON DELETE CASCADE ON UPDATE CASCADE,
    CONSTRAINT "TranscribeRecordingDownload_userId_fkey" FOREIGN KEY ("userId") REFERENCES "User"("id") ON DELETE SET NULL ON UPDATE CASCADE
);

CREATE INDEX "TranscribeRecordingDownload_mediaFileId_createdAt_idx" ON "TranscribeRecordingDownload"("mediaFileId", "createdAt");

ALTER TABLE "TranscribeRecording" ENABLE ROW LEVEL SECURITY;

ALTER TABLE "TranscribeRecordingShare" ENABLE ROW LEVEL SECURITY;

ALTER TABLE "TranscribeRecordingDownload" ENABLE ROW LEVEL SECURITY;
