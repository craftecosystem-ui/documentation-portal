from __future__ import annotations

import asyncio
import io
from dataclasses import dataclass
from typing import Any

from app.core.db import db
from app.services import csv_safe, naming
from app.services.themes import cards, codebooks, matrix, scope as scopes
from app.services.themes.errors import invalid
from app.services.themes.tags import transcript_changed
from app.services.themes.wire import iso
from app.services.xlsx_report import build_report_workbook
from app.transcription.transcript.render import timestamp

FORMATS = ("xlsx", "csv")
WHAT = "Themes"
SHEET_COLOUR = "5B21B6"
COLUMNS = [
    "Theme",
    "Parent theme",
    "Kind",
    "Interview",
    "Recording",
    "Date",
    "Artisans",
    "Start",
    "End",
    "Quote or answer",
    "Question",
    "Section",
    "Origin",
    "Note",
    "Tagged by",
    "Decided by",
    "Decided on",
    "Transcript changed",
]
MEDIA_TYPES = {
    "xlsx": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "csv": "text/csv; charset=utf-8",
}


@dataclass(frozen=True)
class ThemeExport:
    body: bytes
    filename: str
    media_type: str


def _name(user: Any) -> str:
    return str(getattr(user, "name", "") or "").strip() if user is not None else ""


def _row(tag: Any, parents: dict[str, str], recordings: dict[str, Any], answers: dict[str, Any]) -> list[Any]:
    recording = recordings.get(tag.mediaFileId or "") or {}
    answer = answers.get(tag.answerId or "") or {}
    passage = bool(tag.mediaFileId)
    return [
        tag.theme.name,
        parents.get(tag.theme.parentId or "", ""),
        "Passage" if passage else "Answer",
        recording.get("interviewTitle") or answer.get("interviewTitle") or "",
        recording.get("title", "") if passage else "",
        ((recording.get("recordedAt") or "")[:10] if passage else answer.get("interviewDate")) or "",
        ", ".join(recording.get("artisans") or ([answer["who"]] if answer.get("who") else [])),
        timestamp(tag.startMs) if passage and tag.startMs is not None else "",
        timestamp(tag.endMs) if passage and tag.endMs is not None else "",
        tag.quote or answer.get("text") or "",
        answer.get("question") or "",
        answer.get("sectionTitle") or "",
        "Suggestion" if str(getattr(tag.origin, "value", tag.origin)) == "SUGGESTION" else "Researcher",
        tag.note or "",
        _name(tag.createdBy),
        _name(tag.decidedBy),
        (iso(tag.decidedAt) or "")[:10],
        "Yes" if transcript_changed(tag) else "",
    ]


async def rows_for(codebook: Any, viewer: Any) -> list[list[Any]]:
    found = await matrix.accepted(codebook.id, viewer)
    ids = [str(r["id"]) for r in found]
    tags: list[Any] = []
    for first in range(0, len(ids), matrix.SCAN_BATCH):
        tags.extend(
            await db.themetag.find_many(
                where={"id": {"in": ids[first : first + matrix.SCAN_BATCH]}},
                include={"theme": True, "createdBy": True, "decidedBy": True, "version": True},
            )
        )
    order = {tag_id: index for index, tag_id in enumerate(ids)}
    themes = list(codebook.themes or [])
    rank = {t.id: index for index, t in enumerate(codebooks.ordered(themes))}
    tags.sort(key=lambda t: (rank.get(t.themeId, 0), order.get(t.id, 0)))
    parents = {t.id: t.name for t in themes}
    recordings = await cards.recordings([t.mediaFileId for t in tags if t.mediaFileId])
    answers = await cards.answers([t.answerId for t in tags if t.answerId])
    return [_row(t, parents, recordings, answers) for t in tags]


def _csv(rows: list[list[Any]]) -> bytes:
    buffer = io.StringIO()
    out = csv_safe.writer(buffer)
    out.writerow(COLUMNS)
    out.writerows(rows)
    return ("\ufeff" + buffer.getvalue()).encode("utf-8")


async def export(codebook_id: str, viewer: Any, *, fmt: str) -> ThemeExport:
    if fmt not in FORMATS:
        raise invalid("Export as xlsx or csv.")
    codebook, _label = await codebooks.load_readable(codebook_id, viewer)
    rows = await rows_for(codebook, viewer)
    fields = await scopes.export_fields(scopes.of(codebook), codebook.title)
    filename = naming.export_filename(fields.pop("entity"), WHAT, fmt, **fields)
    if fmt == "csv":
        body = await asyncio.to_thread(_csv, rows)
    else:
        body = await asyncio.to_thread(
            build_report_workbook,
            [{"name": WHAT, "columns": COLUMNS, "rows": rows, "color": SHEET_COLOUR}], codebook.title,
        )
    return ThemeExport(body, filename, MEDIA_TYPES[fmt])
