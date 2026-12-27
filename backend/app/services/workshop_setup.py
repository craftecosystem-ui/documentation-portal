from __future__ import annotations

from datetime import UTC, datetime, timedelta
from typing import Any

from fastapi import HTTPException, status

from app.core.db import db
from app.core.deps import get_value, is_admin
from app.questionnaire import locks
from app.schemas.workshop_setup import (
    AnnounceIn,
    AnnouncementPreviewIn,
    SetupPlaceholder,
    SetupQuestionnaire,
    SetupRoster,
    WorkshopSetupIn,
)
from app.services import (
    artisan_card_store,
    email_outbox,
    mailer,
    notifications,
    workshop_announcement,
    workshop_setup_portal as portal,
)
from app.services.artisan_form_contract import DATES_REQUIRED_CONTRACT
from app.services.records import apply_status_policy_create, contains, merge_field_provenance
from app.services.workshop_access import enum_str, resolve_workshop_access

GRANTED = "GRANTED"
EDIT = "EDIT"
SOURCE_WORKSHOPS_MAX = 500
TX_MAX_WAIT = timedelta(seconds=10)
TX_TIMEOUT = timedelta(seconds=60)

SETUP_REFUSAL = portal.SETUP_REFUSAL
ROSTER_COPY_REFUSAL = "You can copy the team of a workshop you created or hold Edit access to."
ANNOUNCE_REFUSAL = "Only an admin or someone with Edit access to this workshop can announce it."
OUTSIDE_TEAM_REFUSAL = "Announcements go only to this workshop's team. Not on it: {}."
PLACEHOLDER_TAKEN = "That workshop already has a placeholder interviewee. Finish that record first, or choose another workshop."
PLACEHOLDER_INDEX = "Artisan_workshopId_placeholder_key"
SETUP_KEY_UNKNOWN = "No visit was set up with this key."


def may_set_up(user: Any) -> bool:
    return portal.may_set_up(user)


def _refuse(code: int, detail: str) -> HTTPException:
    return HTTPException(status_code=code, detail=detail)


def _user_id(user: Any) -> str:
    return str(get_value(user, "id") or "")


async def may_copy_roster(user: Any, workshop: Any) -> bool:
    if is_admin(user):
        return True
    uid = _user_id(user)
    if uid and get_value(workshop, "createdById") == uid:
        return True
    access = await resolve_workshop_access(user, str(get_value(workshop, "id")))
    return access.rowStatus == GRANTED and access.rowLevel == EDIT


def _copyable_where(user: Any) -> dict[str, Any]:
    if is_admin(user):
        return {}
    uid = _user_id(user)
    return {
        "OR": [
            {"createdById": uid},
            {"assignments": {"some": {"userId": uid, "status": GRANTED, "accessLevel": EDIT}}},
        ]
    }


async def _roster_counts(workshop_ids: list[str]) -> dict[str, int]:
    if not workshop_ids:
        return {}
    groups = await db.workshopassignment.group_by(
        by=["workshopId"], count=True, where={"workshopId": {"in": workshop_ids}, "status": GRANTED}
    )
    return {str(g["workshopId"]): int(g["_count"]["_all"]) for g in groups}


async def sources(user: Any, *, search: str | None = None) -> dict[str, Any]:
    where = _copyable_where(user)
    if search and search.strip():
        where = {"AND": [where, {"title": contains(search.strip())}]}
    total = await db.workshop.count(where=where)
    rows = await db.workshop.find_many(
        where=where,
        order=[{"startDate": "desc"}, {"createdAt": "desc"}],
        take=SOURCE_WORKSHOPS_MAX,
    )
    counts = await _roster_counts([row.id for row in rows])
    questionnaires, questionnaires_total = await portal.cloneable_questionnaires(user, search=search)
    crafts = await db.craft.find_many(
        where={"status": "ACTIVE", "mergedIntoId": None}, order=[{"name": "asc"}, {"id": "asc"}]
    )
    return {
        "workshops": [
            {
                "id": row.id,
                "title": row.title,
                "startDate": row.startDate,
                "rosterCount": counts.get(row.id, 0),
            }
            for row in rows
        ],
        "workshopsTotal": total,
        "questionnaires": questionnaires,
        "questionnairesTotal": questionnaires_total,
        "crafts": [{"id": craft.id, "name": craft.name} for craft in crafts],
    }


async def _copyable_or_refuse(workshop_id: str, user: Any) -> Any:
    workshop = await db.workshop.find_unique(where={"id": workshop_id})
    if workshop is None:
        raise _refuse(status.HTTP_404_NOT_FOUND, "That workshop no longer exists.")
    if not await may_copy_roster(user, workshop):
        raise _refuse(status.HTTP_403_FORBIDDEN, ROSTER_COPY_REFUSAL)
    return workshop


async def _granted_roster(workshop_id: str) -> list[Any]:
    return await db.workshopassignment.find_many(
        where={"workshopId": workshop_id, "status": GRANTED},
        include={"user": True},
        order={"createdAt": "asc"},
    )


async def source_roster(workshop_id: str, user: Any) -> dict[str, Any]:
    await _copyable_or_refuse(workshop_id, user)
    rows = await _granted_roster(workshop_id)
    return {
        "roster": [
            {
                "userId": row.userId,
                "name": get_value(row.user, "name"),
                "email": get_value(row.user, "email"),
                "accessLevel": enum_str(row.accessLevel),
            }
            for row in rows
        ]
    }


def preview(payload: AnnouncementPreviewIn, user: Any) -> dict[str, Any]:
    params = workshop_announcement.params_for(
        payload.model_dump(), actor_name=get_value(user, "name"), message=payload.message
    )
    rendered = mailer.render(workshop_announcement.KIND, {"recipientName": None, **params})
    return {"subject": rendered.subject, "text": rendered.text}


async def _missing_users(user_ids: list[str]) -> list[str]:
    wanted = sorted({uid for uid in user_ids if uid})
    if not wanted:
        return []
    found = await db.user.find_many(where={"id": {"in": wanted}})
    known = {row.id for row in found}
    return [uid for uid in wanted if uid not in known]


async def _missing_crafts(craft_ids: list[str]) -> list[str]:
    wanted = sorted({cid for cid in craft_ids if cid})
    if not wanted:
        return []
    found = await db.craft.find_many(where={"id": {"in": wanted}})
    known = {row.id for row in found}
    return [cid for cid in wanted if cid not in known]


async def validate(payload: WorkshopSetupIn, user: Any) -> None:
    crafts = [*payload.craftIds, *([payload.placeholder.craftId] if payload.placeholder and payload.placeholder.craftId else [])]
    unknown_crafts = await _missing_crafts(crafts)
    if unknown_crafts:
        raise _refuse(
            status.HTTP_422_UNPROCESSABLE_CONTENT, f"These crafts no longer exist: {', '.join(unknown_crafts)}."
        )
    spec = payload.questionnaire
    if spec is not None and spec.cloneFromId and not await portal.questionnaire_exists(spec.cloneFromId):
        raise _refuse(status.HTTP_404_NOT_FOUND, "That questionnaire no longer exists. Choose another.")
    if payload.roster.copyFromWorkshopId:
        await _copyable_or_refuse(payload.roster.copyFromWorkshopId, user)
    people = [grant.userId for grant in payload.roster.add] + (payload.announce.userIds if payload.announce else [])
    unknown_people = await _missing_users(people)
    if unknown_people:
        raise _refuse(
            status.HTTP_422_UNPROCESSABLE_CONTENT, f"These accounts no longer exist: {', '.join(unknown_people)}."
        )
    if payload.announce is not None and not is_admin(user):
        team = set(await _wanted_grants(payload.roster, user))
        await _refuse_outside_team(payload.announce.userIds, team)


async def _refuse_outside_team(user_ids: list[str], team: set[str]) -> None:
    outside = sorted({uid for uid in user_ids if uid and uid not in team})
    if not outside:
        return
    found = await db.user.find_many(where={"id": {"in": outside}})
    names = {row.id: str(get_value(row, "name") or get_value(row, "email") or row.id) for row in found}
    raise _refuse(
        status.HTTP_422_UNPROCESSABLE_CONTENT,
        OUTSIDE_TEAM_REFUSAL.format(", ".join(names.get(uid, uid) for uid in outside)),
    )


async def _ensure_questionnaire(tx: Any, workshop_id: str, spec: SetupQuestionnaire | None, user: Any) -> str | None:
    attached = await portal.attached_questionnaire(workshop_id, client=tx)
    if attached or spec is None:
        return attached
    if spec.build is not None:
        questionnaire_id = await portal.build_questionnaire(
            user,
            title=spec.build.title.strip(),
            sections=[section.model_dump() for section in spec.build.sections],
            client=tx,
        )
    else:
        try:
            questionnaire_id = await portal.clone_questionnaire(
                str(spec.cloneFromId), user, title=spec.title, client=tx
            )
        except LookupError as exc:
            raise _refuse(status.HTTP_404_NOT_FOUND, "That questionnaire no longer exists. Choose another.") from exc
    await portal.attach_questionnaire(workshop_id, questionnaire_id, user, client=tx)
    return questionnaire_id


async def _wanted_grants(spec: SetupRoster, user: Any) -> dict[str, str]:
    grants: dict[str, str] = {}
    if spec.copyFromWorkshopId:
        for row in await _granted_roster(spec.copyFromWorkshopId):
            grants[row.userId] = str(enum_str(row.accessLevel))
    for grant in spec.add:
        grants[grant.userId] = grant.accessLevel
    if grants and not is_admin(user):
        grants[_user_id(user)] = EDIT
    return grants


async def _ensure_roster(tx: Any, workshop_id: str, spec: SetupRoster, user: Any) -> list[dict[str, Any]]:
    grants = await _wanted_grants(spec, user)
    if grants:
        existing = await tx.workshopassignment.find_many(where={"workshopId": workshop_id})
        present = {row.userId for row in existing}
        uid = _user_id(user)
        now = datetime.now(UTC)
        fresh = [
            {
                "workshopId": workshop_id,
                "userId": person,
                "assignedById": uid,
                "accessLevel": level,
                "status": GRANTED,
                "decidedById": uid,
                "decidedAt": now,
            }
            for person, level in grants.items()
            if person not in present
        ]
        if fresh:
            await tx.workshopassignment.create_many(data=fresh, skip_duplicates=True)
    rows = await tx.workshopassignment.find_many(
        where={"workshopId": workshop_id, "status": GRANTED}, order={"createdAt": "asc"}
    )
    return [{"userId": row.userId, "accessLevel": enum_str(row.accessLevel)} for row in rows]


def _read(record: Any, name: str) -> Any:
    return record.get(name) if isinstance(record, dict) else getattr(record, name, None)


def completes_placeholder(artisan: Any, contract: int | None) -> bool:
    return bool(_read(artisan, "isPlaceholder")) and contract is not None and contract >= DATES_REQUIRED_CONTRACT


def placeholder_taken() -> HTTPException:
    return HTTPException(status_code=status.HTTP_409_CONFLICT, detail=PLACEHOLDER_TAKEN)


def placeholder_clash(error: Exception) -> bool:
    text = str(error)
    return "unique" in text.lower() and (PLACEHOLDER_INDEX in text or "workshopId" in text)


async def refuse_second_placeholder(artisan: Any, data: dict[str, Any], *, client: Any = None) -> None:
    if not data.get("isPlaceholder", _read(artisan, "isPlaceholder")):
        return
    workshop_id = data["workshopId"] if "workshopId" in data else _read(artisan, "workshopId")
    if not workshop_id or workshop_id == _read(artisan, "workshopId"):
        return
    other = await (client or db).artisan.find_first(
        where={"workshopId": workshop_id, "isPlaceholder": True, "id": {"not": _read(artisan, "id")}}
    )
    if other is not None:
        raise placeholder_taken()


async def _placeholder_of(tx: Any, workshop_id: str) -> Any | None:
    return await tx.artisan.find_first(where={"workshopId": workshop_id, "isPlaceholder": True})


async def _ensure_placeholder(
    tx: Any, workshop: dict[str, Any], spec: SetupPlaceholder | None, craft_ids: list[str], user: Any
) -> str | None:
    workshop_id = str(workshop["id"])
    existing = await _placeholder_of(tx, workshop_id)
    if existing is not None or spec is None:
        return str(existing.id) if existing is not None else None
    location = workshop.get("location") or {}
    state, district = _read(location, "state"), _read(location, "district")
    region = ", ".join(part for part in (district, state) if part)
    data: dict[str, Any] = {
        "name": spec.name.strip(),
        "place": region or str(workshop.get("place") or "").strip(),
        "craftId": spec.craftId or (craft_ids[0] if craft_ids else None),
        "workshopId": workshop_id,
        "isPlaceholder": True,
        "createdById": _user_id(user),
    }
    merge_field_provenance(data, user, previous=None)
    apply_status_policy_create(user, data)
    created = await tx.artisan.create(data=data)
    await tx.workshopartisan.create_many(
        data=[{"workshopId": workshop_id, "artisanId": created.id}], skip_duplicates=True
    )
    return str(created.id)


async def _team_of(workshop_id: str) -> set[str]:
    rows = await db.workshopassignment.find_many(where={"workshopId": workshop_id, "status": GRANTED})
    return {str(row.userId) for row in rows}


async def _announcement_state(workshop_id: str, user_ids: list[str]) -> tuple[set[str], set[str], set[str]]:
    owner = {workshop_announcement.dedupe_key(workshop_id, uid): uid for uid in user_ids}
    queued = await db.emailmessage.find_many(where={"dedupeKey": {"in": list(owner)}})
    failed = {owner[row.dedupeKey] for row in queued if enum_str(row.status) == email_outbox.FAILED}
    mailed = {owner[row.dedupeKey] for row in queued if enum_str(row.status) != email_outbox.FAILED}
    noticed = await db.notification.find_many(
        where={
            "userId": {"in": user_ids},
            "kind": workshop_announcement.KIND,
            "link": workshop_announcement.workshop_path(workshop_id),
        }
    )
    return mailed, failed, {str(row.userId) for row in noticed}


async def announce(workshop: Any, spec: AnnounceIn, user: Any) -> tuple[int, int]:
    workshop_id = str(_read(workshop, "id"))
    wanted = list(dict.fromkeys(uid for uid in spec.userIds if uid))
    people = {row.id: row for row in await db.user.find_many(where={"id": {"in": wanted}})}
    unknown = [uid for uid in wanted if uid not in people]
    if unknown:
        raise _refuse(status.HTTP_422_UNPROCESSABLE_CONTENT, f"These accounts no longer exist: {', '.join(unknown)}.")
    if not is_admin(user):
        await _refuse_outside_team(wanted, await _team_of(workshop_id))
    mailed, failed, noticed = await _announcement_state(workshop_id, wanted)
    params = workshop_announcement.params_for(workshop, actor_name=get_value(user, "name"), message=spec.message)
    note = workshop_announcement.compose(params)
    configured = mailer.mail_configured()
    announced = already = 0
    for uid in wanted:
        if uid in mailed or (uid in noticed and uid not in failed):
            already += 1
            continue
        person = people[uid]
        address = str(get_value(person, "email") or "").strip()
        key = workshop_announcement.dedupe_key(workshop_id, uid)
        if address:
            if uid in failed:
                await db.emailmessage.update_many(
                    where={"dedupeKey": key, "status": email_outbox.FAILED}, data={"dedupeKey": None}
                )
            row = await email_outbox.enqueue(
                workshop_announcement.KIND,
                to_address=address,
                recipient_id=uid,
                params={"recipientName": get_value(person, "name"), **params},
                topic=workshop_announcement.topic(workshop_id),
                dedupe_key=key,
            )
            if row is None and configured:
                already += 1
                continue
        if uid not in noticed:
            await notifications.notify(person, workshop_announcement.KIND, note.subject, note.lead, note.path)
        announced += 1
    return announced, already


async def may_announce(user: Any, workshop_id: str) -> bool:
    access = await resolve_workshop_access(user, workshop_id)
    return access.at_least(EDIT)


async def announce_workshop(workshop_id: str, spec: AnnounceIn, user: Any) -> dict[str, int]:
    workshop = await db.workshop.find_unique(where={"id": workshop_id})
    if workshop is None:
        raise _refuse(status.HTTP_404_NOT_FOUND, "That workshop no longer exists.")
    if not await may_announce(user, workshop_id):
        raise _refuse(status.HTTP_403_FORBIDDEN, ANNOUNCE_REFUSAL)
    announced, already = await announce(workshop, spec, user)
    return {"announced": announced, "alreadyAnnounced": already}


async def complete(workshop: dict[str, Any], payload: WorkshopSetupIn, user: Any) -> dict[str, Any]:
    workshop_id = str(workshop["id"])
    async with db.tx(max_wait=TX_MAX_WAIT, timeout=TX_TIMEOUT) as tx:
        await locks.lock_key(tx, f"workshop-setup:{workshop_id}")
        questionnaire_id = await _ensure_questionnaire(tx, workshop_id, payload.questionnaire, user)
        roster = await _ensure_roster(tx, workshop_id, payload.roster, user)
        placeholder_id = await _ensure_placeholder(tx, workshop, payload.placeholder, payload.craftIds, user)
    if placeholder_id is not None:
        await artisan_card_store.issue_after_create([placeholder_id], user_id=_user_id(user))
    announced = already = 0
    if payload.announce is not None:
        announced, already = await announce(workshop, payload.announce, user)
    return {
        "workshop": workshop,
        "questionnaireId": questionnaire_id,
        "roster": roster,
        "placeholderArtisanId": placeholder_id,
        "announced": announced,
        "alreadyAnnounced": already,
    }
