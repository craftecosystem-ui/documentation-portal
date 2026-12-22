from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from app.core.db import db
from app.services.archive import engine
from app.services.field_visit_report.inputs import SectionInput

CITATION_KEYS = ("mediaId", "turnId", "startMs", "endMs", "quote", "openPath", "recording")


@dataclass(frozen=True)
class Written:
    entry: dict[str, Any]
    cost_usd: float
    model: str | None


def _citations(view: dict[str, Any]) -> list[dict[str, Any]]:
    return [{k: c.get(k) for k in CITATION_KEYS} for c in view.get("citations") or [] if c.get("mediaId")]


async def write(requester: Any, workshop_id: str, section: SectionInput) -> Written:
    view = await engine.synthesise_section(
        viewer=requester, workshop_id=workshop_id, section_id=section.section_id, prompt=None, workshop_kind="WORKSHOP"
    )
    row = await db.archiveanswer.find_unique(where={"id": view["id"]})
    entry = {
        "sectionId": section.section_id,
        "code": section.code,
        "title": section.title,
        "inputs": section.key,
        "archiveAnswerId": view["id"],
        "covered": bool(view.get("covered")),
        "answer": str(view.get("answer") or ""),
        "citations": _citations(view),
        "recordings": int(view.get("recordings") or 0),
        "withheld": int(view.get("withheld") or 0),
        "truncated": bool(view.get("truncated")),
    }
    cost = float(row.costUsd or 0.0) if row is not None else 0.0
    return Written(entry, cost, row.model if row is not None else None)
