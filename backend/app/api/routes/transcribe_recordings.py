from __future__ import annotations

import asyncio
from collections.abc import AsyncIterator
from typing import Any, Literal

from fastapi import APIRouter, Depends, HTTPException, Query, status
from fastapi.responses import RedirectResponse, StreamingResponse
from pydantic import Field

from app.core.db import db
from app.core.deps import get_current_user, require_admin
from app.schemas.common import APIModel
from app.services import naming, s3, transcribe_recordings as recordings
from app.services.pagination import normalize_pagination, page_payload
from app.services.records import contains

router = APIRouter(prefix="/transcribe-recordings", tags=["transcribe recordings"])

BATCH_MAX = 50
STATUSES: dict[str, dict[str, Any]] = {
    "ready": {"transcriptStatus": {"in": list(recordings.READY_STATUSES)}},
    "failed": recordings.FAILED,
    "silent": {"transcriptStatus": "EMPTY"},
    "waiting": {"NOT": [recordings.NO_JOB], "OR": [
        {"transcriptStatus": None},
        {"transcriptStatus": {"notIn": ["COMPLETED", "SKIPPED_DUPLICATE", "FAILED", "UNAVAILABLE", "EMPTY"]}},
    ]},
}


class CheckBody(APIModel):
    sha256: list[str] = Field(min_length=1, max_length=500)


class ChangeBody(APIModel):
    title: str | None = Field(default=None, max_length=200)
    private: bool | None = None


class AgainBody(APIModel):
    show: Literal["mine", "all"] = "mine"


class ShareBody(APIModel):
    userIds: list[str] = Field(min_length=1, max_length=200)


class LinkBody(APIModel):
    ids: list[str] = Field(min_length=1, max_length=BATCH_MAX)
    linkedRecordType: str = Field(min_length=1, max_length=60)
    linkedRecordId: str = Field(min_length=1, max_length=60)


async def right_holder(user: Any = Depends(get_current_user)) -> Any:
    await recordings.require_right(user)
    return user


async def _one(media_id: str, user: Any) -> dict[str, Any]:
    return (await recordings.view([await recordings.opened(media_id, user)], user))[0]


@router.get("")
async def list_recordings(
    user: Any = Depends(get_current_user),
    show: Literal["mine", "all", "shared", "bin"] = "mine",
    q: str | None = Query(None, max_length=200),
    state: Literal["ready", "failed", "silent", "waiting"] | None = None,
    page: int = Query(1, ge=1),
    pageSize: int = Query(20, ge=1, le=BATCH_MAX),
) -> dict[str, Any]:
    if show != "shared":
        await recordings.require_right(user)
    page, size, skip = normalize_pagination(page, pageSize)
    parts = [recordings.visible_where(user, mine=show == "mine", shared=show == "shared", in_bin=show == "bin")]
    found = await recordings.said(q.strip()) if q and len(q.strip()) > 1 else {}
    if q and q.strip():
        parts.append({"OR": [
            {"mediaFileId": {"in": sorted(found)}},
            {"title": contains(q.strip())},
            {"media": {"is": {"OR": [
                {"originalFilename": contains(q.strip())},
                {"uploadedBy": {"is": {"name": contains(q.strip())}}},
            ]}}},
        ]})
    if state:
        parts.append({"media": {"is": STATUSES[state]}})
    where = {"AND": parts}
    total = await db.transcriberecording.count(where=where)
    rows = await db.transcriberecording.find_many(
        where=where, include=recordings.INCLUDE, skip=skip, take=size,
        order=[{"media": {"createdAt": "desc"}}, {"mediaFileId": "asc"}],
    )
    return page_payload(await recordings.view(rows, user, found), total, page, size)


@router.post("/check")
async def check(body: CheckBody, user: Any = Depends(right_holder)) -> dict[str, Any]:
    return {"items": await recordings.already_here([h.lower() for h in body.sha256], user)}


@router.post("/retry", status_code=status.HTTP_202_ACCEPTED)
async def try_failed_again(body: AgainBody, user: Any = Depends(right_holder)) -> dict[str, int]:
    return {"count": await recordings.try_failed_again(user, mine=body.show == "mine")}


@router.post("/link")
async def link(body: LinkBody, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    ids = list(dict.fromkeys(body.ids))
    rows = [await recordings.opened(media_id, user, changing=True) for media_id in ids]
    await recordings.link(rows, body.linkedRecordType, body.linkedRecordId, user)
    return {"items": [await _one(media_id, user) for media_id in ids]}


@router.get("/zip")
async def download_several(
    ids: str = Query(..., max_length=4_000),
    files: str = Query(..., max_length=80),
    track: Literal["original", "english", "both"] = "both",
    user: Any = Depends(get_current_user),
) -> StreamingResponse:
    wanted = list(dict.fromkeys(part for part in ids.split(",") if part))
    kinds = list(dict.fromkeys(part for part in files.split(",") if part))
    if not wanted or len(wanted) > BATCH_MAX or not kinds or not set(kinds) <= set(recordings.FILE_KINDS):
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_CONTENT, detail=f"Choose at most {BATCH_MAX} recordings at a time."
        )
    rows = [await recordings.opened(media_id, user) for media_id in wanted]
    for row in rows:
        await recordings.note_download(row.mediaFileId, user, ", ".join(kinds))
    name = naming.file_name(entity="Recordings", ext="zip", date=naming.now_ist())
    return StreamingResponse(
        _zip(rows, kinds, track),
        media_type="application/zip",
        headers={"Content-Disposition": naming.content_disposition(name)},
    )


async def _zip(rows: list[Any], kinds: list[str], track: str) -> AsyncIterator[bytes]:
    from app.services import transcript_pipeline as pipeline
    from app.services.data_explorer import transcript_zip
    from app.services.data_explorer.zipstream import StreamingZip

    archive = StreamingZip()
    for row in rows:
        if "audio" in kinds:
            chunks = iter(archive.add_chunks(recordings.file_title(row), s3.iter_object(row.media.objectKey)))
            while (chunk := await asyncio.to_thread(next, chunks, None)) is not None:
                yield chunk
        formats = [kind for kind in kinds if kind != "audio"]
        if not formats:
            continue
        try:
            doc, context = await pipeline.render_doc(row.media)
        except pipeline.PipelineRefused:
            continue
        for fmt in formats:
            data = await asyncio.to_thread(transcript_zip.render_bytes, doc, fmt, track, True)
            yield archive.add_bytes(pipeline.download_name(row.media, context, fmt, track), data)
    yield await asyncio.to_thread(archive.close)


@router.get("/{media_id}")
async def read_one(media_id: str, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    return await _one(media_id, user)


@router.patch("/{media_id}")
async def change(media_id: str, body: ChangeBody, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    row = await recordings.opened(media_id, user, changing=True)
    if "title" in body.model_fields_set:
        await recordings.rename(row, body.title)
    if body.private is not None:
        await recordings.set_private(row, body.private)
    return await _one(media_id, user)


@router.delete("/{media_id}", status_code=status.HTTP_204_NO_CONTENT)
async def remove(media_id: str, forGood: bool = False, user: Any = Depends(get_current_user)) -> None:
    if forGood:
        await recordings.erase(await recordings.opened(media_id, user, changing=True, in_bin=True))
        return
    await recordings.remove(await recordings.opened(media_id, user, changing=True), user)


@router.post("/{media_id}/restore")
async def restore(media_id: str, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    await recordings.restore(await recordings.opened(media_id, user, changing=True, in_bin=True))
    return await _one(media_id, user)


@router.post("/{media_id}/unlink")
async def unlink(media_id: str, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    await recordings.unlink(await recordings.opened(media_id, user, changing=True))
    await recordings.name_again(media_id)
    return await _one(media_id, user)


@router.post("/{media_id}/shares")
async def share(media_id: str, body: ShareBody, user: Any = Depends(right_holder)) -> dict[str, Any]:
    await recordings.share(await recordings.opened(media_id, user), body.userIds, user)
    return await _one(media_id, user)


@router.delete("/{media_id}/shares/{user_id}")
async def unshare(media_id: str, user_id: str, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    await recordings.unshare(await recordings.opened(media_id, user), user_id, user)
    return await _one(media_id, user)


@router.get("/{media_id}/file")
async def download_file(media_id: str, user: Any = Depends(get_current_user)) -> RedirectResponse:
    row = await recordings.opened(media_id, user)
    url = await asyncio.to_thread(
        s3.presign_get_url, row.media.objectKey, filename=recordings.file_title(row), mime_type=row.media.mimeType
    )
    await recordings.note_download(media_id, user, "audio")
    return RedirectResponse(url, headers={"Cache-Control": "no-store"})


@router.get("/{media_id}/downloads")
async def history(media_id: str, user: Any = Depends(require_admin)) -> dict[str, Any]:
    await recordings.opened(media_id, user)
    return {"items": await recordings.downloads(media_id)}
