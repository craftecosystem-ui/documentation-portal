from __future__ import annotations

from collections.abc import Sequence
from datetime import UTC, datetime, timedelta
from typing import Any

from app.core.db import db
from app.services.concurrency import gather_reads
from app.services.usage import (
    CLIENT_APPS,
    MAX_RANGE_DAYS,
    MAX_TEMPLATES_PER_QUERY,
    MIN_IDENTIFIED_USERS_FOR_ROUTE,
    UsageRuleViolation,
    ensure_route_template,
    iso_or_none,
)


def _ensure_window(since: datetime, until: datetime) -> tuple[datetime, datetime]:
    for label, value in (("since", since), ("until", until)):
        if not isinstance(value, datetime):
            raise UsageRuleViolation(f"{label} must be a datetime.")
        if value.tzinfo is None or value.utcoffset() is None:
            raise UsageRuleViolation(
                f"{label} must carry a timezone; a naive datetime is read against the server's own "
                f"clock and silently shifts the window."
            )
    if since >= until:
        raise UsageRuleViolation("since must be earlier than until.")
    if until - since > timedelta(days=MAX_RANGE_DAYS):
        raise UsageRuleViolation(
            f"A usage window may be at most {MAX_RANGE_DAYS} days; this one is "
            f"{(until - since).days}. A longer report should be built from a rollup."
        )
    return since, until


def _window_where(since: datetime, until: datetime) -> dict[str, Any]:
    return {"createdAt": {"gte": since, "lt": until}}


def _fold_status(groups: Sequence[Any], key: str) -> dict[str, dict[str, Any]]:
    folded: dict[str, dict[str, Any]] = {}
    for group in groups:
        name = str(group[key])
        entry = folded.setdefault(
            name,
            {
                "requests": 0,
                "ok": 0,
                "clientErrors": 0,
                "serverErrors": 0,
                "_durationTotal": 0.0,
                "maxDurationMs": 0,
            },
        )
        count = int(group["_count"]["_all"])
        status = int(group["statusCode"])
        entry["requests"] += count
        if status >= 500:
            entry["serverErrors"] += count
        elif status >= 400:
            entry["clientErrors"] += count
        else:
            entry["ok"] += count
        avg = (group.get("_avg") or {}).get("durationMs") or 0
        entry["_durationTotal"] += float(avg) * count
        top = (group.get("_max") or {}).get("durationMs") or 0
        entry["maxDurationMs"] = max(entry["maxDurationMs"], int(top))
    for entry in folded.values():
        total = entry.pop("_durationTotal")
        entry["avgDurationMs"] = round(total / entry["requests"]) if entry["requests"] else None
    return folded


async def usage_for_user(user_id: str, since: datetime, until: datetime) -> dict[str, Any]:
    since, until = _ensure_window(since, until)
    if not user_id:
        raise UsageRuleViolation(
            "usage_for_user needs an account id; there is no 'everybody' form."
        )

    groups = await db.usageevent.group_by(
        by=["routeTemplate", "statusCode"],
        count=True,
        avg={"durationMs": True},
        max={"durationMs": True},
        where={"userId": user_id, **_window_where(since, until)},
    )
    folded = _fold_status(groups, "routeTemplate")
    routes = [
        {"routeTemplate": name, **entry}
        for name, entry in sorted(folded.items(), key=lambda kv: (-kv[1]["requests"], kv[0]))
    ]
    return {
        "userId": user_id,
        "from": since,
        "to": until,
        "requests": sum(entry["requests"] for entry in folded.values()),
        "routes": routes,
    }


async def usage_for_routes(
    templates: Sequence[str], since: datetime, until: datetime
) -> dict[str, Any]:
    since, until = _ensure_window(since, until)
    wanted = [ensure_route_template(value) for value in templates]
    if not wanted:
        raise UsageRuleViolation(
            "usage_for_routes needs at least one route template; there is no 'every route' form, "
            "because that is a scan of the whole window and no index serves it."
        )
    if len(wanted) > MAX_TEMPLATES_PER_QUERY:
        raise UsageRuleViolation(
            f"usage_for_routes takes at most {MAX_TEMPLATES_PER_QUERY} templates at a time; this "
            f"call named {len(wanted)}."
        )

    where = {"routeTemplate": {"in": wanted}, **_window_where(since, until)}
    status_groups, identity_groups = await gather_reads(
        db.usageevent.group_by(
            by=["routeTemplate", "statusCode"],
            count=True,
            avg={"durationMs": True},
            max={"durationMs": True},
            where=where,
        ),
        db.usageevent.group_by(by=["routeTemplate", "userId"], count=True, where=where),
    )

    folded = _fold_status(status_groups, "routeTemplate")
    identified: dict[str, int] = dict.fromkeys(wanted, 0)
    for group in identity_groups:
        if group.get("userId"):
            identified[str(group["routeTemplate"])] = (
                identified.get(str(group["routeTemplate"]), 0) + 1
            )

    routes: list[dict[str, Any]] = []
    for name in wanted:
        entry = folded.get(name)
        people = identified.get(name, 0)
        if entry is None:
            routes.append(
                {
                    "routeTemplate": name,
                    "requests": 0,
                    "identifiedUsers": 0,
                    "withheld": False,
                    "ok": 0,
                    "clientErrors": 0,
                    "serverErrors": 0,
                    "avgDurationMs": None,
                    "maxDurationMs": None,
                }
            )
            continue
        if 0 < people < MIN_IDENTIFIED_USERS_FOR_ROUTE:
            routes.append(
                {
                    "routeTemplate": name,
                    "requests": None,
                    "identifiedUsers": None,
                    "withheld": True,
                    "withheldBecause": (
                        f"Fewer than {MIN_IDENTIFIED_USERS_FOR_ROUTE} people used this screen in "
                        f"this period, so it is hidden to keep anyone from being singled out."
                    ),
                    "ok": None,
                    "clientErrors": None,
                    "serverErrors": None,
                    "avgDurationMs": None,
                    "maxDurationMs": None,
                }
            )
            continue
        routes.append(
            {"routeTemplate": name, "identifiedUsers": people, "withheld": False, **entry}
        )

    return {
        "from": since,
        "to": until,
        "minimumIdentifiedUsers": MIN_IDENTIFIED_USERS_FOR_ROUTE,
        "routes": routes,
    }


TIMELINE_BUCKETS: tuple[str, ...] = ("hour", "day")

MAX_TIMELINE_BUCKETS = 750

LATENCY_PERCENTILES: tuple[float, ...] = (0.5, 0.95, 0.99)

MAX_TRAIL_ROWS = 200


def _sql_window(since: datetime, until: datetime) -> tuple[str, str]:
    return (
        since.astimezone(UTC).replace(tzinfo=None).isoformat(sep=" ", timespec="milliseconds"),
        until.astimezone(UTC).replace(tzinfo=None).isoformat(sep=" ", timespec="milliseconds"),
    )


def _checked_templates(templates: Sequence[str]) -> list[str]:
    wanted = [ensure_route_template(value) for value in templates]
    if not wanted:
        raise UsageRuleViolation(
            "This report needs at least one route template; there is no 'every route' form, "
            "because that is a scan of the whole window and no index serves it."
        )
    if len(wanted) > MAX_TEMPLATES_PER_QUERY:
        raise UsageRuleViolation(
            f"At most {MAX_TEMPLATES_PER_QUERY} templates may be named at a time; this call named "
            f"{len(wanted)}."
        )
    return wanted


def _withheld_because(what: str) -> str:
    return (
        f"Fewer than {MIN_IDENTIFIED_USERS_FOR_ROUTE} people are behind {what}, so it is hidden to "
        f"keep anyone from being singled out."
    )


def _withhold(entry: dict[str, Any], keys: Sequence[str], *, what: str) -> dict[str, Any]:
    blanked = dict(entry)
    for key in keys:
        blanked[key] = None
    blanked["withheld"] = True
    blanked["withheldBecause"] = _withheld_because(what)
    return blanked


def _error_rate(requests: Any, client_errors: Any, server_errors: Any) -> float | None:
    total = int(requests or 0)
    if total <= 0:
        return None
    return round((int(client_errors or 0) + int(server_errors or 0)) / total, 4)


async def usage_timeline(
    templates: Sequence[str],
    since: datetime,
    until: datetime,
    *,
    bucket: str = "day",
) -> dict[str, Any]:
    since, until = _ensure_window(since, until)
    wanted = _checked_templates(templates)
    unit = str(bucket or "").strip().lower()
    if unit not in TIMELINE_BUCKETS:
        raise UsageRuleViolation(
            f"A timeline is bucketed by one of {', '.join(TIMELINE_BUCKETS)}; {bucket!r} is "
            f"neither. There is deliberately no finer bucket: below an hour, a series over a screen "
            f"a few people use is one person's afternoon on a page labelled aggregates."
        )
    expected = _expected_buckets(since, until, unit)
    if expected > MAX_TIMELINE_BUCKETS:
        raise UsageRuleViolation(
            f"That period would need {expected} points at one per {unit}, and a chart can show at "
            f"most {MAX_TIMELINE_BUCKETS}. Choose a shorter period, or choose One per day."
        )

    start, end = _sql_window(since, until)
    rows = await db.query_raw(
        """
        SELECT
          to_char(date_trunc($1::text, "createdAt"), 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS bucket,
          COUNT(*)::int                                                        AS requests,
          COUNT(*) FILTER (WHERE "statusCode" < 400)::int                      AS ok,
          COUNT(*) FILTER (WHERE "statusCode" >= 400 AND "statusCode" < 500)::int AS client_errors,
          COUNT(*) FILTER (WHERE "statusCode" >= 500)::int                     AS server_errors,
          COUNT(DISTINCT "userId")::int                                        AS identified_users
        FROM "UsageEvent"
        WHERE "routeTemplate" = ANY($2::text[])
          AND "createdAt" >= $3::timestamp
          AND "createdAt" <  $4::timestamp
        GROUP BY 1
        ORDER BY 1
        """,
        unit,
        wanted,
        start,
        end,
    )

    by_bucket = {str(row["bucket"]): row for row in rows}
    metrics = ("requests", "ok", "clientErrors", "serverErrors", "errorRate", "identifiedUsers")
    series: list[dict[str, Any]] = []
    for label in _bucket_labels(since, until, unit):
        row = by_bucket.get(label)
        if row is None:
            series.append(
                {
                    "bucket": label,
                    "requests": 0,
                    "ok": 0,
                    "clientErrors": 0,
                    "serverErrors": 0,
                    "errorRate": None,
                    "identifiedUsers": 0,
                    "withheld": False,
                }
            )
            continue
        people = int(row["identified_users"] or 0)
        entry = {
            "bucket": label,
            "requests": int(row["requests"] or 0),
            "ok": int(row["ok"] or 0),
            "clientErrors": int(row["client_errors"] or 0),
            "serverErrors": int(row["server_errors"] or 0),
            "errorRate": _error_rate(
                row["requests"], row["client_errors"], row["server_errors"]
            ),
            "identifiedUsers": people,
            "withheld": False,
        }
        if 0 < people < MIN_IDENTIFIED_USERS_FOR_ROUTE:
            entry = _withhold(entry, metrics, what=f"this {unit}")
        series.append(entry)

    return {
        "from": since,
        "to": until,
        "bucket": unit,
        "templates": wanted,
        "minimumIdentifiedUsers": MIN_IDENTIFIED_USERS_FOR_ROUTE,
        "maxBuckets": MAX_TIMELINE_BUCKETS,
        "series": series,
    }


def _expected_buckets(since: datetime, until: datetime, unit: str) -> int:
    step = timedelta(hours=1) if unit == "hour" else timedelta(days=1)
    first = _floor_to(since, unit)
    span = until - first
    return max(1, -(-int(span.total_seconds()) // int(step.total_seconds())))


def _floor_to(moment: datetime, unit: str) -> datetime:
    at_utc = moment.astimezone(UTC)
    if unit == "hour":
        return at_utc.replace(minute=0, second=0, microsecond=0)
    return at_utc.replace(hour=0, minute=0, second=0, microsecond=0)


def _bucket_labels(since: datetime, until: datetime, unit: str) -> list[str]:
    step = timedelta(hours=1) if unit == "hour" else timedelta(days=1)
    labels: list[str] = []
    cursor = _floor_to(since, unit)
    while cursor < until and len(labels) <= MAX_TIMELINE_BUCKETS:
        labels.append(cursor.strftime("%Y-%m-%dT%H:%M:%SZ"))
        cursor += step
    return labels


async def usage_latency(
    templates: Sequence[str], since: datetime, until: datetime
) -> dict[str, Any]:
    since, until = _ensure_window(since, until)
    wanted = _checked_templates(templates)
    start, end = _sql_window(since, until)

    rows = await db.query_raw(
        """
        SELECT
          "routeTemplate"                                                       AS template,
          COUNT(*)::int                                                         AS requests,
          COUNT(DISTINCT "userId")::int                                         AS identified_users,
          percentile_cont(0.5)  WITHIN GROUP (ORDER BY "durationMs")            AS p50,
          percentile_cont(0.95) WITHIN GROUP (ORDER BY "durationMs")            AS p95,
          percentile_cont(0.99) WITHIN GROUP (ORDER BY "durationMs")            AS p99,
          MAX("durationMs")::int                                                AS max_ms
        FROM "UsageEvent"
        WHERE "routeTemplate" = ANY($1::text[])
          AND "createdAt" >= $2::timestamp
          AND "createdAt" <  $3::timestamp
        GROUP BY 1
        """,
        wanted,
        start,
        end,
    )

    by_template = {str(row["template"]): row for row in rows}
    metrics = ("requests", "identifiedUsers", "p50Ms", "p95Ms", "p99Ms", "maxDurationMs")
    out: list[dict[str, Any]] = []
    for name in wanted:
        row = by_template.get(name)
        if row is None:
            out.append(
                {
                    "routeTemplate": name,
                    "requests": 0,
                    "identifiedUsers": 0,
                    "withheld": False,
                    "p50Ms": None,
                    "p95Ms": None,
                    "p99Ms": None,
                    "maxDurationMs": None,
                }
            )
            continue
        people = int(row["identified_users"] or 0)
        entry = {
            "routeTemplate": name,
            "requests": int(row["requests"] or 0),
            "identifiedUsers": people,
            "withheld": False,
            "p50Ms": _round_ms(row["p50"]),
            "p95Ms": _round_ms(row["p95"]),
            "p99Ms": _round_ms(row["p99"]),
            "maxDurationMs": int(row["max_ms"] or 0),
        }
        if 0 < people < MIN_IDENTIFIED_USERS_FOR_ROUTE:
            entry = _withhold(entry, metrics, what="this screen in this period")
        out.append(entry)

    return {
        "from": since,
        "to": until,
        "percentiles": [f"p{int(value * 100)}" for value in LATENCY_PERCENTILES],
        "minimumIdentifiedUsers": MIN_IDENTIFIED_USERS_FOR_ROUTE,
        "routes": out,
    }


def _round_ms(value: Any) -> int | None:
    if value is None:
        return None
    return round(float(value))


async def usage_clients(
    templates: Sequence[str], since: datetime, until: datetime
) -> dict[str, Any]:
    since, until = _ensure_window(since, until)
    wanted = _checked_templates(templates)
    start, end = _sql_window(since, until)

    rows = await db.query_raw(
        """
        SELECT
          "clientApp"                                                           AS client,
          COUNT(*)::int                                                         AS requests,
          COUNT(*) FILTER (WHERE "statusCode" < 400)::int                       AS ok,
          COUNT(*) FILTER (WHERE "statusCode" >= 400 AND "statusCode" < 500)::int AS client_errors,
          COUNT(*) FILTER (WHERE "statusCode" >= 500)::int                      AS server_errors,
          COUNT(DISTINCT "userId")::int                                         AS identified_users,
          AVG("durationMs")                                                     AS avg_ms
        FROM "UsageEvent"
        WHERE "routeTemplate" = ANY($1::text[])
          AND "createdAt" >= $2::timestamp
          AND "createdAt" <  $3::timestamp
        GROUP BY 1
        """,
        wanted,
        start,
        end,
    )

    by_client = {str(row["client"]): row for row in rows}
    metrics = (
        "requests",
        "ok",
        "clientErrors",
        "serverErrors",
        "errorRate",
        "identifiedUsers",
        "avgDurationMs",
    )
    out: list[dict[str, Any]] = []
    known = sorted(CLIENT_APPS)
    for name in known + sorted(set(by_client) - set(known)):
        row = by_client.get(name)
        if row is None:
            out.append(
                {
                    "clientApp": name,
                    "requests": 0,
                    "ok": 0,
                    "clientErrors": 0,
                    "serverErrors": 0,
                    "errorRate": None,
                    "identifiedUsers": 0,
                    "avgDurationMs": None,
                    "withheld": False,
                }
            )
            continue
        people = int(row["identified_users"] or 0)
        entry = {
            "clientApp": name,
            "requests": int(row["requests"] or 0),
            "ok": int(row["ok"] or 0),
            "clientErrors": int(row["client_errors"] or 0),
            "serverErrors": int(row["server_errors"] or 0),
            "errorRate": _error_rate(
                row["requests"], row["client_errors"], row["server_errors"]
            ),
            "identifiedUsers": people,
            "avgDurationMs": _round_ms(row["avg_ms"]),
            "withheld": False,
        }
        if 0 < people < MIN_IDENTIFIED_USERS_FOR_ROUTE:
            entry = _withhold(entry, metrics, what="this client in this period")
        out.append(entry)

    return {
        "from": since,
        "to": until,
        "templates": wanted,
        "minimumIdentifiedUsers": MIN_IDENTIFIED_USERS_FOR_ROUTE,
        "clients": out,
    }



async def trail_for_user(
    user_id: str,
    since: datetime,
    until: datetime,
    *,
    limit: int = MAX_TRAIL_ROWS,
    offset: int = 0,
) -> dict[str, Any]:
    since, until = _ensure_window(since, until)
    if not user_id:
        raise UsageRuleViolation(
            "trail_for_user needs an account id; there is no 'everybody' form, and there is no "
            "filter that would make one."
        )
    take = max(1, min(int(limit), MAX_TRAIL_ROWS))
    skip = max(0, int(offset))

    rows = await db.usageevent.find_many(
        where={"userId": user_id, **_window_where(since, until)},
        order=[{"createdAt": "desc"}, {"id": "desc"}],
        take=take,
        skip=skip,
    )
    return {
        "userId": user_id,
        "from": since,
        "to": until,
        "limit": take,
        "offset": skip,
        "maxRows": MAX_TRAIL_ROWS,
        "events": [
            {
                "id": getattr(row, "id", None),
                "routeTemplate": getattr(row, "routeTemplate", None),
                "method": getattr(row, "method", None),
                "statusCode": getattr(row, "statusCode", None),
                "durationMs": getattr(row, "durationMs", None),
                "clientApp": getattr(row, "clientApp", None),
                "consentState": getattr(row, "consentState", None),
                "consentBasis": getattr(row, "consentBasis", None),
                "at": iso_or_none(getattr(row, "createdAt", None)),
            }
            for row in rows
        ],
    }
