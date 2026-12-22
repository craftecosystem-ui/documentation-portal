from __future__ import annotations

from collections.abc import Sequence
from datetime import datetime
from typing import Any

from app.core.db import db
from app.services import usage
from app.services.screen_registry import SCREEN_CLIENTS, VIEW_ACTION, screen_registry
from app.services.usage_reports import (
    MAX_TIMELINE_BUCKETS,
    TIMELINE_BUCKETS,
    _bucket_labels,
    _ensure_window,
    _expected_buckets,
    _round_ms,
    _sql_window,
    _withhold,
)

CLIENT_FILTERS: tuple[str, ...] = ("all", *SCREEN_CLIENTS)

SCREENS_PAGE = 60

TOP_SCREENS_PER_ACTION = 5

SCREEN_METRICS: tuple[str, ...] = (
    "views",
    "identifiedUsers",
    "avgDurationMs",
    "p50DurationMs",
    "timeMs",
    "actions",
)

CLIENT_METRICS: tuple[str, ...] = ("views", "identifiedUsers", "avgDurationMs", "timeMs")


def checked_client(raw: str | None) -> str:
    value = (raw or "all").strip().lower()
    if value not in CLIENT_FILTERS:
        raise usage.UsageRuleViolation(f"client is one of {', '.join(CLIENT_FILTERS)}; {raw!r} is none of them.")
    return value


def checked_screen(raw: str | None) -> str | None:
    if raw is None or not raw.strip():
        return None
    name = raw.strip()
    if not screen_registry().knows(name):
        raise usage.UsageRuleViolation(f"{name!r} is not a registered screen.")
    return name


def checked_cursor(raw: str | None) -> int:
    if raw is None or raw == "":
        return 0
    if not raw.isdigit():
        raise usage.UsageRuleViolation("cursor is the nextCursor of the previous page.")
    return int(raw)


def window_block(since: datetime, until: datetime) -> dict[str, Any]:
    return {
        "from": since,
        "to": until,
        "days": round((until - since).total_seconds() / 86400, 2),
        "maxDays": usage.MAX_RANGE_DAYS,
        "interval": "[from, to)",
        "naiveDatesReadAs": "UTC",
    }


def _people_guard(entry: dict[str, Any], keys: Sequence[str], what: str) -> dict[str, Any]:
    people = int(entry.get("identifiedUsers") or 0)
    if 0 < people < usage.MIN_IDENTIFIED_USERS_FOR_ROUTE:
        return _withhold(entry, keys, what=what)
    return {**entry, "withheld": False, "withheldBecause": None}


def _visit_numbers(row: Any | None) -> dict[str, Any]:
    if row is None:
        return {"views": 0, "identifiedUsers": 0, "avgDurationMs": None, "p50DurationMs": None, "timeMs": 0}
    views = int(row["views"] or 0)
    time_ms = int(row["time_ms"] or 0)
    return {
        "views": views,
        "identifiedUsers": int(row["identified_users"] or 0),
        "avgDurationMs": round(time_ms / views) if views else None,
        "p50DurationMs": _round_ms(row["p50_ms"]),
        "timeMs": time_ms,
    }


async def _visit_rows(start: str, end: str) -> list[Any]:
    return await db.query_raw(
        """
        SELECT
          screen                                                            AS screen,
          "clientApp"                                                       AS client,
          GROUPING("clientApp")::int                                        AS all_clients,
          COUNT(*) FILTER (WHERE action = $1)::int                          AS views,
          COALESCE(SUM("durationMs"), 0)::bigint                           AS time_ms,
          percentile_cont(0.5) WITHIN GROUP (ORDER BY "durationMs")         AS p50_ms,
          COUNT(DISTINCT "userId")::int                                     AS identified_users
        FROM "ScreenEvent"
        WHERE "occurredAt" >= $2::timestamp
          AND "occurredAt" <  $3::timestamp
        GROUP BY GROUPING SETS ((screen, "clientApp"), (screen))
        """,
        VIEW_ACTION,
        start,
        end,
    )


async def _action_rows(start: str, end: str) -> list[Any]:
    return await db.query_raw(
        """
        SELECT screen AS screen, action AS action, "clientApp" AS client,
               COUNT(*)::int AS events, COUNT(DISTINCT "userId")::int AS identified_users
        FROM "ScreenEvent"
        WHERE action <> $1
          AND "durationMs" IS NULL
          AND "occurredAt" >= $2::timestamp
          AND "occurredAt" <  $3::timestamp
        GROUP BY screen, action, "clientApp"
        """,
        VIEW_ACTION,
        start,
        end,
    )


def _split_visits(rows: Sequence[Any]) -> tuple[dict[str, Any], dict[tuple[str, str], Any]]:
    whole: dict[str, Any] = {}
    per_client: dict[tuple[str, str], Any] = {}
    for row in rows:
        if int(row["all_clients"] or 0):
            whole[str(row["screen"])] = row
        else:
            per_client[(str(row["screen"]), str(row["client"]))] = row
    return whole, per_client


def _action_counts(rows: Sequence[Any], client: str) -> dict[str, dict[str, int]]:
    counts: dict[str, dict[str, int]] = {}
    for row in rows:
        if client != "all" and row["client"] != client:
            continue
        per_screen = counts.setdefault(str(row["screen"]), {})
        per_screen[str(row["action"])] = per_screen.get(str(row["action"]), 0) + int(row["events"] or 0)
    return counts


def _client_split(name: str, per_client: dict[tuple[str, str], Any]) -> dict[str, Any]:
    split = {
        app: _people_guard(
            _visit_numbers(per_client.get((name, app))),
            CLIENT_METRICS,
            f"this screen on {app} in this period",
        )
        for app in SCREEN_CLIENTS
    }
    if any(entry["withheld"] for entry in split.values()):
        return {
            app: entry if entry["withheld"] else _withhold(entry, CLIENT_METRICS, what="the other app's share of this screen")
            for app, entry in split.items()
        }
    return split


def _action_split(action: str, by_client: dict[tuple[str, str], Any]) -> dict[str, int] | None:
    rows = {app: by_client.get((action, app)) for app in SCREEN_CLIENTS}
    if any(row is not None and 0 < int(row["identified_users"]) < usage.MIN_IDENTIFIED_USERS_FOR_ROUTE for row in rows.values()):
        return None
    return {app: int(row["events"]) if row is not None else 0 for app, row in rows.items()}


def _notes(client: str) -> list[str]:
    notes = [
        f"A screen, action or day behind 1 to {usage.MIN_IDENTIFIED_USERS_FOR_ROUTE - 1} named people is "
        "hidden, so nobody can be singled out.",
        "Time counts only while the screen is in front of the person, at most 30 minutes a visit; "
        "a visit shorter than a quarter of a second is not counted.",
        "Actions are counted when the server accepts them, on the screen that was open.",
    ]
    if client != "all":
        notes.append(f"Only {'web' if client == 'web' else 'Android'} visits are counted in the main figures.")
    return notes


async def screens_report(
    since: datetime, until: datetime, *, client: str = "all", cursor: int = 0
) -> dict[str, Any]:
    since, until = _ensure_window(since, until)
    start, end = _sql_window(since, until)
    visits = await _visit_rows(start, end)
    actions = _action_counts(await _action_rows(start, end), client)
    whole, per_client = _split_visits(visits)
    registry = screen_registry()
    vocabulary = registry.counted_actions

    entries: list[dict[str, Any]] = []
    for name in registry.names():
        main = whole.get(name) if client == "all" else per_client.get((name, client))
        counted = actions.get(name, {})
        entry = _people_guard(
            {
                "screen": name,
                "label": registry.label(name),
                **_visit_numbers(main),
                "actions": {action: counted.get(action, 0) for action in vocabulary},
            },
            SCREEN_METRICS,
            "this screen in this period",
        )
        entry["byClient"] = _client_split(name, per_client)
        entries.append(entry)
    entries.sort(key=lambda row: (-(row["views"] or 0), -(row["timeMs"] or 0), row["screen"]))
    page = entries[cursor:cursor + SCREENS_PAGE]
    following = cursor + SCREENS_PAGE
    return {
        "window": window_block(since, until),
        "client": client,
        "total": len(entries),
        "screens": page,
        "nextCursor": str(following) if following < len(entries) else None,
        "minimumIdentifiedUsers": usage.MIN_IDENTIFIED_USERS_FOR_ROUTE,
        "notes": _notes(client),
    }


async def actions_report(
    since: datetime, until: datetime, *, client: str = "all", screen: str | None = None
) -> dict[str, Any]:
    since, until = _ensure_window(since, until)
    start, end = _sql_window(since, until)
    params: list[Any] = [VIEW_ACTION, start, end]
    scope = ""
    if screen is not None:
        params.append(screen)
        scope = f"AND screen = ${len(params)}"
    rows = await db.query_raw(
        f"""
        SELECT action AS action, screen AS screen, "clientApp" AS client,
               GROUPING(screen)::int AS all_screens, GROUPING("clientApp")::int AS all_clients,
               COUNT(*)::int AS events, COUNT(DISTINCT "userId")::int AS identified_users
        FROM "ScreenEvent"
        WHERE action <> $1
          AND "durationMs" IS NULL
          AND "occurredAt" >= $2::timestamp
          AND "occurredAt" <  $3::timestamp
          {scope}
        GROUP BY GROUPING SETS ((action), (action, "clientApp"), (action, screen))
        """,
        *params,
    )
    filtered: list[Any] = []
    if client != "all":
        params.append(client)
        filtered = await db.query_raw(
            f"""
            SELECT action AS action, screen AS screen, GROUPING(screen)::int AS all_screens,
                   COUNT(*)::int AS events, COUNT(DISTINCT "userId")::int AS identified_users
            FROM "ScreenEvent"
            WHERE action <> $1
              AND "durationMs" IS NULL
              AND "clientApp" = ${len(params)}
              AND "occurredAt" >= $2::timestamp
              AND "occurredAt" <  $3::timestamp
              {scope}
            GROUP BY GROUPING SETS ((action), (action, screen))
            """,
            *params,
        )
    totals: dict[str, Any] = {}
    by_client: dict[tuple[str, str], Any] = {}
    by_screen: dict[str, list[Any]] = {}
    for row in rows:
        action = str(row["action"])
        if int(row["all_screens"]) and int(row["all_clients"]):
            totals[action] = row
        elif int(row["all_screens"]):
            by_client[(action, str(row["client"]))] = row
        elif client == "all":
            by_screen.setdefault(action, []).append(row)
    if client != "all":
        totals = {}
        for row in filtered:
            action = str(row["action"])
            if int(row["all_screens"]):
                totals[action] = row
            else:
                by_screen.setdefault(action, []).append(row)

    registry = screen_registry()
    out: list[dict[str, Any]] = []
    for action in registry.counted_actions:
        row = totals.get(action)
        people = int(row["identified_users"]) if row else 0
        shown = [
            {"screen": str(item["screen"]), "label": registry.label(str(item["screen"])), "count": int(item["events"])}
            for item in sorted(by_screen.get(action, []), key=lambda item: (-int(item["events"]), str(item["screen"])))
            if not 0 < int(item["identified_users"]) < usage.MIN_IDENTIFIED_USERS_FOR_ROUTE
        ][:TOP_SCREENS_PER_ACTION]
        entry = _people_guard(
            {
                "action": action,
                "count": int(row["events"]) if row else 0,
                "identifiedUsers": people,
                "byClient": _action_split(action, by_client),
                "topScreens": shown,
            },
            ("count", "identifiedUsers", "byClient", "topScreens"),
            "this action in this period",
        )
        out.append(entry)
    out.sort(key=lambda entry: (-(entry["count"] or 0), entry["action"]))
    return {
        "window": window_block(since, until),
        "client": client,
        "screen": screen,
        "actions": out,
        "minimumIdentifiedUsers": usage.MIN_IDENTIFIED_USERS_FOR_ROUTE,
        "notes": _notes(client),
    }


async def timeline_report(
    since: datetime,
    until: datetime,
    *,
    bucket: str = "day",
    client: str = "all",
    screen: str | None = None,
) -> dict[str, Any]:
    since, until = _ensure_window(since, until)
    unit = str(bucket or "").strip().lower()
    if unit not in TIMELINE_BUCKETS:
        raise usage.UsageRuleViolation(f"bucket is one of {', '.join(TIMELINE_BUCKETS)}; {bucket!r} is neither.")
    expected = _expected_buckets(since, until, unit)
    if expected > MAX_TIMELINE_BUCKETS:
        raise usage.UsageRuleViolation(
            f"That period needs {expected} points at one per {unit}; a chart shows at most "
            f"{MAX_TIMELINE_BUCKETS}. Choose a shorter period or one point per day."
        )
    start, end = _sql_window(since, until)
    params: list[Any] = [unit, VIEW_ACTION, start, end]
    scope = ""
    if screen is not None:
        params.append(screen)
        scope += f" AND screen = ${len(params)}"
    if client != "all":
        params.append(client)
        scope += f' AND "clientApp" = ${len(params)}'
    rows = await db.query_raw(
        f"""
        SELECT
          to_char(date_trunc($1::text, "occurredAt"), 'YYYY-MM-DD"T"HH24:MI:SS"Z"')   AS bucket,
          COUNT(*) FILTER (WHERE action = $2)::int                                    AS views,
          COALESCE(SUM("durationMs"), 0)::bigint                                      AS time_ms,
          COUNT(*) FILTER (WHERE action <> $2 AND "durationMs" IS NULL)::int          AS actions,
          COUNT(DISTINCT "userId")::int                                               AS identified_users
        FROM "ScreenEvent"
        WHERE "occurredAt" >= $3::timestamp
          AND "occurredAt" <  $4::timestamp
          {scope}
        GROUP BY 1
        """,
        *params,
    )
    by_bucket = {str(row["bucket"]): row for row in rows}
    series = []
    for label in _bucket_labels(since, until, unit):
        row = by_bucket.get(label)
        series.append(
            _people_guard(
                {
                    "bucket": label,
                    "views": int(row["views"]) if row else 0,
                    "timeMs": int(row["time_ms"]) if row else 0,
                    "actions": int(row["actions"]) if row else 0,
                    "identifiedUsers": int(row["identified_users"]) if row else 0,
                },
                ("views", "timeMs", "actions", "identifiedUsers"),
                f"this {unit}",
            )
        )
    return {
        "window": window_block(since, until),
        "bucket": unit,
        "client": client,
        "screen": screen,
        "series": series,
        "minimumIdentifiedUsers": usage.MIN_IDENTIFIED_USERS_FOR_ROUTE,
        "notes": _notes(client),
    }
