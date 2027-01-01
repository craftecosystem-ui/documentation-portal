from __future__ import annotations

from typing import Any

LIVE_MEDIA: dict[str, Any] = {"removedAt": None, "apart": False}

LIVE_MEDIA_SQL = 'm."removedAt" IS NULL AND NOT m."apart"'


def live_media_where(where: dict[str, Any] | None = None, *, always: bool = True) -> dict[str, Any]:
    del always
    if not where:
        return dict(LIVE_MEDIA)
    return {"AND": [where, *({key: value} for key, value in LIVE_MEDIA.items())]}


def is_live(media: Any) -> bool:
    read = media.get if isinstance(media, dict) else lambda key: getattr(media, key, None)
    return read("removedAt") is None and not read("apart")


LIVE_SESSION_SQL = 'i."deletedAt" IS NULL AND i."mergedIntoId" IS NULL'


def live_session_where(where: dict[str, Any] | None = None) -> dict[str, Any]:
    clause = {"deletedAt": None, "mergedIntoId": None}
    if not where:
        return clause
    return {"AND": [where, clause]}
