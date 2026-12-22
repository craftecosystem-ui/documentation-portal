from __future__ import annotations

from typing import Any

from app.services import transcript_pipeline as pipeline
from app.services.archive import cap
from app.services.field_visit_report import inputs, store


def outline(facts: inputs.Inputs) -> dict[str, Any]:
    return {
        "sections": [
            {"sectionId": s.section_id, "code": s.code, "title": s.title, "recordings": len(s.allowed)}
            for s in facts.sections
        ]
    }


async def enqueue(user: Any, workshop_id: str, client_key: str | None) -> Any:
    replay = await store.find_replay(user, client_key)
    if replay is not None:
        return replay
    await store.ensure_room(user)
    facts = await inputs.gather(workshop_id, user)
    entries = await inputs.starting_sections(facts)
    if inputs.missing(facts, entries) and pipeline.enabled():
        await cap.ensure_room(user)
    return await store.create(
        workshop_id=workshop_id,
        requester=user,
        questionnaire_id=facts.questionnaire_id,
        fingerprint=facts.fingerprint,
        sections=entries,
        outline=outline(facts),
        client_key=client_key,
    )
