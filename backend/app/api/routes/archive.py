from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Depends, HTTPException, Query, status
from fastapi.responses import JSONResponse, Response

from app.core.deps import get_current_user
from app.services import (
    archive_answers as answers,
    archive_ask,
    archive_retrieval as retrieval,
    transcript_pipeline as pipeline,
)
from app.transcription.transcript.schema import (
    ArchiveAskBody,
    ArchiveShareBody,
    ArchiveSynthesisBody,
)

router = APIRouter(prefix="/archive", tags=["archive"])

LIST_DEFAULT = 20


def _error(code: str, message: str, status_code: int) -> HTTPException:
    return HTTPException(status_code=status_code, detail={"code": code, "message": message})


def _not_found() -> HTTPException:
    return _error("NOT_FOUND", "Not found", status.HTTP_404_NOT_FOUND)


def require_enabled(_user: Any = Depends(get_current_user)) -> None:
    if not pipeline.enabled():
        raise _not_found()


ENABLED = [Depends(require_enabled)]


def _refused(exc: archive_ask.ArchiveRefused) -> HTTPException:
    detail: dict[str, Any] = {"code": exc.code, "message": exc.message}
    if exc.retry_after is None:
        return HTTPException(status_code=exc.status, detail=detail)
    detail["retryAfterSeconds"] = exc.retry_after
    return HTTPException(
        status_code=exc.status, detail=detail, headers={"Retry-After": str(exc.retry_after)}
    )


@router.post("/ask", dependencies=ENABLED)
async def ask(body: ArchiveAskBody, user: Any = Depends(get_current_user)) -> JSONResponse:
    scope = retrieval.Scope(body.scope.kind, body.scope.id, tuple(body.scope.ids))
    try:
        code, view = await archive_ask.ask(user, scope, body.question)
    except archive_ask.ArchiveRefused as exc:
        raise _refused(exc) from None
    return JSONResponse(status_code=code, content=view)


@router.post("/synthesis", dependencies=ENABLED)
async def synthesis(
    body: ArchiveSynthesisBody, user: Any = Depends(get_current_user)
) -> JSONResponse:
    try:
        code, view = await archive_ask.ask_section(
            user,
            workshop_id=body.workshopId,
            section_id=body.sectionId,
            prompt=body.prompt,
            workshop_kind=body.workshopKind,
        )
    except archive_ask.ArchiveRefused as exc:
        raise _refused(exc) from None
    return JSONResponse(status_code=code, content=view)


@router.get("/answers", dependencies=ENABLED)
async def list_answers(
    scopeKind: str | None = Query(None, max_length=32),
    scopeId: str | None = Query(None, max_length=64),
    cursor: str | None = Query(None, max_length=64),
    limit: int = Query(LIST_DEFAULT, ge=1, le=answers.LIST_MAX),
    user: Any = Depends(get_current_user),
) -> dict[str, Any]:
    if not scopeKind:
        return await answers.list_mine(user, cursor=cursor, limit=limit)
    try:
        scope = retrieval.checked(retrieval.Scope(scopeKind, scopeId))
    except retrieval.UnknownScope:
        raise _error(
            "VALIDATION_FAILED", "Choose what to list.", status.HTTP_422_UNPROCESSABLE_CONTENT
        ) from None
    return await answers.list_for_scope(user, scope, cursor=cursor, limit=limit)


@router.get("/answers/{answer_id}", dependencies=ENABLED)
async def get_answer(answer_id: str, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    try:
        return await answers.get(user, answer_id)
    except answers.AnswerNotFound:
        raise _not_found() from None


@router.patch("/answers/{answer_id}", dependencies=ENABLED)
async def share_answer(
    answer_id: str, body: ArchiveShareBody, user: Any = Depends(get_current_user)
) -> dict[str, Any]:
    try:
        return await answers.set_shared(user, answer_id, body.shared)
    except answers.AnswerNotFound:
        raise _not_found() from None
    except answers.AnswerForbidden:
        raise _error(
            "FORBIDDEN",
            "Only the person who asked can share this answer.",
            status.HTTP_403_FORBIDDEN,
        ) from None


@router.delete("/answers/{answer_id}", dependencies=ENABLED, status_code=status.HTTP_204_NO_CONTENT)
async def delete_answer(answer_id: str, user: Any = Depends(get_current_user)) -> Response:
    try:
        await answers.delete(user, answer_id)
    except answers.AnswerNotFound:
        raise _not_found() from None
    except answers.AnswerForbidden:
        raise _error(
            "FORBIDDEN",
            "Only the person who asked can delete this answer.",
            status.HTTP_403_FORBIDDEN,
        ) from None
    return Response(status_code=status.HTTP_204_NO_CONTENT)
