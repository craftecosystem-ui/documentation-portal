CREATE TABLE "FieldVoiceChange" (
    "xid" BIGINT NOT NULL DEFAULT (pg_current_xact_id())::text::bigint,
    "at" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "FieldVoiceChange_pkey" PRIMARY KEY ("xid")
);

CREATE TABLE "FieldVoiceGoneMark" (
    "id" INTEGER NOT NULL DEFAULT 1,
    "watermark" BIGINT,
    "resets" INTEGER NOT NULL DEFAULT 0,
    "passedAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "FieldVoiceGoneMark_pkey" PRIMARY KEY ("id")
);

CREATE OR REPLACE FUNCTION field_voice_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO "FieldVoiceChange" DEFAULT VALUES ON CONFLICT ("xid") DO NOTHING;
    RETURN NULL;
END;
$$;

DO $$
DECLARE
    watched CONSTANT jsonb := '{
        "FieldVoiceItem": null,
        "MediaFile": ["id", "removedAt", "status", "artisanId", "questionnaireInterviewId", "productId", "toolId"],
        "QuestionnaireRecording": null,
        "QuestionnaireRecordingSubject": null,
        "QuestionnaireInterview": ["id", "deletedAt", "mergedIntoId", "designWorkshopId"],
        "QuestionnaireInterviewArtisan": null,
        "Artisan": ["id"],
        "ArtisanMerge": null,
        "ArtisanSharingConsent": null,
        "ProductDocumentation": ["id", "artisanId"],
        "ToolDocumentation": ["id"],
        "ToolArtisan": null,
        "Process": ["id"],
        "ProcessStep": ["id"],
        "Workshop": ["id"],
        "User": ["id"],
        "DesignWorkshop": null,
        "DwStageEntry": ["id", "deletedAt", "designWorkshopId"],
        "Consent": null
    }';
    tbl text;
    cols jsonb;
    upd text;
BEGIN
    FOR tbl, cols IN SELECT key, value FROM jsonb_each(watched) LOOP
        IF to_regclass(format('%I', tbl)) IS NULL THEN
            CONTINUE;
        END IF;
        upd := 'UPDATE';
        IF jsonb_typeof(cols) = 'array' THEN
            SELECT coalesce('UPDATE OF ' || string_agg(format('%I', c.name), ', '), 'UPDATE')
              INTO upd
              FROM jsonb_array_elements_text(cols) AS c(name)
             WHERE EXISTS (
                   SELECT 1 FROM information_schema.columns
                    WHERE table_schema = current_schema() AND table_name = tbl AND column_name = c.name
             );
        END IF;
        EXECUTE format('DROP TRIGGER IF EXISTS field_voice_change ON %I', tbl);
        EXECUTE format(
            'CREATE TRIGGER field_voice_change AFTER INSERT OR %s OR DELETE OR TRUNCATE ON %I '
            'FOR EACH STATEMENT EXECUTE FUNCTION field_voice_change()',
            upd, tbl
        );
    END LOOP;
END;
$$;
