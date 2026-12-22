from __future__ import annotations

from datetime import UTC
from typing import Any


def iso(value: Any) -> str | None:
    if value is None:
        return None
    if hasattr(value, "tzinfo"):
        moment = value if value.tzinfo else value.replace(tzinfo=UTC)
        return moment.astimezone(UTC).isoformat().replace("+00:00", "Z")
    return str(value)


def day(value: Any) -> str | None:
    if value is None:
        return None
    return value.date().isoformat() if hasattr(value, "date") else str(value)[:10]


def user_ref(user: Any) -> dict[str, str] | None:
    if user is None:
        return None
    return {"id": str(user.id), "name": str(getattr(user, "name", "") or "").strip()}
