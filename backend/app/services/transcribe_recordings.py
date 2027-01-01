from __future__ import annotations

import asyncio
import logging
import re
import subprocess
import time
from datetime import UTC, date, datetime, timedelta
from pathlib import PurePosixPath
from typing import Any

from fastapi import Depends, HTTPException, Request, status

from app.core.db import db
from app.core.deps import get_current_user
from app.questionnaire.live import is_live
from app.services import access_roster, media_mime, naming, transcript_portal
from app.transcription import ledger
from prisma import Json

logger = logging.getLogger(__name__)

BIN_DAYS = 30
NAME_STEM = 4
JOINING = frozenset({"a", "an", "and", "at", "by", "for", "from", "in", "near", "of", "on", "or", "the", "to", "with"})
TRY_AGAIN_MAX = 500
PURGE_EVERY_SECONDS = 60 * 60
LINK_COLUMNS = ("artisanId", "craftId", "workshopId", "productId", "toolId", "questionnaireInterviewId")
INCLUDE: dict[str, Any] = {
    "media": {"include": {"uploadedBy": True}},
    "shares": {"include": {"user": True, "sharedBy": True}},
}
NOT_FOUND = "This recording isn't here any more, or it isn't shared with you."
FILE_KINDS = ("audio", "txt", "md", "docx", "pdf", "xlsx", "srt", "vtt")
SHARED_KIND = "TRANSCRIBE_RECORDING_SHARED"
READY_KIND = "TRANSCRIBE_RECORDINGS_READY"
WAITED_EVERY_SECONDS = 60
READY_STATUSES = ("COMPLETED", "SKIPPED_DUPLICATE")
NO_JOB: dict[str, Any] = {
    "OR": [{"transcriptStatus": None}, {"transcriptStatus": "QUEUED"}],
    "processingJobs": {"none": {"jobType": "TRANSCRIPTION"}},
}
FAILED: dict[str, Any] = {"OR": [
    {"transcriptStatus": {"in": ["FAILED", "UNAVAILABLE"]}},
    NO_JOB,
    {"insights": {"none": {}}, "processingJobs": {"some": {"jobType": "TRANSCRIPT_INSIGHTS", "status": "FAILED"}}},
]}
MIME_OF_NAME = {
    ".m4a": "audio/mp4",
    ".mp3": "audio/mpeg",
    ".wav": "audio/wav",
    ".aac": "audio/aac",
    ".ogg": "audio/ogg",
    ".oga": "audio/ogg",
    ".opus": "audio/ogg",
    ".flac": "audio/flac",
    ".amr": "audio/amr",
    ".weba": "audio/webm",
    ".mp4": "video/mp4",
    ".m4v": "video/mp4",
    ".mov": "video/quicktime",
    ".webm": "video/webm",
    ".mkv": "video/x-matroska",
    ".3gp": "video/3gpp",
    ".avi": "video/x-msvideo",
}
_DAY = re.compile(r"(?<!\d)(20\d\d)[-_.]?(0[1-9]|1[0-2])[-_.]?(0[1-9]|[12]\d|3[01])(?!\d)")
_SAID_SQL = """
SELECT DISTINCT ON (t."mediaFileId") t."mediaFileId" AS "id", t."startMs" AS "startMs",
       CASE WHEN strpos(lower(w."text"), lower($1)) > 0 THEN w."text" ELSE w."english" END AS "text",
       CASE WHEN strpos(lower(w."text"), lower($1)) > 0 THEN nullif(w."english", w."text") END AS "english"
  FROM "TranscribeRecording" r
  JOIN "TranscriptTurn" t ON t."mediaFileId" = r."mediaFileId"
  JOIN "TranscriptVersion" v ON v."id" = t."versionId" AND v."supersededAt" IS NULL
 CROSS JOIN LATERAL (SELECT coalesce(t."editedText", t."machineText") AS "text",
                            coalesce(t."editedEnglish", t."machineEnglish") AS "english") w
 WHERE strpos(lower(w."text"), lower($1)) > 0 OR strpos(lower(w."english"), lower($1)) > 0
 ORDER BY t."mediaFileId", t."position"
"""
_WAITED_SQL = """
SELECT m."uploadedById" AS "who", count(DISTINCT m."id")::int AS "all",
       (count(DISTINCT m."id") FILTER (WHERE m."transcriptStatus" = ANY($2::text[])))::int AS "ready"
  FROM "TranscribeRecording" r
  JOIN "MediaFile" m ON m."id" = r."mediaFileId" AND m."removedAt" IS NULL
  JOIN "MediaProcessingJob" j ON j."mediaFileId" = m."id" AND j."jobType" = 'TRANSCRIPTION'
 WHERE j."status" IN ('COMPLETED', 'FAILED') AND j."completedAt" > (now() AT TIME ZONE 'UTC') - interval '7 days'
   AND j."completedAt" > coalesce(
         (SELECT max(n."createdAt") FROM "Notification" n WHERE n."userId" = m."uploadedById" AND n."kind" = $1), '-infinity')
   AND NOT EXISTS (
         SELECT 1 FROM "TranscribeRecording" r2 JOIN "MediaFile" m2 ON m2."id" = r2."mediaFileId"
          WHERE m2."uploadedById" = m."uploadedById" AND m2."removedAt" IS NULL AND (
                m2."createdAt" > (now() AT TIME ZONE 'UTC') - interval '2 minutes'
                OR EXISTS (SELECT 1 FROM "MediaProcessingJob" o WHERE o."mediaFileId" = m2."id"
                            AND o."jobType" IN ('TRANSCRIPTION', 'TRANSCRIPT_INSIGHTS')
                            AND o."status" IN ('QUEUED', 'PROCESSING'))))
 GROUP BY m."uploadedById"
"""

_last_purge = 0.0
_last_waited = 0.0


def not_found() -> HTTPException:
    return HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail=NOT_FOUND)


def forbidden(detail: str) -> HTTPException:
    return HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail=detail)


def conflict(detail: str) -> HTTPException:
    return HTTPException(status_code=status.HTTP_409_CONFLICT, detail=detail)


def may_change(user: Any, media: Any) -> bool:
    return transcript_portal.is_admin(user) or media.uploadedById == user.id


async def require_right(user: Any) -> None:
    if not await access_roster.transcribe_right(user):
        raise forbidden("You don't have the right to transcribe recordings. An administrator can give it to you.")


async def hidden_ids(rows: list[Any], viewer: Any) -> set[str]:
    asked = [str(row.id) for row in rows if not is_live(row)]
    if not asked:
        return set()
    found = await db.transcriberecording.find_many(
        where={"mediaFileId": {"in": asked}}, include={"media": True, "shares": True}
    )
    hidden = {str(row.id) for row in rows if getattr(row, "apart", False)} | {row.mediaFileId for row in found}
    if not viewer or not hidden:
        return hidden
    right = await access_roster.transcribe_right(viewer)
    return hidden - {row.mediaFileId for row in found if row.media.removedAt is None and _may_open(row, viewer, right)}


def _may_open(row: Any, viewer: Any, right: bool) -> bool:
    return (
        may_change(viewer, row.media)
        or (right and not row.private)
        or any(share.userId == viewer.id for share in row.shares or [])
    )


async def recording_gate(request: Request, user: Any = Depends(get_current_user)) -> None:
    media_id = request.path_params.get("media_id")
    if not media_id or request.method == "DELETE":
        return
    media = await db.mediafile.find_unique(where={"id": media_id})
    if media is None:
        return
    if media_id in await hidden_ids([media], user):
        raise not_found()
    if media.apart and request.method != "GET" and not may_change(user, media):
        raise forbidden("Only the uploader or an admin can change this recording.")


async def record_media_only(media_id: str) -> None:
    media = await db.mediafile.find_unique(where={"id": media_id})
    if media is not None and media.apart:
        raise not_found()


async def find(media_id: str) -> Any | None:
    return await db.transcriberecording.find_unique(where={"mediaFileId": media_id}, include=INCLUDE)


async def changeable(media_id: str, user: Any) -> Any | None:
    return await opened(media_id, user, changing=True) if await find(media_id) else None


async def opened(media_id: str, user: Any, *, changing: bool = False, in_bin: bool = False) -> Any:
    row = await find(media_id)
    if row is None or not _may_open(row, user, await access_roster.transcribe_right(user)):
        raise not_found()
    if (row.media.removedAt is not None) != in_bin:
        raise not_found()
    if changing and not may_change(user, row.media):
        raise forbidden("Only the uploader or an admin can change this recording.")
    return row


def visible_where(user: Any, *, mine: bool, shared: bool, in_bin: bool) -> dict[str, Any]:
    media: dict[str, Any] = {"removedAt": {"not": None} if in_bin else None}
    if shared:
        return {"media": {"is": media}, "shares": {"some": {"userId": user.id}}}
    if mine or (in_bin and not transcript_portal.is_admin(user)):
        return {"media": {"is": {**media, "uploadedById": user.id}}}
    where: dict[str, Any] = {"media": {"is": media}}
    if not transcript_portal.is_admin(user):
        where["OR"] = [
            {"private": False},
            {"media": {"is": {"uploadedById": user.id}}},
            {"shares": {"some": {"userId": user.id}}},
        ]
    return where


def original_stem(media: Any) -> str:
    return PurePosixPath(media.originalFilename or "Recording").stem or "Recording"


def shown_title(row: Any) -> str:
    return row.title or original_stem(row.media)


def file_stem(title: str) -> str:
    return re.sub(r'[\\/:*?"<>|\x00-\x1f]+', "-", title).strip(" .") or "Recording"


def file_title(row: Any) -> str:
    return f"{file_stem(shown_title(row))}{PurePosixPath(row.media.originalFilename or '').suffix.lower()}"


async def linked_names(rows: list[Any]) -> dict[tuple[str, str], str]:
    from app.api.routes.media import _relink_delegate
    from app.services.datareport.tables import NAME_FIELDS

    wanted: dict[str, set[str]] = {}
    for row in rows:
        if row.media.linkedRecordType and row.media.linkedRecordId:
            wanted.setdefault(row.media.linkedRecordType, set()).add(row.media.linkedRecordId)
    names: dict[tuple[str, str], str] = {}
    for kind, ids in wanted.items():
        delegate = _relink_delegate(kind)
        for record in await delegate.find_many(where={"id": {"in": sorted(ids)}}) if delegate else []:
            fields = NAME_FIELDS.get(type(record).__name__, ())
            names[kind, record.id] = next((str(v) for f in fields if (v := getattr(record, f, None))), "Untitled")
    return names


def _person(user: Any) -> dict[str, Any] | None:
    return {"id": user.id, "name": user.name or user.email} if user else None


def days_left(removed: datetime) -> int:
    return max(0, BIN_DAYS - (datetime.now(UTC) - removed).days)


async def said(words: str) -> dict[str, dict[str, Any]]:
    return {str(row.pop("id")): row for row in await db.query_raw(_SAID_SQL, words)}


async def view(rows: list[Any], user: Any, found: dict[str, dict[str, Any]] | None = None) -> list[dict[str, Any]]:
    from app.services import transcript_pipeline
    from app.transcription.languages import from_metadata as chosen_language
    from app.transcription.transcript import insight
    from app.transcription.transcript.turns import language_label, short_language

    media = [row.media for row in rows]
    transcripts = {item["mediaId"]: item for item in await transcript_pipeline.summary_items(media, user)}
    names = await linked_names(rows)
    out = []
    for row in rows:
        file = row.media
        transcript = transcripts.get(row.mediaFileId)
        if file.removedAt and transcript and transcript["status"] in insight.UNDER_WAY:
            transcript = None
        chosen = chosen_language(file.extraMetadata)
        chosen = None if chosen == "auto" else chosen
        code = chosen or short_language(file.transcriptLanguage)
        code = None if code == "auto" else code
        mine = may_change(user, file)
        kind, record = file.linkedRecordType, file.linkedRecordId
        out.append({
            "id": row.mediaFileId,
            "title": shown_title(row),
            "named": row.title is not None,
            "originalFilename": file.originalFilename,
            "mediaType": str(file.mediaType),
            "sizeBytes": int(file.sizeBytes or 0),
            "createdAt": file.createdAt.isoformat(),
            "removedAt": file.removedAt.isoformat() if file.removedAt else None,
            "daysLeft": days_left(file.removedAt) if file.removedAt else None,
            "foundIn": (found or {}).get(row.mediaFileId),
            "uploader": _person(file.uploadedBy),
            "private": row.private,
            "mayChange": mine,
            "language": {"code": code, "label": language_label(code), "detected": chosen is None} if code else None,
            "link": {"type": kind, "id": record, "name": names.get((kind, record), "Untitled")} if record else None,
            "shares": [
                {**(_person(share.user) or {}), "sharedBy": _person(share.sharedBy)}
                for share in row.shares or []
                if mine or share.sharedById == user.id
            ],
            "transcript": transcript,
        })
    return out


async def already_here(hashes: list[str], user: Any) -> dict[str, dict[str, Any]]:
    rows = await db.transcriberecording.find_many(
        where={"AND": [
            visible_where(user, mine=False, shared=False, in_bin=False),
            {"media": {"is": {"contentSha256": {"in": hashes}}}},
        ]},
        include=INCLUDE,
    )
    return {
        row.media.contentSha256: {"id": row.mediaFileId, "title": shown_title(row), "uploader": _person(row.media.uploadedBy)}
        for row in rows
    }


def day_in_name(name: str | None) -> str | None:
    for year, month, day in _DAY.findall(name or ""):
        try:
            said_on = date(int(year), int(month), int(day))
        except ValueError:
            continue
        if said_on <= naming.now_ist().date():
            return said_on.isoformat()
    return None


async def note_made_on(media_id: str, source_path: str | None) -> None:
    from app.transcription import audio

    row = await db.transcriberecording.find_unique(where={"mediaFileId": media_id}, include={"media": True})
    if row is None or not source_path:
        return
    try:
        made = await asyncio.to_thread(audio.probe_made_on, source_path)
    except (OSError, ValueError, subprocess.SubprocessError) as exc:
        logger.warning("the date inside recording %s could not be read (%s)", media_id, type(exc).__name__)
        return
    if made:
        metadata = {**(row.media.extraMetadata or {}), "madeOn": made}
        await db.mediafile.update(where={"id": media_id}, data={"extraMetadata": Json(metadata)})


def kind_from_name(data: dict[str, Any]) -> None:
    if media_mime.normalized_mime(data.get("mimeType")) not in {"", "application/octet-stream"}:
        return
    mime = MIME_OF_NAME.get(PurePosixPath(data.get("originalFilename") or "").suffix.lower())
    if mime:
        data["mimeType"] = mime
        data["mediaType"] = mime.split("/", 1)[0].upper()


def as_apart(data: dict[str, Any], sha256: str | None, *, private: bool) -> None:
    for column in (*LINK_COLUMNS, "linkedRecordType", "linkedRecordId"):
        data.pop(column, None)
    data.pop("recordedAt", None)
    kind_from_name(data)
    metadata = dict(data.get("extraMetadata") or {})
    metadata["madeOn"] = day_in_name(data.get("originalFilename"))
    data["extraMetadata"] = metadata
    data["apart"] = True
    data["contentSha256"] = sha256
    data["transcribeRecording"] = {"create": {"private": private}}


async def record_consent(media_id: str, actor_id: str) -> None:
    if not await ledger.current_states(db, ledger.RECORDING, [media_id]):
        await ledger.append(
            db, subject_type=ledger.RECORDING, subject_id=media_id, state="GRANTED",
            basis=ledger.VERBAL_RECORDED, actor_id=actor_id,
        )


async def is_private(media_id: str) -> bool:
    row = await db.transcriberecording.find_unique(where={"mediaFileId": media_id})
    return bool(row and row.private)


async def free_title(title: str, media_id: str) -> str:
    taken = {
        str(row.title).casefold()
        for row in await db.transcriberecording.find_many(
            where={"title": {"startswith": title}, "mediaFileId": {"not": media_id}}
        )
    }
    number = 1
    while naming.with_n(title, number).casefold() in taken:
        number += 1
    return naming.with_n(title, number)


def entity_of(kind: str | None, speakers: int) -> str:
    if kind == "group" and speakers > 2:
        return "Group-Interview"
    return "Interview" if kind in {"interview", "group"} and speakers > 1 else "Recording"


def _beside(name: str, others: list[str]) -> str:
    words = [w for w in naming.field_words(name, ascii_only=False) if len(w) > 1]
    kept = [w for w in words if not any(w[:NAME_STEM].casefold() == o[:NAME_STEM].casefold() for o in others)]
    while kept and kept[-1].casefold() in JOINING:
        kept.pop()
    while kept and kept[0].casefold() in JOINING:
        kept.pop(0)
    return " ".join(kept)


def subject_of(parts: dict[str, str], craft: str | None, place: str | None) -> str | None:
    others = naming.field_words(f"{craft or ''} {place or ''}", ascii_only=False)
    for part in ("technique", "topic") if craft else ("topic", "technique"):
        if rest := _beside(parts.get(part) or "", others):
            return rest
    return None


async def name_from_transcript(media_id: str, parts: dict[str, str] | None, *, speakers: int) -> None:
    from app.services import transcript_pipeline

    row = await db.transcriberecording.find_unique(where={"mediaFileId": media_id}, include={"media": True})
    if row is None or row.titleByPerson:
        return
    parts = parts or {}
    context = await transcript_pipeline.context_for(row.media)
    place = (context.get("district") or next(iter(context.get("states") or []), None)) or parts.get("place")
    craft = next((c["name"] for c in context.get("crafts") or []), None) or parts.get("craft")
    artisans = [a["name"] for a in context.get("artisans") or []]
    subject = (artisans[0] if len(artisans) == 1 else None) or subject_of(parts, craft, place)
    if not (place or craft or subject):
        return
    title = naming.session_title({
        "entity": entity_of(parts.get("kind"), speakers),
        "date": (row.media.extraMetadata or {}).get("madeOn"),
        "place": place,
        "craft": craft,
        "subject": subject,
    })
    await db.transcriberecording.update(
        where={"mediaFileId": media_id}, data={"title": await free_title(title, media_id)}
    )


async def name_again(media_id: str) -> None:
    from app.services import transcript_insights, transcript_store

    insight = await transcript_insights.current_insight(media_id)
    version = await transcript_store.current_version(media_id)
    if insight is not None and version is not None:
        await name_from_transcript(
            media_id, (insight.generated or {}).get("naming"), speakers=version.speakerCount or 0
        )


async def rename(row: Any, title: str | None) -> None:
    clean = " ".join(str(title or "").split())
    await db.transcriberecording.update(
        where={"mediaFileId": row.mediaFileId},
        data={"title": await free_title(clean, row.mediaFileId) if clean else None, "titleByPerson": True},
    )


async def set_private(row: Any, private: bool) -> None:
    if private and not row.media.apart:
        raise conflict("This recording is linked to a record. Unlink it before you make it private.")
    await db.transcriberecording.update(where={"mediaFileId": row.mediaFileId}, data={"private": private})
    if private:
        await db.transcriptcache.delete_many(where={"sha256": {"in": _sums(row.media)}})
        await db.transcriberecordingshare.delete_many(
            where={
                "mediaFileId": row.mediaFileId,
                "OR": [{"sharedById": None}, {"sharedById": {"not": row.media.uploadedById}}],
            }
        )


async def share(row: Any, user_ids: list[str], user: Any) -> None:
    from app.services import notifications

    if row.private and not may_change(user, row.media):
        raise forbidden("This recording is private. Only its uploader or an admin can share it.")
    have = {s.userId for s in row.shares or []} | {row.media.uploadedById}
    people = await db.user.find_many(where={"id": {"in": [i for i in user_ids if i not in have]}})
    for person in people:
        await db.transcriberecordingshare.create(
            data={"mediaFileId": row.mediaFileId, "userId": person.id, "sharedById": user.id}
        )
        await notifications.notify(
            person, SHARED_KIND, f"{user.name or 'Someone'} shared a recording with you",
            shown_title(row), f"/transcribe-recordings/{row.mediaFileId}",
        )


async def unshare(row: Any, user_id: str, user: Any) -> None:
    where: dict[str, Any] = {"mediaFileId": row.mediaFileId, "userId": user_id}
    if not may_change(user, row.media):
        where["sharedById"] = user.id
    if not await db.transcriberecordingshare.delete_many(where=where):
        raise not_found()


async def _refuse_a_take(media_id: str) -> None:
    if await db.questionnairerecording.find_unique(where={"mediaFileId": media_id}):
        raise conflict("This recording is filed as an answer in an interview. Take it out of the interview first.")


async def link(rows: list[Any], kind: str, record_id: str, user: Any) -> None:
    from app.api.routes.media import _relink_delegate, relink_data
    from app.schemas.media import MediaRelinkRequest
    from app.services.access import record_edit_privilege

    delegate = _relink_delegate(kind.lower())
    target = await delegate.find_unique(where={"id": record_id}) if delegate else None
    if target is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="This record isn't here any more.")
    if not await record_edit_privilege(target, user, kind.lower()):
        raise forbidden("You can link a recording only to a record you may edit.")
    if any(row.private for row in rows):
        raise conflict("A private recording can't be linked. Turn off Private first.")
    for row in rows:
        await _refuse_a_take(row.mediaFileId)
    wanted = MediaRelinkRequest(linkedRecordType=kind, linkedRecordId=record_id)
    changes = {row.mediaFileId: await relink_data(row.media, wanted, user) for row in rows}
    async with db.tx() as tx:
        for media_id, data in changes.items():
            chosen = {key: data[key] for key in ("linkedRecordType", "linkedRecordId")}
            free = {"id": media_id, "OR": [{"linkedRecordId": None}, chosen]}
            if not await tx.mediafile.update_many(where=free, data=chosen):
                raise conflict("A recording here is already linked to another record. Unlink it first.")
            await _set_apart(media_id, {**data, "apart": False}, client=tx)
    for media_id in changes:
        await name_again(media_id)


async def unlink(row: Any) -> None:
    await _refuse_a_take(row.mediaFileId)
    await _set_apart(
        row.mediaFileId,
        {"apart": True, "linkedRecordType": None, "linkedRecordId": None, **dict.fromkeys(LINK_COLUMNS)},
    )


async def _set_apart(media_id: str, data: dict[str, Any], *, client: Any = db) -> None:
    await client.mediafile.update_many(where={"OR": [{"id": media_id}, {"derivedFromId": media_id}]}, data=data)


async def remove(row: Any, user: Any) -> None:
    await _refuse_a_take(row.mediaFileId)
    now = datetime.now(UTC)
    await db.mediafile.update(where={"id": row.mediaFileId}, data={"removedAt": now, "removedById": user.id})
    await db.mediaprocessingjob.update_many(
        where={"mediaFileId": row.mediaFileId, "status": "QUEUED"},
        data={"status": "CANCELLED", "openKey": None, "completedAt": now},
    )


async def restore(row: Any) -> None:
    media = await db.mediafile.update(
        where={"id": row.mediaFileId}, data={"removedAt": None, "removedById": None}
    )
    if media.transcriptStatus == "QUEUED":
        await transcript_portal.requeue_transcription(media)


async def try_failed_again(user: Any, *, mine: bool) -> int:
    from app.services import transcript_pipeline

    rows = await db.transcriberecording.find_many(
        where={"AND": [visible_where(user, mine=mine, shared=False, in_bin=False), {"media": {"is": FAILED}}]},
        include={"media": True}, take=TRY_AGAIN_MAX,
    )
    count = 0
    for row in rows:
        if may_change(user, row.media) and (await transcript_portal.may_send(row.media))[0]:
            await transcript_pipeline.try_again(row.media, None)
            count += 1
    return count


async def tell_who_waited() -> None:
    from app.services import notifications

    global _last_waited
    if _last_waited and time.monotonic() - _last_waited < WAITED_EVERY_SECONDS:
        return
    _last_waited = time.monotonic()
    try:
        for row in await db.query_raw(_WAITED_SQL, READY_KIND, list(READY_STATUSES)):
            every, ready = int(row["all"]), int(row["ready"])
            if every == 1:
                title = "Your recording is ready" if ready else "Your recording needs a look"
            else:
                title = f"{ready} of {every} recordings are ready"
                if every > ready:
                    title += f", {every - ready} {'needs' if every - ready == 1 else 'need'} a look"
            await notifications.notify(str(row["who"]), READY_KIND, title, None, "/transcribe-recordings")
    except Exception:
        logger.exception("the uploaders could not be told that their recordings are through")


async def note_download(media_id: str, user: Any, what: str) -> None:
    if await db.transcriberecording.find_unique(where={"mediaFileId": media_id}):
        await db.transcriberecordingdownload.create(data={"mediaFileId": media_id, "userId": user.id, "what": what})


async def downloads(media_id: str) -> list[dict[str, Any]]:
    rows = await db.transcriberecordingdownload.find_many(
        where={"mediaFileId": media_id}, include={"user": True}, order={"createdAt": "desc"}, take=200
    )
    return [{"who": _person(r.user), "what": r.what, "at": r.createdAt.isoformat()} for r in rows]


def _sums(media: Any) -> list[str]:
    return sorted({str(s).lower() for s in (media.checksum, media.contentSha256) if s})


async def erase(row: Any) -> None:
    from app.services.s3 import delete_object

    files = await db.mediafile.find_many(where={"OR": [{"id": row.mediaFileId}, {"derivedFromId": row.mediaFileId}]})
    await db.transcriptcache.delete_many(where={"sha256": {"in": _sums(row.media)}})
    await db.mediafile.delete_many(where={"derivedFromId": row.mediaFileId})
    await db.mediafile.delete(where={"id": row.mediaFileId})
    for key in {key for file in files for key in (file.objectKey, file.cleanedObjectKey) if key}:
        if await db.mediafile.find_first(where={"objectKey": key}) is None:
            await asyncio.to_thread(delete_object, key)


async def purge_bin() -> None:
    global _last_purge
    if _last_purge and time.monotonic() - _last_purge < PURGE_EVERY_SECONDS:
        return
    _last_purge = time.monotonic()
    try:
        old = await db.transcriberecording.find_many(
            where={"media": {"is": {"removedAt": {"lt": datetime.now(UTC) - timedelta(days=BIN_DAYS)}}}},
            include={"media": True}, take=100,
        )
        for row in old:
            await erase(row)
    except Exception:
        logger.exception("the bin of the recordings could not be emptied")
