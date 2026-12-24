from __future__ import annotations

import argparse
import asyncio
import json
import pathlib
import sys
from datetime import UTC, datetime
from typing import Any

from app.core.db import connect_db, db, disconnect_db
from app.services import consent_gate, transcript_insights as insights, transcript_store as store
from prisma import Json
from scripts.import_transcript_insights import fingerprint

TURNS = (
    ("speaker_0", "en", "ALREADY_ENGLISH", "Please tell us how the block is made.", None),
    ("speaker_1", "hi", "TRANSLATED", "यह ठप्पा शीशम की लकड़ी से 3 दिन में बनता है।", "This block is made from sheesham wood in 3 days."),
    ("speaker_1", "hi", "TRANSLATED", "Colour के लिए हम indigo और harda use करते हैं।", "For colour we use indigo and harda."),
)
CASES = ("write", "write", "edited", "changed", "transcript_changed", "queued", "consent", "quote_missing")
EXPECTED_FIRST = {"write": 2, "edited": 1, "changed": 1, "transcript_changed": 1, "queued": 1, "consent": 1, "quote_missing": 1}


async def seed_recording(number: int, uploader_id: str) -> tuple[Any, Any, list[Any]]:
    text = "\n\n".join(t[3] for t in TURNS)
    media = await db.mediafile.create(
        data={
            "originalFilename": f"rehearsal-{number}.m4a", "mediaType": "AUDIO", "mimeType": "audio/mp4",
            "sizeBytes": 1024, "bucket": "rehearsal", "objectKey": f"rehearsal/{number}.m4a",
            "transcriptText": text, "transcriptStatus": "COMPLETED", "uploadedById": uploader_id,
        }
    )
    version = await db.transcriptversion.create(
        data={"mediaFileId": media.id, "version": 1, "translationStatus": "COMPLETED", "turnCount": len(TURNS)}
    )
    for position, (speaker, language, status, original, english) in enumerate(TURNS):
        await db.transcriptturn.create(
            data={
                "versionId": version.id, "mediaFileId": media.id, "position": position, "speakerKey": speaker,
                "language": language, "machineText": original, "machineEnglish": english, "translationStatus": status,
            }
        )
    insight = await db.transcriptinsight.create(
        data={
            "mediaFileId": media.id, "version": 1, "sourceHash": insights.media_source_hash(media),
            "sourceLanguage": "hi", "summaryLines": ["An older summary."], "quotes": Json([]),
            "translationStatus": "COMPLETED", "translationText": None, "provider": "earlier", "modelId": "earlier",
            "promptVersion": "earlier", "generated": Json({}), "generatedAt": datetime.now(UTC),
        }
    )
    return media, insight, await store.turns_of(version.id)


def plan_entry(media: Any, insight: Any, turn_rows: list[Any], case: str) -> dict[str, Any]:
    quoted = turn_rows[1]
    original = "शीशम की लकड़ी" if case != "quote_missing" else "यह वाक्य कहीं नहीं है"
    return {
        "mediaId": media.id, "insightId": insight.id, "insightVersion": insight.version,
        "versionId": quoted.versionId, "fingerprint": fingerprint(turn_rows), "primaryLanguage": "hi",
        "summaryLines": [f"The artisan makes the block from sheesham wood in 3 days ({case}).", "Indigo and harda give the colour."],
        "quotes": [{"turnId": quoted.id, "original": original, "english": "sheesham wood"}],
    }


async def diverge(case: str, media: Any, insight: Any, turn_rows: list[Any], uploader_id: str) -> None:
    if case == "edited":
        await db.transcriptinsight.update(where={"id": insight.id}, data={"editedAt": datetime.now(UTC), "editedById": uploader_id})
    elif case == "changed":
        await db.transcriptinsight.update(where={"id": insight.id}, data={"supersededAt": datetime.now(UTC)})
        await db.transcriptinsight.create(
            data={
                "mediaFileId": media.id, "version": 2, "sourceHash": insight.sourceHash, "summaryLines": ["Newer."],
                "quotes": Json([]), "translationStatus": "COMPLETED", "provider": "earlier", "modelId": "earlier",
                "promptVersion": "earlier", "generated": Json({}), "generatedAt": datetime.now(UTC),
            }
        )
    elif case == "transcript_changed":
        await db.transcriptturn.update(where={"id": turn_rows[2].id}, data={"editedEnglish": "For colour we use indigo."})
    elif case == "queued":
        await db.mediaprocessingjob.create(data={"jobType": insights.JOB_TYPE, "status": "QUEUED", "mediaFileId": media.id})
    elif case == "consent":
        await consent_gate.record_recording_consent(media.id, state="REFUSED", actor_id=uploader_id)


async def seed(plan_path: pathlib.Path, uploader_email: str) -> None:
    uploader = await db.user.find_unique(where={"email": uploader_email})
    if uploader is None:
        raise SystemExit(f"no user {uploader_email}; run scripts/seed_admin.py first")
    entries = []
    for number, case in enumerate(CASES, start=1):
        media, insight, turn_rows = await seed_recording(number, uploader.id)
        entries.append(plan_entry(media, insight, turn_rows, case))
        await diverge(case, media, insight, turn_rows, uploader.id)
    plan = {"provider": "rehearsal-provider", "modelId": "rehearsal-model", "insights": entries}
    plan_path.write_text(json.dumps(plan, ensure_ascii=False), encoding="utf-8")
    print(f"seeded {len(entries)} recordings; expected first plan: {EXPECTED_FIRST}")


async def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Seed an empty database for a summary import rehearsal.")
    parser.add_argument("--plan", required=True, type=pathlib.Path)
    parser.add_argument("--uploader", required=True, help="email of a seeded user")
    args = parser.parse_args(argv)
    await connect_db()
    try:
        await seed(args.plan, args.uploader)
    finally:
        await disconnect_db()
    return 0


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
