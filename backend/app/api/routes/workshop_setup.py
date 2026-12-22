from typing import Any

from fastapi import APIRouter, Depends, HTTPException, Path, Query, Response, status

from app.api.routes.workshops import create_workshop
from app.core.db import db
from app.core.deps import get_current_user
from app.schemas.records import WorkshopCreate
from app.schemas.workshop_setup import AnnounceIn, AnnouncementPreviewIn, WorkshopSetupIn
from app.services import workshop_setup
from app.services.records import client_key_replay

router = APIRouter(prefix="/workshops", tags=["workshop-setup"])


async def require_setup_opener(current_user: Any = Depends(get_current_user)) -> Any:
    if not workshop_setup.may_set_up(current_user):
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail=workshop_setup.SETUP_REFUSAL)
    return current_user


@router.get("/setup/sources")
async def setup_sources(
    search: str | None = Query(None, max_length=120),
    current_user: Any = Depends(require_setup_opener),
) -> dict[str, Any]:
    return await workshop_setup.sources(current_user, search=search)


@router.get("/setup/sources/{workshop_id}/roster")
async def setup_source_roster(
    workshop_id: str, current_user: Any = Depends(require_setup_opener)
) -> dict[str, Any]:
    return await workshop_setup.source_roster(workshop_id, current_user)


@router.get("/setup/by-key/{client_key}")
async def setup_by_key(
    client_key: str = Path(min_length=8, max_length=200),
    current_user: Any = Depends(require_setup_opener),
) -> dict[str, Any]:
    workshop = await client_key_replay(db.workshop, client_key, user_id=current_user.id)
    if workshop is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail=workshop_setup.SETUP_KEY_UNKNOWN)
    return {"workshop": {"id": workshop.id, "title": workshop.title}}


@router.post("/setup/preview")
async def setup_announcement_preview(
    payload: AnnouncementPreviewIn, current_user: Any = Depends(require_setup_opener)
) -> dict[str, Any]:
    return workshop_setup.preview(payload, current_user)


@router.post("/setup", status_code=status.HTTP_201_CREATED)
async def set_up_workshop(
    payload: WorkshopSetupIn,
    response: Response,
    current_user: Any = Depends(require_setup_opener),
) -> dict[str, Any]:
    replayed = await client_key_replay(db.workshop, payload.clientKey, user_id=current_user.id)
    await workshop_setup.validate(payload, current_user)
    workshop = await create_workshop(
        WorkshopCreate(
            title=payload.title,
            startDate=payload.startDate,
            endDate=payload.endDate,
            place=payload.place,
            location=payload.location,
            craftIds=payload.craftIds,
            clientKey=payload.clientKey,
        ),
        current_user,
    )
    if replayed is not None:
        response.status_code = status.HTTP_200_OK
    return await workshop_setup.complete(workshop, payload, current_user)


@router.post("/{workshop_id}/announce")
async def announce_workshop(
    workshop_id: str, payload: AnnounceIn, current_user: Any = Depends(get_current_user)
) -> dict[str, int]:
    return await workshop_setup.announce_workshop(workshop_id, payload, current_user)
