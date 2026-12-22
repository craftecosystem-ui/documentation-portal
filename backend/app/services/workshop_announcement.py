from __future__ import annotations

from dataclasses import dataclass
from datetime import UTC, date, datetime, timedelta, timezone
from typing import Any

KIND = "WORKSHOP_ANNOUNCEMENT"
TOPIC_PREFIX = "announce"
IST = timezone(timedelta(hours=5, minutes=30), "IST")


def topic(workshop_id: str) -> str:
    return f"{TOPIC_PREFIX}:{workshop_id}"


def dedupe_key(workshop_id: str, user_id: str) -> str:
    return f"{TOPIC_PREFIX}:{workshop_id}:{user_id}"


def workshop_path(workshop_id: Any) -> str:
    return f"/workshops/{workshop_id}"


def _day(value: Any) -> date | None:
    if isinstance(value, datetime):
        moment = value if value.tzinfo is not None else value.replace(tzinfo=UTC)
        return moment.astimezone(IST).date()
    if isinstance(value, date):
        return value
    if isinstance(value, str) and value.strip():
        try:
            return _day(datetime.fromisoformat(value.strip()))
        except ValueError:
            return None
    return None


def _day_words(day: date) -> str:
    return f"{day.day} {day.strftime('%B %Y')}"


def dates_words(start: Any, end: Any) -> str | None:
    first, last = _day(start), _day(end)
    if first is None:
        return None
    if last is None or last == first:
        return _day_words(first)
    if (first.year, first.month) == (last.year, last.month):
        return f"{first.day}–{last.day} {last.strftime('%B %Y')}"
    if first.year == last.year:
        return f"{first.day} {first.strftime('%B')} – {last.day} {last.strftime('%B %Y')}"
    return f"{_day_words(first)} – {_day_words(last)}"


def params_for(workshop: Any, *, actor_name: Any, message: str | None) -> dict[str, Any]:
    def read(name: str) -> Any:
        return workshop.get(name) if isinstance(workshop, dict) else getattr(workshop, name, None)

    start, end = read("startDate"), read("endDate")
    return {
        "workshopId": str(read("id") or ""),
        "workshopTitle": str(read("title") or "").strip(),
        "place": str(read("place") or "").strip() or None,
        "startDate": start.isoformat() if isinstance(start, datetime) else start,
        "endDate": end.isoformat() if isinstance(end, datetime) else end,
        "actorName": str(actor_name or "").strip() or None,
        "message": (message or "").strip() or None,
    }


@dataclass(frozen=True)
class Announcement:
    subject: str
    lead: str
    facts: list[str]
    message: str | None
    button: str
    path: str
    why: str


def compose(params: dict[str, Any]) -> Announcement:
    title = str(params.get("workshopTitle") or "a field visit").strip()
    actor = str(params.get("actorName") or "").strip()
    facts = []
    when = dates_words(params.get("startDate"), params.get("endDate"))
    if when:
        facts.append(f"When: {when}")
    place = str(params.get("place") or "").strip()
    if place:
        facts.append(f"Where: {place}")
    lead = f"{actor or 'The organiser'} has added you to “{title}”."
    why = "You get this because you are on this visit's team."
    return Announcement(
        subject=f"You're on the team for “{title}”",
        lead=lead,
        facts=facts,
        message=str(params.get("message") or "").strip() or None,
        button="Open the workshop",
        path=workshop_path(params.get("workshopId") or ""),
        why=why,
    )
