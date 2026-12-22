from __future__ import annotations

from typing import Annotated, Any, Literal

from fastapi import APIRouter, Depends, HTTPException, Query, status
from fastapi.responses import JSONResponse, RedirectResponse
from pydantic import Field

from app.core.db import db
from app.core.deps import get_current_user
from app.schemas.common import APIModel
from app.services.field_visit_report import files, queueing, store, views
from app.services.records import require_record
from app.services.workshop_access import resolve_workshop_access

router = APIRouter(tags=["field-visit-reports"])

NO_STORE = {"Cache-Control": "no-store"}
GENERATE_LEVEL = "CONTRIBUTE"
NOT_READY = "This report is not finished yet."
NOT_ALLOWED = "Making a field-visit report needs contribute or edit access to this workshop."


class FieldVisitReportBody(APIModel):
    clientKey: Annotated[str, Field(min_length=1, max_length=64)] | None = None


def _error(code: str, message: str, status_code: int) -> HTTPException:
    return HTTPException(status_code=status_code, detail={"code": code, "message": message})


async def _may_generate(user: Any, workshop_id: str) -> bool:
    return (await resolve_workshop_access(user, workshop_id)).at_least(GENERATE_LEVEL)


async def _report(report_id: str) -> Any:
    row = await db.fieldvisitreport.find_unique(where={"id": report_id})
    if row is None:
        raise _error("NOT_FOUND", "Not found", status.HTTP_404_NOT_FOUND)
    await require_record(db.workshop, row.workshopId)
    return row


@router.post("/workshops/{workshop_id}/field-visit-reports")
async def make_report(
    workshop_id: str, body: FieldVisitReportBody, user: Any = Depends(get_current_user)
) -> JSONResponse:
    await require_record(db.workshop, workshop_id)
    if not await _may_generate(user, workshop_id):
        raise _error("FORBIDDEN", NOT_ALLOWED, status.HTTP_403_FORBIDDEN)
    row = await queueing.enqueue(user, workshop_id, body.clientKey)
    return JSONResponse(status_code=202, content=await views.one(row), headers=NO_STORE)


@router.get("/workshops/{workshop_id}/field-visit-reports")
async def list_reports(
    workshop_id: str,
    cursor: str | None = Query(None, max_length=64),
    user: Any = Depends(get_current_user),
) -> JSONResponse:
    await require_record(db.workshop, workshop_id)
    items, next_cursor = await views.page(workshop_id, cursor)
    content = {"items": items, "nextCursor": next_cursor, "canGenerate": await _may_generate(user, workshop_id)}
    return JSONResponse(content=content, headers=NO_STORE)


@router.get("/field-visit-reports/{report_id}")
async def get_report(report_id: str, _user: Any = Depends(get_current_user)) -> JSONResponse:
    return JSONResponse(content=await views.one(await _report(report_id)), headers=NO_STORE)


@router.get("/field-visit-reports/{report_id}/download")
async def download_report(
    report_id: str,
    format: Literal["pdf", "docx"] = Query(files.PDF),
    _user: Any = Depends(get_current_user),
) -> RedirectResponse:
    row = await _report(report_id)
    if row.status != store.DONE or not row.fileName:
        raise _error("NOT_READY", NOT_READY, status.HTTP_409_CONFLICT)
    return RedirectResponse(files.link(row, format), status_code=status.HTTP_302_FOUND, headers=NO_STORE)
