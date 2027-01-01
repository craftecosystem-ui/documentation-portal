from __future__ import annotations

from typing import Any

from app.core.db import db
from app.core.deps import has_rank, is_content_admin
from app.questionnaire.live import is_live, live_media_where
from app.services import transcript_portal
from app.services.themes.errors import forbidden, not_found

CODER_ROLE = "RESEARCHER"
NOT_A_CODER = "Theme coding is open to researchers and above."
NOT_THE_EDITOR = "Only the codebook's creator or an admin can change it."
NOT_THE_TAGGER = "Only the person who added this tag or an admin can remove it."


def user_id(user: Any) -> str:
    return str(getattr(user, "id", "") or "")


def may_code(user: Any) -> bool:
    return bool(user) and has_rank(user, CODER_ROLE)


def require_coder(user: Any) -> None:
    if not may_code(user):
        raise forbidden(NOT_A_CODER)


def may_edit_codebook(user: Any, codebook: Any) -> bool:
    return may_code(user) and (is_content_admin(user) or codebook.createdById == user_id(user))


def require_codebook_editor(user: Any, codebook: Any) -> None:
    if not may_edit_codebook(user, codebook):
        raise forbidden(NOT_THE_EDITOR)


def may_delete_tag(user: Any, tag: Any) -> bool:
    return may_code(user) and (is_content_admin(user) or (tag.createdById or "") == user_id(user))


def may_see_spend(user: Any) -> bool:
    return bool(is_content_admin(user))


async def readable_media_ids(media_ids: list[str], viewer: Any) -> set[str]:
    wanted = list(dict.fromkeys(i for i in media_ids if i))
    if not wanted:
        return set()
    rows = await db.mediafile.find_many(where=live_media_where({"id": {"in": wanted}}))
    return await transcript_portal.readable_ids(rows, viewer)


async def require_media(media_id: str, viewer: Any) -> Any:
    media = await db.mediafile.find_unique(where={"id": media_id})
    if media is None or not is_live(media) or str(media.id) not in await transcript_portal.readable_ids([media], viewer):
        raise not_found()
    return media


_LIVE_ANSWERS = (
    'SELECT a."id" FROM "QuestionnaireAnswer" a '
    'JOIN "QuestionnaireAnswerRevision" rv ON rv."id" = a."currentRevisionId" '
    'JOIN "QuestionnaireInterview" si ON si."id" = rv."sessionId" AND si."deletedAt" IS NULL '
    'WHERE a."id" = ANY($1::text[])'
)


async def readable_answer_ids(answer_ids: list[str], viewer: Any) -> set[str]:
    wanted = list(dict.fromkeys(i for i in answer_ids if i))
    if not wanted or not may_code(viewer):
        return set()
    rows = await db.query_raw(_LIVE_ANSWERS, wanted)
    return {str(row["id"]) for row in rows}


async def require_answer(answer_id: str, viewer: Any) -> None:
    if answer_id not in await readable_answer_ids([answer_id], viewer):
        raise not_found()
