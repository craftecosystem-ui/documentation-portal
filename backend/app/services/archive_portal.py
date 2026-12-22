from __future__ import annotations

from collections.abc import Callable
from typing import Any

from app.core.roles import is_content_admin as _is_content_admin
from app.services import transcript_portal

SCOPE_KINDS: tuple[str, ...] = ()


def is_content_admin(user: Any) -> bool:
    return bool(_is_content_admin(user))


def may_see_spend(user: Any) -> bool:
    return transcript_portal.may_see_spend(user)


async def readable_ids(rows: list[Any], viewer: Any) -> set[str]:
    return await transcript_portal.readable_ids(rows, viewer)


async def may_send(media: Any) -> tuple[bool, str | None]:
    return await transcript_portal.may_send(media)


def scope_sql(kind: str, alias: str, bind: Callable[[Any], str], scope_id: str) -> str | None:
    return None


async def scope_label(kind: str, scope_id: str, viewer: Any) -> str | None:
    return None
