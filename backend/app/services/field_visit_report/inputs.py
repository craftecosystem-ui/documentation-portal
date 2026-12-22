from __future__ import annotations

import hashlib
import json
from dataclasses import dataclass
from typing import Any

from app.core.db import db
from app.questionnaire import bindings, coverage
from app.services.archive import retrieval
from app.services.archive.scope import WORKSHOP, Scope, UnknownScope
from app.services.concurrency import gather_reads
from app.services.field_visit_report import store

REUSE_SCAN = 10


@dataclass(frozen=True)
class SectionInput:
    section_id: str
    code: str
    title: str
    media_ids: tuple[str, ...]
    allowed: tuple[str, ...]
    key: str

    @property
    def withheld(self) -> int:
        return len(self.media_ids) - len(self.allowed)


@dataclass(frozen=True)
class Inputs:
    workshop_id: str
    questionnaire_id: str | None
    sections: tuple[SectionInput, ...]
    media_ids: tuple[str, ...]
    allowed: frozenset[str]
    capped: bool

    @property
    def fingerprint(self) -> str:
        return _digest([self.questionnaire_id, [s.key for s in self.sections]])


def _digest(value: Any) -> str:
    return hashlib.sha256(json.dumps(value, sort_keys=True).encode("utf-8")).hexdigest()


async def questionnaire_of(workshop_id: str) -> str | None:
    bound = await bindings.bindings_for_workshop(db, workshop_id=workshop_id)
    if bound:
        return bound[0].questionnaireId
    rows = await db.query_raw(
        'SELECT "questionnaireId", count(*) AS n FROM "QuestionnaireInterview" WHERE "workshopId" = $1 '
        'AND "deletedAt" IS NULL AND "questionnaireId" IS NOT NULL GROUP BY 1 ORDER BY n DESC, 1 LIMIT 1',
        workshop_id,
    )
    return str(rows[0]["questionnaireId"]) if rows else None


async def _targeted(section_id: str) -> list[str]:
    try:
        _title, _text, targeted = await retrieval.section_focus(section_id)
    except UnknownScope:
        return []
    return targeted


_TRANSCRIPT_SQL = (
    'SELECT v."mediaFileId", v."id", md5(string_agg(json_build_array(coalesce(t."editedText", t."machineText"), '
    'coalesce(t."editedEnglish", t."machineEnglish"), t."speakerKey", t."startMs", t."endMs")::text, chr(30) '
    'ORDER BY t."position")) AS digest FROM "TranscriptVersion" v LEFT JOIN "TranscriptTurn" t ON t."versionId" = v."id" '
    'WHERE v."mediaFileId" = ANY($1::text[]) AND v."supersededAt" IS NULL GROUP BY v."mediaFileId", v."id"'
)


async def _transcripts(media_ids: list[str]) -> dict[str, str]:
    if not media_ids:
        return {}
    rows = await db.query_raw(_TRANSCRIPT_SQL, media_ids)
    return {str(r["mediaFileId"]): f'{r["id"]}:{r["digest"]}' for r in rows}


def _section_input(
    section: dict[str, Any], targeted: list[str], present: set[str], allowed: set[str], transcripts: dict[str, str]
) -> SectionInput:
    media = tuple(sorted(set(targeted) & present))
    ok = tuple(m for m in media if m in allowed)
    key = _digest([section["sectionId"], section["title"], [[m, transcripts.get(m), m in allowed] for m in media]])
    return SectionInput(section["sectionId"], str(section["code"] or ""), str(section["title"] or ""), media, ok, key)


async def gather(workshop_id: str, viewer: Any) -> Inputs:
    questionnaire_id = await questionnaire_of(workshop_id)
    rows, capped = await retrieval.scope_media(Scope(WORKSHOP, workshop_id))
    present = await retrieval.readable_media(rows, viewer)
    allowed, _withheld = await retrieval.consented(present)
    sections: list[dict[str, Any]] = []
    if questionnaire_id:
        sections = (await coverage.instrument_sections(db, [questionnaire_id])).get(questionnaire_id, [])
    targeted = await gather_reads(*(_targeted(s["sectionId"]) for s in sections)) if sections else []
    transcripts = await _transcripts(present)
    built = tuple(
        _section_input(s, list(t), set(present), set(allowed), transcripts)
        for s, t in zip(sections, targeted, strict=True)
    )
    return Inputs(workshop_id, questionnaire_id, built, tuple(present), frozenset(allowed), capped)


def empty_entry(section: SectionInput) -> dict[str, Any]:
    return {
        "sectionId": section.section_id,
        "code": section.code,
        "title": section.title,
        "inputs": section.key,
        "archiveAnswerId": None,
        "covered": False,
        "answer": "",
        "citations": [],
        "recordings": len(section.allowed),
        "withheld": section.withheld,
        "truncated": False,
    }


async def stored_entries(workshop_id: str, keys: set[str]) -> dict[str, dict[str, Any]]:
    found: dict[str, dict[str, Any]] = {}
    for row in await store.recent_for(workshop_id, take=REUSE_SCAN):
        for entry in row.sections or []:
            if not isinstance(entry, dict):
                continue
            key = entry.get("inputs")
            if key in keys and key not in found and entry.get("archiveAnswerId"):
                found[key] = entry
    return found


async def starting_sections(inputs: Inputs) -> list[dict[str, Any]]:
    keys = {s.key for s in inputs.sections}
    stored = await stored_entries(inputs.workshop_id, keys)
    out = []
    for section in inputs.sections:
        if section.key in stored:
            out.append({**stored[section.key], "code": section.code, "title": section.title})
        elif not section.allowed:
            out.append(empty_entry(section))
    return out


def missing(inputs: Inputs, entries: list[dict[str, Any]]) -> list[SectionInput]:
    done = {e.get("inputs") for e in entries if isinstance(e, dict)}
    return [s for s in inputs.sections if s.allowed and s.key not in done]
