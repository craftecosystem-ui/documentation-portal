CREATE INDEX CONCURRENTLY IF NOT EXISTS "TranscriptTurn_archive_tsv_idx" ON "TranscriptTurn"
  USING gin ((to_tsvector('english'::regconfig, coalesce("editedText", "machineText") || ' ' || coalesce("editedEnglish", "machineEnglish", ''))));
