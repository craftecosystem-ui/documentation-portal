from __future__ import annotations

from typing import Any, Literal

from fastapi import APIRouter, Depends, HTTPException, Query, status
from fastapi.responses import JSONResponse, Response

from app.core.deps import get_current_user
from app.services import transcript_pipeline as pipeline
from app.services.archive import answers, engine
from app.services.archive.schemas import ArchiveAskBody, ArchiveShareBody
from app.services.archive.scope import ONE_ID_KINDS, Scope, kinds

router = APIRouter(prefix="/archive", tags=["archive"])

LIST_DEFAULT = 20
NO_STORE = {"Cache-Control": "no-store"}


def _error(code: str, message: str, status_code: int) -> HTTPException:
    return HTTPException(status_code=status_code, detail={"code": code, "message": message})


def _not_found() -> HTTPException:
    return _error("NOT_FOUND", "Not found", status.HTTP_404_NOT_FOUND)


def _forbidden(message: str) -> HTTPException:
    return _error("FORBIDDEN", message, status.HTTP_403_FORBIDDEN)


def require_enabled(_user: Any = Depends(get_current_user)) -> None:
    if not pipeline.enabled():
        raise _not_found()


ENABLED = [Depends(require_enabled)]


@router.post("/answers", dependencies=ENABLED, status_code=status.HTTP_202_ACCEPTED)
async def ask(body: ArchiveAskBody, user: Any = Depends(get_current_user)) -> JSONResponse:
    scope = Scope(body.scopeKind, body.scopeId, tuple(body.scopeIds))
    try:
        view = await engine.ask(user, scope, body.question, section_id=body.sectionId)
    except engine.ArchiveRefused as exc:
        raise _error(exc.code, exc.message, exc.status) from None
    return JSONResponse(status_code=status.HTTP_202_ACCEPTED, content=view, headers=NO_STORE)


@router.get("/answers", dependencies=ENABLED)
async def list_answers(
    view: Literal["mine", "shared"] = Query(answers.MINE),
    scopeKind: str | None = Query(None, max_length=32),
    scopeId: str | None = Query(None, max_length=64),
    cursor: str | None = Query(None, max_length=64),
    limit: int = Query(LIST_DEFAULT, ge=1, le=answers.LIST_MAX),
    user: Any = Depends(get_current_user),
) -> JSONResponse:
    if scopeKind and (scopeKind not in ONE_ID_KINDS or not scopeId):
        raise _error(
            "VALIDATION_FAILED", "Choose what to list.", status.HTTP_422_UNPROCESSABLE_CONTENT
        )
    if scopeKind and scopeKind not in kinds():
        raise _not_found()
    found = await answers.page(
        user, view=view, scope_kind=scopeKind, scope_id=scopeId, cursor=cursor, limit=limit
    )
    return JSONResponse(content=found, headers=NO_STORE)


@router.get("/answers/{answer_id}", dependencies=ENABLED)
async def get_answer(answer_id: str, user: Any = Depends(get_current_user)) -> JSONResponse:
    try:
        found = await answers.get(user, answer_id)
    except answers.AnswerNotFound:
        raise _not_found() from None
    return JSONResponse(content=found, headers=NO_STORE)


@router.put("/answers/{answer_id}/share", dependencies=ENABLED)
async def share_answer(
    answer_id: str, body: ArchiveShareBody, user: Any = Depends(get_current_user)
) -> JSONResponse:
    try:
        found = await answers.set_shared(user, answer_id, body.shared)
    except answers.AnswerNotFound:
        raise _not_found() from None
    except answers.AnswerForbidden:
        raise _forbidden("Only the person who asked can share this answer.") from None
    except answers.AnswerNotFinished:
        raise _error(
            "NOT_FINISHED", "Share it once the answer is ready.", status.HTTP_409_CONFLICT
        ) from None
    return JSONResponse(content=found, headers=NO_STORE)


@router.delete("/answers/{answer_id}", dependencies=ENABLED, status_code=status.HTTP_204_NO_CONTENT)
async def delete_answer(answer_id: str, user: Any = Depends(get_current_user)) -> Response:
    try:
        await answers.delete(user, answer_id)
    except answers.AnswerNotFound:
        raise _not_found() from None
    except answers.AnswerForbidden:
        raise _forbidden("Only the person who asked can delete this answer.") from None
    return Response(status_code=status.HTTP_204_NO_CONTENT)
