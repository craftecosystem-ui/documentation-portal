from __future__ import annotations

from typing import Any
from uuid import uuid4

from app.core.db import db
from app.core.deps import can_manage_workshops, get_value
from app.questionnaire import authoring, library
from app.services.records import contains

SETUP_REFUSAL = (
    "Setting up a field visit requires Professor access or above. Ask a professor or an admin to "
    "set it up and add you to its team."
)


QUESTIONNAIRES_MAX = 500


def may_set_up(user: Any) -> bool:
    return can_manage_workshops(user)


async def cloneable_questionnaires(user: Any, *, search: str | None = None) -> tuple[list[dict[str, Any]], int]:
    where: dict[str, Any] = {"deletedAt": None, "isActive": True}
    if search and search.strip():
        where["title"] = contains(search.strip())
    total = await db.questionnaire.count(where=where)
    rows = await db.questionnaire.find_many(
        where=where,
        order=[{"title": "asc"}, {"id": "asc"}],
        take=QUESTIONNAIRES_MAX,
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
    ], total


async def questionnaire_exists(questionnaire_id: str) -> bool:
    row = await db.questionnaire.find_unique(where={"id": questionnaire_id})
    return row is not None and row.deletedAt is None and bool(row.isActive)


async def clone_questionnaire(source_id: str, user: Any, *, title: str | None, client: Any) -> str:
    created, _counts = await library.reuse(source_id, user, title=title, client=client)
    return str(created.id)


async def build_questionnaire(user: Any, *, title: str, sections: list[dict[str, Any]], client: Any) -> str:
    created = await library.create_form(user, title=title, description=None, kind=None, client=client)
    await library.write_structure(created.id, sections, client=client)
    return str(created.id)


async def attached_questionnaire(workshop_id: str, *, client: Any) -> str | None:
    binding = await client.questionnairebinding.find_first(
        where={"workshopId": workshop_id, "isPrimary": True}, order={"createdAt": "asc"}
    )
    if binding is not None:
        return str(binding.questionnaireId)
    row = await client.workshop.find_unique(where={"id": workshop_id})
    return str(row.questionnaireId) if row is not None and row.questionnaireId else None


async def attach_questionnaire(workshop_id: str, questionnaire_id: str, user: Any, *, client: Any) -> None:
    await client.workshop.update(where={"id": workshop_id}, data={"questionnaireId": questionnaire_id})
    await client.questionnairebinding.create(
        data={
            "id": uuid4().hex,
            "questionnaireId": questionnaire_id,
            "workshopId": workshop_id,
            "isPrimary": True,
            "createdById": str(get_value(user, "id")),
        }
    )
    if authoring.may_admin_act(user):
        await client.questionnaire.update(where={"id": questionnaire_id}, data={"isShared": True})
