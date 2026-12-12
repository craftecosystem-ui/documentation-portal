import asyncio
import inspect
import math
from types import SimpleNamespace

import pytest
from fastapi import HTTPException

from app.api.routes import media as media_routes
from app.schemas.media import MediaCompleteRequest
from app.services import media_derivation, records

GOOD = {
    "method": "CLEAN_PHOTO",
    "engineVersion": "trace-engine 1.4.0",
    "params": {"denoise": "AUTO", "multiplier": 1.0},
    "sigmaYBefore": 7.5,
    "sigmaYAfter": 1.25,
    "flattened": False,
}


class FakeMedia:
    def __init__(self, rows):
        self.rows = rows

    async def find_unique(self, where):
        return next((row for row in self.rows if row.id == where["id"]), None)

    async def find_first(self, where):
        return next(
            (
                row
                for row in self.rows
                if getattr(row, "derivedFromId", None) == where["derivedFromId"]
            ),
            None,
        )

    async def find_many(self, where, order=None):
        wanted = set(where["derivedFromId"]["in"])
        found = [
            row
            for row in self.rows
            if getattr(row, "derivedFromId", None) in wanted
            and getattr(row, "removedAt", None) is None
        ]
        return sorted(found, key=lambda row: (row.createdAt, row.id), reverse=True)


def _row(media_id, **fields):
    base = {
        "id": media_id,
        "mediaType": "IMAGE",
        "mimeType": "image/jpeg",
        "uploadedById": "user-a",
        "removedAt": None,
        "derivedFromId": None,
        "derivation": None,
        "linkedRecordType": "product",
        "linkedRecordId": "product-1",
        "artisanId": "artisan-1",
        "craftId": None,
        "workshopId": "workshop-1",
        "designWorkshopId": None,
        "productId": "product-1",
        "toolId": None,
        "questionnaireInterviewId": None,
        "createdAt": 1,
    }
    base.update(fields)
    return SimpleNamespace(**base)


def _payload(**fields):
    body = {
        "originalFilename": "FieldRepository_Product_2026-12-11_Cleaned-Photo.jpg",
        "mediaType": "IMAGE",
        "mimeType": "image/jpeg",
        "sizeBytes": 2048,
        "objectKey": "media/user-b/0123456789abcdef0123456789abcdef/x.jpg",
        "derivedFromId": "orig",
        "derivation": dict(GOOD),
    }
    body.update(fields)
    return MediaCompleteRequest(**body)


def _use(monkeypatch, rows, readable=True):
    monkeypatch.setattr(media_derivation, "db", SimpleNamespace(mediafile=FakeMedia(rows)))

    async def allow(viewer, row):
        return readable

    monkeypatch.setattr(records, "media_readable", allow)


def _refused(coro):
    with pytest.raises(HTTPException) as caught:
        asyncio.run(coro)
    return caught.value


@pytest.mark.parametrize(
    "change",
    [
        {"method": "SHARPEN"},
        {"sigmaYBefore": math.nan},
        {"sigmaYBefore": None, "sigmaY_before": "noisy"},
    ],
)
def test_a_provenance_that_does_not_say_how_the_copy_was_made_is_refused(change):
    with pytest.raises(HTTPException) as caught:
        media_derivation.checked_derivation({**GOOD, **change})
    assert caught.value.status_code == 422
    assert caught.value.detail == media_derivation.PROVENANCE_REFUSAL


def test_a_provenance_without_its_original_is_refused(monkeypatch):
    _use(monkeypatch, [])
    refused = _refused(media_derivation.original_for(_payload(derivedFromId=None), None))
    assert (refused.status_code, refused.detail) == (422, media_derivation.NO_ORIGINAL)


def test_an_original_the_caller_cannot_open_is_forbidden(monkeypatch):
    _use(monkeypatch, [_row("orig")], readable=False)
    refused = _refused(media_derivation.original_for(_payload(), SimpleNamespace(id="user-b")))
    assert (refused.status_code, refused.detail) == (403, media_derivation.ORIGINAL_HIDDEN)


def test_an_original_with_a_cleaned_copy_cannot_be_deleted():
    copy = _row("copy", derivedFromId="orig")
    with pytest.raises(HTTPException) as caught:
        media_derivation.refuse_delete_with_copies(_row("orig", derivedCopies=[copy]))
    assert (caught.value.status_code, caught.value.detail) == (409, media_derivation.DELETE_REFUSAL)
    media_derivation.refuse_delete_with_copies(copy)
    media_derivation.refuse_delete_with_copies(_row("plain", derivedCopies=[]))
    blocked = Exception(
        "Foreign key constraint failed on the field: `MediaFile_derivedFromId_fkey (index)`"
    )
    assert media_derivation.blocked_by_copies(blocked)
    assert not media_derivation.blocked_by_copies(
        Exception("Foreign key constraint failed: `Other_mediaFileId_fkey`")
    )
    assert media_derivation.COPIES == {"derivedCopies": True}


def test_whoever_may_open_the_original_may_open_its_cleaned_copy():
    copy = {
        "uploadedById": "user-b",
        "derivation": {**GOOD, media_derivation.ORIGIN_KEY: "user-a"},
        "productId": "product-1",
    }
    assert records.media_url_allows(records.MediaUrlOwners({"user-a"}), copy)
    assert not records.media_url_allows(records.MediaUrlOwners({"user-c"}), copy)
    scoped = records.MediaUrlOwners({"user-c"}, {"user-a": frozenset({"product-1"})})
    assert records.media_url_allows(scoped, copy)
    elsewhere = records.MediaUrlOwners({"user-c"}, {"user-a": frozenset({"product-2"})})
    assert not records.media_url_allows(elsewhere, copy)


def test_completion_resolves_the_original_before_it_writes_anything():
    complete = getattr(media_routes, "_complete_old", None) or media_routes.complete_media_upload
    source = inspect.getsource(complete)
    resolved = source.find("media_derivation.original_for(payload, current_user)")
    assert resolved != -1
    assert (
        resolved
        < source.find("media_derivation.apply(data, *derived)")
        < source.find("db.mediafile.create(")
    )
    assert "*media_derivation.UPLOAD_FIELDS" in source
