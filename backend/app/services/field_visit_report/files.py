from __future__ import annotations

import hashlib
import logging
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from datetime import datetime
from typing import Any

from botocore.exceptions import BotoCoreError, ClientError

from app.services import naming, s3
from app.services.artisan_card_pdf import scale_photo
from app.services.field_visit_report.document import Pictures
from app.services.field_visit_report.people import Photo
from app.services.report_docx import probe_image_size, render_docx
from app.services.report_model import ImageRef, ReportDocument
from app.services.report_pdf import page_count, render_pdf

logger = logging.getLogger(__name__)

PDF = "pdf"
DOCX = "docx"
FORMATS = (PDF, DOCX)
MIME = {
    PDF: "application/pdf",
    DOCX: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
}
WHAT = "Field-Visit-Report"
PHOTO_MAX_BYTES = 15 * 1024 * 1024
LOAD_WORKERS = 4
LINK_SECONDS = 300


@dataclass(frozen=True)
class Rendered:
    pdf: bytes
    docx: bytes
    pages: int | None
    dropped: tuple[str, ...]

    @property
    def checksum(self) -> str:
        return hashlib.sha256(self.pdf).hexdigest()


def storage_key(workshop_id: str, report_id: str, fmt: str) -> str:
    return f"reports/workshops/{workshop_id}/{report_id}.{fmt}"


def file_name(workshop: dict[str, Any], at: datetime) -> str:
    place = naming.place_field(workshop.get("village"), workshop.get("district"), workshop.get("state"))
    crafts = workshop.get("crafts") or []
    return naming.export_filename(
        "Workshop",
        WHAT,
        PDF,
        at=at,
        place=place or workshop.get("place") or None,
        craft=crafts[0] if crafts else None,
        subject=workshop.get("title") or None,
    )


def name_for(pdf_name: str, fmt: str) -> str:
    stem, _ext = naming.split_extension(pdf_name)
    return f"{stem}.{fmt}"


def _load(key: str) -> bytes | None:
    try:
        data = s3.get_object_bytes(key, max_bytes=PHOTO_MAX_BYTES)
    except (s3.ObjectTooLarge, BotoCoreError, ClientError) as exc:
        logger.info("field visit report: a photo was left out (%s)", type(exc).__name__)
        return None
    return scale_photo(data)


def _refs(photos: list[Photo], blobs: dict[str, bytes]) -> dict[str, ImageRef]:
    out: dict[str, ImageRef] = {}
    for photo in photos:
        data = blobs.get(photo.object_key)
        size = probe_image_size(data) if data else None
        if size is not None:
            out[photo.media_id] = ImageRef(photo.object_key, size[0], size[1], mime_type="image/jpeg")
    return out


def load_pictures(photos: list[Photo], portraits: dict[str, Photo]) -> tuple[Pictures, dict[str, bytes]]:
    wanted = list(dict.fromkeys([p.object_key for p in photos] + [p.object_key for p in portraits.values()]))
    with ThreadPoolExecutor(max_workers=LOAD_WORKERS) as pool:
        loaded = dict(zip(wanted, pool.map(_load, wanted), strict=True))
    blobs = {k: v for k, v in loaded.items() if v}
    photo_refs = _refs(photos, blobs)
    face_refs = _refs(list(portraits.values()), blobs)
    pictures = Pictures(
        photos=tuple((photo_refs[p.media_id], p.caption) for p in photos if p.media_id in photo_refs),
        portraits={a: face_refs[p.media_id] for a, p in portraits.items() if p.media_id in face_refs},
    )
    return pictures, blobs


def render(document: ReportDocument, blobs: dict[str, bytes]) -> Rendered:
    def loader(ref: ImageRef) -> bytes | None:
        return blobs.get(ref.source)

    pdf, dropped_pdf = render_pdf(document, loader)
    docx, dropped_docx = render_docx(document, loader)
    return Rendered(pdf, docx, page_count(pdf), tuple(sorted(set(dropped_pdf) | set(dropped_docx))))


def upload(workshop_id: str, report_id: str, rendered: Rendered) -> None:
    s3.put_object_bytes(storage_key(workshop_id, report_id, PDF), rendered.pdf, mime_type=MIME[PDF])
    s3.put_object_bytes(storage_key(workshop_id, report_id, DOCX), rendered.docx, mime_type=MIME[DOCX])


def link(row: Any, fmt: str) -> str:
    return s3.presign_get_url(
        storage_key(row.workshopId, row.id, fmt),
        filename=name_for(str(row.fileName), fmt),
        mime_type=MIME[fmt],
        expires_in=LINK_SECONDS,
    )
