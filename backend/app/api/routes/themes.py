from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Depends, Query, Response, status
from fastapi.responses import JSONResponse

from app.core.deps import get_current_user
from app.services import naming
from app.services.themes import (
    access,
    cap,
    codebooks,
    export,
    matrix,
    runs,
    scope as scopes,
    sources,
    suggest,
    tags,
)
from app.services.themes.errors import CapRefused
from app.services.themes.schemas import (
    CodebookCreate,
    CodebookPatch,
    SuggestionCreate,
    TagCreate,
    TagDecision,
    ThemeCreate,
    ThemePatch,
)

router = APIRouter(prefix="/themes", tags=["themes"])

ID = Query(None, max_length=64)


@router.get("/codebooks")
async def list_codebooks(
    scope: str | None = Query(None, max_length=32),
    scopeId: str | None = ID,
    mediaId: str | None = ID,
    archived: bool = False,
    q: str | None = Query(None, max_length=120),
    user: Any = Depends(get_current_user),
) -> dict[str, Any]:
    return await codebooks.list_codebooks(
        user, kind=scope, scope_id=scopeId, media_id=mediaId, archived=archived, q=q
    )


@router.post("/codebooks", status_code=status.HTTP_201_CREATED)
async def create_codebook(body: CodebookCreate, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    return await codebooks.create(body, user)


@router.get("/codebooks/{codebook_id}")
async def get_codebook(codebook_id: str, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    return await codebooks.detail(codebook_id, user)


@router.patch("/codebooks/{codebook_id}")
async def patch_codebook(
    codebook_id: str, body: CodebookPatch, user: Any = Depends(get_current_user)
) -> dict[str, Any]:
    return await codebooks.patch(codebook_id, body, user)


@router.post("/codebooks/{codebook_id}/themes", status_code=status.HTTP_201_CREATED)
async def create_theme(
    codebook_id: str, body: ThemeCreate, user: Any = Depends(get_current_user)
) -> dict[str, Any]:
    return await codebooks.create_theme(codebook_id, body, user)


@router.patch("/{theme_id}")
async def patch_theme(theme_id: str, body: ThemePatch, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    return await codebooks.patch_theme(theme_id, body, user)


@router.get("/options")
async def options(
    kind: str = Query(..., max_length=32),
    q: str | None = Query(None, max_length=120),
    user: Any = Depends(get_current_user),
) -> dict[str, Any]:
    access.require_coder(user)
    return {"items": await scopes.options(kind, q, user)}


@router.get("/tags")
async def list_tags(
    mediaId: str | None = ID,
    answerId: str | None = ID,
    themeId: str | None = ID,
    codebookId: str | None = ID,
    status_filter: str | None = Query(None, alias="status", max_length=16),
    cursor: str | None = ID,
    limit: int = Query(tags.PAGE_DEFAULT, ge=1, le=tags.PAGE_MAX),
    user: Any = Depends(get_current_user),
) -> dict[str, Any]:
    return await tags.list_tags(
        user,
        media_id=mediaId,
        answer_id=answerId,
        theme_id=themeId,
        codebook_id=codebookId,
        status=status_filter,
        cursor=cursor,
        limit=limit,
    )


@router.post("/tags", status_code=status.HTTP_201_CREATED)
async def create_tag(body: TagCreate, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    return await tags.create(body, user)


@router.post("/tags/{tag_id}/decision")
async def decide(tag_id: str, body: TagDecision, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    return await tags.decide(tag_id, body, user)


@router.delete("/tags/{tag_id}", status_code=status.HTTP_204_NO_CONTENT)
async def delete_tag(tag_id: str, user: Any = Depends(get_current_user)) -> Response:
    await tags.delete(tag_id, user)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.post("/codebooks/{codebook_id}/suggestions", status_code=status.HTTP_202_ACCEPTED, response_model=None)
async def create_suggestions(
    codebook_id: str, body: SuggestionCreate, user: Any = Depends(get_current_user)
) -> dict[str, Any] | JSONResponse:
    try:
        return await suggest.create_run(codebook_id, body, user)
    except CapRefused as exc:
        return cap.response(exc)


@router.get("/suggestions/{run_id}")
async def get_suggestions(run_id: str, user: Any = Depends(get_current_user)) -> dict[str, Any]:
    return await runs.get_run(run_id, user)


@router.get("/codebooks/{codebook_id}/matrix")
async def get_matrix(
    codebook_id: str, cursor: str | None = ID, user: Any = Depends(get_current_user)
) -> dict[str, Any]:
    return await matrix.matrix(codebook_id, user, cursor=cursor)


@router.get("/codebooks/{codebook_id}/matrix/cell")
async def get_matrix_cell(
    codebook_id: str,
    themeId: str = Query(..., max_length=64),
    row: str = Query(..., max_length=80),
    user: Any = Depends(get_current_user),
) -> dict[str, Any]:
    return await matrix.cell(codebook_id, user, theme_id=themeId, row=row)


@router.get("/codebooks/{codebook_id}/recordings")
async def get_recordings(
    codebook_id: str,
    q: str | None = Query(None, max_length=120),
    cursor: str | None = Query(None, max_length=120),
    user: Any = Depends(get_current_user),
) -> dict[str, Any]:
    return await sources.recordings(codebook_id, user, q=q, cursor=cursor)


@router.get("/codebooks/{codebook_id}/answers")
async def get_answers(
    codebook_id: str,
    interviewId: str | None = ID,
    cursor: str | None = ID,
    user: Any = Depends(get_current_user),
) -> dict[str, Any]:
    return await sources.answers(codebook_id, user, interview_id=interviewId, cursor=cursor)


@router.get("/codebooks/{codebook_id}/export")
async def export_codebook(
    codebook_id: str,
    format: str = Query("xlsx", pattern="^(xlsx|csv)$"),
    user: Any = Depends(get_current_user),
) -> Response:
    made = await export.export(codebook_id, user, fmt=format)
    headers = {"Content-Disposition": naming.content_disposition(made.filename), "Cache-Control": "no-store"}
    if made.capped:
        headers["X-Themes-Capped"] = str(matrix.TAGGED_MAX)
    return Response(content=made.body, media_type=made.media_type, headers=headers)
