from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any

from app.core.db import db
from app.questionnaire import coverage
from app.questionnaire.common import aware, iso
from app.services.archive import retrieval
from app.services.concurrency import gather_reads
from app.services.field_visit_report import people
from app.services.field_visit_report.inputs import Inputs
from app.services.field_visit_report.people import Photo, text
from app.transcription.transcript.insight import card_date

PHOTOS_SHOWN_MAX = 24
ANSWERED = "ANSWERED"
PARTIAL = "PARTIAL"
SKIPPED = "SKIPPED"
FOLLOW_UP_KINDS = {"NEEDS_REDO": "REDO", "NEEDS_REVIEW": "REVIEW"}


@dataclass
class Contents:
    workshop: dict[str, Any]
    coverage: dict[str, Any]
    photos: list[Photo] = field(default_factory=list)
    portraits: dict[str, Photo] = field(default_factory=dict)
    places: list[dict[str, Any]] = field(default_factory=list)


async def workshop_facts(workshop_id: str) -> dict[str, Any]:
    rows, crafts = await gather_reads(
        db.query_raw(
            'SELECT w."id", w."title", w."date", w."startDate", w."endDate", w."place", w."description", '
            'l."village", l."district", l."state", l."placeName", l."latitude", l."longitude" FROM "Workshop" w '
            'LEFT JOIN "Location" l ON l."id" = w."locationId" WHERE w."id" = $1',
            workshop_id,
        ),
        db.query_raw(
            'SELECT DISTINCT c."name" FROM "Craft" c WHERE c."id" IN (SELECT "craftId" FROM "WorkshopCraft" '
            'WHERE "workshopId" = $1) OR c."workshopId" = $1 ORDER BY 1',
            workshop_id,
        ),
    )
    row = dict(rows[0]) if rows else {"id": workshop_id}
    start = aware(row.get("startDate") or row.get("date"))
    end = aware(row.get("endDate"))
    return {
        "id": workshop_id,
        "title": text(row.get("title")),
        "start": iso(start),
        "end": iso(end),
        "dates": _dates(start, end),
        "place": people.place_of(row),
        "village": text(row.get("village")) or text(row.get("placeName")),
        "district": text(row.get("district")),
        "state": text(row.get("state")),
        "latitude": row.get("latitude"),
        "longitude": row.get("longitude"),
        "crafts": [text(c["name"]) for c in crafts if text(c.get("name"))],
        "description": text(row.get("description")),
    }


def _dates(start: Any, end: Any) -> str:
    first, last = card_date(start), card_date(end)
    if not first:
        return last
    return first if not last or last == first else f"{first} to {last}"


def _cell_state(answered: int, total: int, whole: bool) -> str:
    if whole or (total > 0 and answered >= total):
        return ANSWERED
    return PARTIAL if answered > 0 else SKIPPED


def _interview_rows(
    found: list[dict[str, Any]], progress: dict[str, dict[str, Any]], roster: dict[str, list[str]]
) -> list[dict[str, Any]]:
    out = []
    for row in found:
        iid = str(row["id"])
        cells = [
            {
                "sectionId": p["sectionId"],
                "answered": int(p["answeredQuestions"]),
                "total": int(p["totalQuestions"]),
                "state": _cell_state(int(p["answeredQuestions"]), int(p["totalQuestions"]), bool(p["inSectionTake"])),
            }
            for p in progress.get(iid, {}).get("sections", [])
        ]
        moment = aware(row.get("sessionDate") or row.get("interviewDate") or row.get("createdAt"))
        out.append(
            {
                "id": iid,
                "title": text(row.get("title")),
                "date": card_date(moment),
                "purpose": row.get("purpose"),
                "artisanIds": roster.get(iid, []),
                "cells": cells,
            }
        )
    return out


def _follow_up(cell: dict[str, Any]) -> str | None:
    override = cell.get("override")
    if override in FOLLOW_UP_KINDS:
        return FOLLOW_UP_KINDS[override]
    if override == "COMPLETED" or coverage.section_covered(cell):
        return None
    if cell.get("needsDecision"):
        return "DECISION"
    return PARTIAL if cell.get("state") == PARTIAL else "NOT_ASKED"


def _follow_ups(grid: dict[str, Any], names: dict[str, str]) -> list[dict[str, Any]]:
    items: dict[str, list[dict[str, Any]]] = {}
    for section in grid.get("sections", []):
        for cell in section.get("cells", []):
            kind = _follow_up(cell)
            if kind is None:
                continue
            items.setdefault(str(cell["artisanId"]), []).append(
                {
                    "sectionId": section["sectionId"],
                    "code": section.get("code"),
                    "title": section.get("title"),
                    "kind": kind,
                    "answered": int(cell.get("answeredQuestions") or 0),
                    "total": int(cell.get("total") or 0),
                }
            )
    return [{"artisanId": a, "name": names.get(a, ""), "items": items[a]} for a in names if a in items]


def _section_rows(
    inputs: Inputs, grid: dict[str, Any], interviews: list[dict[str, Any]]
) -> list[dict[str, Any]]:
    by_section = {str(s["sectionId"]): s for s in grid.get("sections", [])}
    out = []
    for section in inputs.sections:
        cells = by_section.get(section.section_id, {}).get("cells", [])
        kinds = [_follow_up(c) for c in cells]
        out.append(
            {
                "sectionId": section.section_id,
                "code": section.code,
                "title": section.title,
                "interviews": sum(
                    1
                    for i in interviews
                    for c in i["cells"]
                    if c["sectionId"] == section.section_id and c["state"] != SKIPPED
                ),
                "answered": sum(1 for k in kinds if k is None),
                "partial": sum(1 for k in kinds if k == PARTIAL),
                "skipped": sum(1 for k in kinds if k == "NOT_ASKED"),
                "followUps": sum(1 for k in kinds if k not in (None, "NOT_ASKED")),
                "recordings": len(section.allowed),
                "withheld": section.withheld,
            }
        )
    return out


async def _questionnaire(questionnaire_id: str | None) -> dict[str, Any] | None:
    if not questionnaire_id:
        return None
    rows = await db.query_raw('SELECT "id", "title" FROM "Questionnaire" WHERE "id" = $1', questionnaire_id)
    return {"id": questionnaire_id, "title": text(rows[0].get("title")) if rows else ""}


async def _matrix(
    inputs: Inputs, found: list[dict[str, Any]], ids: list[str]
) -> tuple[dict[str, dict[str, Any]], dict[str, Any]]:
    qid = inputs.questionnaire_id
    if not qid:
        return {}, {}
    sessions = {str(r["id"]): qid for r in found if str(r.get("questionnaireId") or "") == qid}
    progress, grid = await gather_reads(
        coverage.session_progress(db, sessions),
        coverage.grid(qid, artisan_ids=ids, client=db),
    )
    return progress, grid


async def _readable_pictures(
    viewer: Any, photos: list[Photo], choices: dict[str, list[Photo]]
) -> tuple[list[Photo], dict[str, Photo]]:
    wanted = [p.media_id for p in photos] + [p.media_id for options in choices.values() for p in options]
    readable = await retrieval.readable_ids_of(list(dict.fromkeys(wanted)), viewer)
    shown = [p for p in photos if p.media_id in readable]
    faces: dict[str, Photo] = {}
    for artisan_id, options in choices.items():
        face = next((p for p in options if p.media_id in readable), None)
        if face is not None:
            faces[artisan_id] = face
    return shown, faces


def sources(inputs: Inputs, entries: list[dict[str, Any]], gathered: Contents) -> list[str]:
    summarised = {e.get("inputs") for e in entries if isinstance(e, dict) and e.get("archiveAnswerId")}
    ids = {m for s in inputs.sections if s.key in summarised for m in s.allowed}
    ids |= {
        str(c["mediaId"])
        for e in entries
        if isinstance(e, dict)
        for c in e.get("citations") or []
        if isinstance(c, dict) and c.get("mediaId")
    }
    ids |= {p.media_id for p in gathered.photos} | {p.media_id for p in gathered.portraits.values()}
    return sorted(ids)


async def collect(inputs: Inputs, viewer: Any) -> Contents:
    workshop, found, scanned = await gather_reads(
        workshop_facts(inputs.workshop_id),
        people.interviews(inputs.workshop_id),
        people.workshop_photos(inputs.workshop_id),
    )
    roster = await people.roster([str(r["id"]) for r in found])
    ids = list(dict.fromkeys(a for i in found for a in roster.get(str(i["id"]), [])))
    rows, consent, choices, questionnaire = await gather_reads(
        people.artisans(ids), people.consents(ids), people.portraits(ids), _questionnaire(inputs.questionnaire_id)
    )
    photos, portraits = await _readable_pictures(viewer, scanned, choices)
    progress, grid = await _matrix(inputs, found, [str(r["id"]) for r in rows])
    names = {str(r["id"]): text(r.get("name")) for r in rows}
    interviews = _interview_rows(found, progress, roster)
    interviewees = [
        {
            "artisanId": str(r["id"]),
            "name": text(r.get("name")),
            "localName": text(r.get("localName")),
            "place": people.place_of(r),
            "craft": text(r.get("craft")),
            "consent": consent.get(str(r["id"]), people.NOT_ASKED),
            "photo": str(r["id"]) in portraits,
        }
        for r in rows
    ]
    cover = {
        "questionnaire": questionnaire,
        "workshop": workshop,
        "sections": _section_rows(inputs, grid, interviews),
        "interviews": interviews,
        "interviewees": interviewees,
        "followUps": _follow_ups(grid, names),
        "consents": {
            "refused": sum(1 for v in consent.values() if v == people.REFUSED),
            "notAsked": sum(1 for v in consent.values() if v == people.NOT_ASKED),
            "withheldRecordings": len(inputs.media_ids) - len(inputs.allowed),
        },
        "photos": len(photos),
        "photoIds": [p.media_id for p in photos[:PHOTOS_SHOWN_MAX]],
    }
    return Contents(workshop, cover, photos[:PHOTOS_SHOWN_MAX], portraits, [dict(r) for r in rows])
