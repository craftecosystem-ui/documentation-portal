from __future__ import annotations

from typing import Any

from app.core.db import db
from app.core.deps import can_manage_workshops
from app.questionnaire import authoring, library

SETUP_REFUSAL = (
    "Setting up a field visit requires Professor access or above. Ask a professor or an admin to "
    "set it up and add you to its team."
)


def may_set_up(user: Any) -> bool:
    return can_manage_workshops(user)


async def cloneable_questionnaires(user: Any) -> list[dict[str, Any]]:
    rows = await db.questionnaire.find_many(
        where={"deletedAt": None, "isActive": True},
        order=[{"title": "asc"}, {"id": "asc"}],
        take=500,
    )
    counts = await library.counts_for([row.id for row in rows])
    return [
        {
            "id": row.id,
            "title": row.title,
            "sections": counts.get(row.id, {}).get("sections", 0),
            "isShared": bool(row.isShared),
        }
        for row in rows
    ]


async def questionnaire_exists(questionnaire_id: str) -> bool:
    row = await db.questionnaire.find_unique(where={"id": questionnaire_id})
    return row is not None and row.deletedAt is None and bool(row.isActive)


async def clone_questionnaire(source_id: str, user: Any, *, title: str | None) -> str:
    created, _counts = await library.reuse(source_id, user, title=title)
    return str(created.id)


async def build_questionnaire(user: Any, *, title: str, sections: list[dict[str, Any]]) -> str:
    created = await library.create_form(user, title=title, description=None, kind=None)
    await library.write_structure(created.id, sections)
    return str(created.id)


async def attached_questionnaire(workshop_id: str) -> str | None:
    row = await db.workshop.find_unique(where={"id": workshop_id})
    return str(row.questionnaireId) if row is not None and row.questionnaireId else None


async def attach_questionnaire(workshop_id: str, questionnaire_id: str, user: Any) -> None:
    await db.workshop.update(where={"id": workshop_id}, data={"questionnaireId": questionnaire_id})
    if authoring.may_admin_act(user):
        await db.questionnaire.update(where={"id": questionnaire_id}, data={"isShared": True})
