from __future__ import annotations

import argparse
import asyncio
import hashlib
import json
import random
import statistics
import sys
import time
from collections.abc import Awaitable, Callable
from dataclasses import dataclass
from pathlib import Path
from typing import Any
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit

VOLATILE = frozenset({"generatedAt", "expiresAt", "signedUrl", "requestId", "serverTime", "elapsedMs"})
SIGNING_PARAMS = frozenset({"X-Amz-Date", "X-Amz-Signature", "X-Amz-Credential", "X-Amz-Security-Token"})
BATCH_IDS = ",".join(f"pm-{n}" for n in range(1, 51))
FIELD_VOICES_TOKEN = "perf-bench-cross-portal-token-0123456789"
COLD_REPEATS = 3
JITTER_RUNS = 3
JITTER_MS = 4.0
LOCKSTEP_RUNS = 2
TOP_SITES = 6
BODY_KEEP_BYTES = 4 * 1024 * 1024
BODY_KEYS = frozenset({"body", "lockstepBody"})


@dataclass(frozen=True)
class Call:
    name: str
    method: str
    path: str
    body: Any = None


CALLS = (
    Call("GET /api/data/transcripts/list (root)", "GET", "/api/data/transcripts/list?path="),
    Call("GET /api/data/transcripts/list (workshop)", "GET", "/api/data/transcripts/list?path=by-workshop/pw-1"),
    Call("GET /api/data/transcripts/list (search)", "GET", "/api/data/transcripts/list?path=&q=kiln%20glaze"),
    Call("GET /api/data/overview", "GET", "/api/data/overview?path=by-workshop/pw-1"),
    Call("GET /api/data/stats (root)", "GET", "/api/data/stats?path="),
    Call("GET /api/data/stats (workshop)", "GET", "/api/data/stats?path=by-workshop/pw-1"),
    Call("POST /api/data/stats", "POST", "/api/data/stats", {"paths": ["by-workshop/pw-1", "by-type/audios"]}),
    Call("POST /api/data/manifest", "POST", "/api/data/manifest", {"paths": ["by-workshop"]}),
    Call("GET /api/data/filters", "GET", "/api/data/filters"),
    Call("GET /api/data/tree (by-workshop)", "GET", "/api/data/tree?path=by-workshop"),
    Call("GET /api/data/tree (workshop)", "GET", "/api/data/tree?path=by-workshop/pw-1"),
    Call("GET /api/data/report/sheets", "GET", "/api/data/report/sheets?path=by-workshop/pw-1"),
    Call("GET /api/transcripts/:id (1,900 turns)", "GET", "/api/transcripts/pm-10"),
    Call("GET /api/transcripts/batch (50)", "GET", f"/api/transcripts/batch?ids={BATCH_IDS}"),
    Call("GET /api/crafts", "GET", "/api/crafts?pageSize=100"),
    Call("GET /api/crafts (search)", "GET", "/api/crafts?search=raft%201&pageSize=100"),
    Call("GET /api/crafts/catalogue", "GET", "/api/crafts/catalogue"),
    Call("GET /api/artisans", "GET", "/api/artisans"),
    Call("GET /api/artisans/:id/record", "GET", "/api/artisans/pa-1/record"),
    Call("GET /api/workshops", "GET", "/api/workshops"),
)


def unsigned(url: str) -> str:
    parts = urlsplit(url)
    kept = [(k, v) for k, v in parse_qsl(parts.query, keep_blank_values=True) if k not in SIGNING_PARAMS]
    return urlunsplit(parts._replace(query=urlencode(kept)))


def stable(value: Any) -> Any:
    if isinstance(value, dict):
        return {k: stable(v) for k, v in sorted(value.items()) if k not in VOLATILE}
    if isinstance(value, list):
        return [stable(v) for v in value]
    if isinstance(value, str) and "X-Amz-Signature=" in value:
        return unsigned(value)
    return value


def unordered(value: Any) -> Any:
    if isinstance(value, dict):
        return {k: unordered(v) for k, v in value.items()}
    if isinstance(value, list):
        items = [unordered(v) for v in value]
        return sorted(items, key=lambda v: json.dumps(v, sort_keys=True, ensure_ascii=False, default=str))
    return value


def fingerprint(payload: Any) -> str:
    text = json.dumps(stable(payload), sort_keys=True, ensure_ascii=False, default=str)
    return hashlib.sha256(text.encode("utf-8")).hexdigest()[:16]


def set_fingerprint(payload: Any) -> str:
    text = json.dumps(unordered(stable(payload)), sort_keys=True, ensure_ascii=False, default=str)
    return hashlib.sha256(text.encode("utf-8")).hexdigest()[:16]


class Probe:
    def __init__(self) -> None:
        self.active = False
        self.jitter = 0.0
        self.rng = random.Random(20261212)
        self.calls = 0
        self.ms = 0.0
        self.sites: dict[str, list[float]] = {}

    def start(self, jitter: float = 0.0) -> None:
        self.active, self.jitter, self.calls, self.ms, self.sites = True, jitter, 0, 0.0, {}

    def stop(self) -> None:
        self.active, self.jitter = False, 0.0

    def record(self, site: str, ms: float) -> None:
        self.calls += 1
        self.ms += ms
        entry = self.sites.setdefault(site, [0, 0.0])
        entry[0] += 1
        entry[1] += ms

    def top(self) -> list[dict[str, Any]]:
        ranked = sorted(self.sites.items(), key=lambda kv: -kv[1][1])[:TOP_SITES]
        return [{"site": site, "calls": int(n), "ms": round(ms, 1)} for site, (n, ms) in ranked]


PROBE = Probe()


def _site() -> str:
    frame = sys._getframe(2)
    chain: list[str] = []
    while frame is not None and len(chain) < 3:
        path = frame.f_code.co_filename.replace("\\", "/")
        if "/app/" in path and "site-packages" not in path and not path.endswith("/app/core/db.py"):
            chain.append(f"{path.rsplit('/app/', 1)[1]}:{frame.f_code.co_name}:{frame.f_lineno}")
        frame = frame.f_back
    return " < ".join(chain) or "bench"


def install_probe(client_type: Any) -> bool:
    original = getattr(client_type, "_execute", None)
    if original is None:
        return False

    async def traced(self: Any, *args: Any, **kwargs: Any) -> Any:
        if not PROBE.active:
            return await original(self, *args, **kwargs)
        if PROBE.jitter:
            await asyncio.sleep(PROBE.rng.uniform(0.0, PROBE.jitter) / 1000)
        site = _site()
        started = time.perf_counter()
        try:
            return await original(self, *args, **kwargs)
        finally:
            PROBE.record(site, (time.perf_counter() - started) * 1000)

    client_type._execute = traced
    return True


class Lockstep:
    def __init__(self) -> None:
        self.active = False

    def wrap(self, list_level: Any) -> Any:
        if not self.active:
            return list_level
        turn = {"next": 0, "done": 0}
        ready: asyncio.Condition | None = None

        async def in_start_order(path: str, scope: Any) -> Any:
            nonlocal ready
            if ready is None:
                ready = asyncio.Condition()
            cond = ready
            ticket = turn["next"]
            turn["next"] += 1
            try:
                return await list_level(path, scope)
            finally:
                async with cond:
                    await cond.wait_for(lambda: turn["done"] == ticket)
                    turn["done"] += 1
                    cond.notify_all()

        return in_start_order


LOCKSTEP = Lockstep()


def install_lockstep() -> bool:
    from app.services.data_explorer import walk

    walker = getattr(walk, "Walk", None)
    if walker is None:
        return False
    if getattr(walker.__init__, "lockstep", False):
        return True
    original = walker.__init__

    def init(self: Any, list_level: Any, *args: Any, **kwargs: Any) -> None:
        original(self, LOCKSTEP.wrap(list_level), *args, **kwargs)

    init.lockstep = True  # type: ignore[attr-defined]
    walker.__init__ = init
    return True


def clear_walk_cache() -> None:
    from app.services.data_explorer import walk

    cache = getattr(walk, "WALK_CACHE", None)
    if cache is not None:
        cache.clear()


def summary(samples: list[float]) -> dict[str, float]:
    ordered = sorted(samples)
    p95_index = min(len(ordered) - 1, max(0, round(0.95 * len(ordered)) - 1))
    return {"p50": round(statistics.median(ordered), 1), "p95": round(ordered[p95_index], 1)}


async def timed(
    run: Callable[[], Awaitable[Any]], repeats: int, seen: list[Any] | None = None
) -> tuple[list[float], Any]:
    result = await run()
    if seen is not None:
        seen.append(result)
    samples: list[float] = []
    for _ in range(repeats):
        started = time.perf_counter()
        result = await run()
        samples.append((time.perf_counter() - started) * 1000)
        if seen is not None:
            seen.append(result)
    return samples, result


def _body(response: Any) -> Any:
    try:
        return response.json()
    except ValueError:
        return response.content.decode("utf-8", "replace")


async def profiled(run: Callable[[], Awaitable[Any]]) -> dict[str, Any]:
    cpu = time.process_time()
    started = time.perf_counter()
    PROBE.start()
    try:
        await run()
    finally:
        PROBE.stop()
    return {
        "wallMs": round((time.perf_counter() - started) * 1000, 1),
        "cpuMs": round((time.process_time() - cpu) * 1000, 1),
        "dbCalls": PROBE.calls,
        "dbMs": round(PROBE.ms, 1),
        "sites": PROBE.top(),
    }


def walk_cache_present() -> bool:
    from app.services.data_explorer import walk

    return getattr(walk, "WALK_CACHE", None) is not None


async def replays(run: Callable[[], Awaitable[Any]], main_hash: str) -> dict[str, Any]:
    cold: list[float] = []
    for _ in range(COLD_REPEATS):
        clear_walk_cache()
        started = time.perf_counter()
        await run()
        cold.append((time.perf_counter() - started) * 1000)
    strict: list[str] = []
    loose: list[str] = []
    for _ in range(JITTER_RUNS):
        clear_walk_cache()
        PROBE.start(jitter=JITTER_MS)
        try:
            response = await run()
        finally:
            PROBE.stop()
        body = _body(response)
        strict.append(fingerprint(body))
        loose.append(set_fingerprint(body))
    out: dict[str, Any] = {
        "cold": summary(cold),
        "jitterHashes": sorted(set(strict)),
        "jitterSetHashes": sorted(set(loose)),
    }
    if install_lockstep():
        locked: list[str] = []
        for _ in range(LOCKSTEP_RUNS):
            clear_walk_cache()
            LOCKSTEP.active = True
            try:
                response = await run()
            finally:
                LOCKSTEP.active = False
            body = _body(response)
            locked.append(fingerprint(body))
        out["lockstepHashes"] = sorted(set(locked))
        if locked[-1] != main_hash:
            out["lockstepBody"] = stable(body)
    return out


async def http_calls(client: Any, repeats: int) -> dict[str, Any]:
    out: dict[str, Any] = {}
    for call in CALLS:
        async def run(call: Call = call) -> Any:
            return await client.request(call.method, call.path, json=call.body)

        clear_walk_cache()
        seen: list[Any] = []
        started = time.perf_counter()
        await run()
        first = (time.perf_counter() - started) * 1000
        samples, response = await timed(run, repeats, seen)
        entry: dict[str, Any] = {"status": response.status_code, "kb": round(len(response.content) / 1024, 1)}
        if response.status_code == 200:
            entry.update(summary(samples))
            entry["firstMs"] = round(first, 1)
            body = _body(response)
            entry["hash"] = fingerprint(body)
            entry["setHash"] = set_fingerprint(body)
            entry["callHashes"] = sorted({fingerprint(_body(r)) for r in seen})
            if call.path.startswith("/api/") and len(response.content) <= BODY_KEEP_BYTES:
                entry["body"] = stable(body)
            if call.path.startswith("/api/data/"):
                entry.update(await replays(run, entry["hash"]))
            clear_walk_cache()
            entry["profile"] = await profiled(run)
        out[call.name] = entry
        print(call.name, json.dumps({k: v for k, v in entry.items() if k not in BODY_KEYS}), flush=True)
    return out


async def field_voice_calls(db: Any, repeats: int) -> dict[str, Any]:
    from app.services import field_voices_portal
    from app.services.field_voices import gone, pages

    async def sweep() -> Any:
        return await gone.gone_pass(db, field_voices_portal)

    async def sweep_after_write() -> Any:
        await db.execute_raw('UPDATE "Artisan" SET "id" = "id" WHERE false')
        return await gone.gone_pass(db, field_voices_portal)

    async def state() -> Any:
        await gone.gone_pass(db, field_voices_portal)
        return await pages.state(db, portal="bench", token=FIELD_VOICES_TOKEN, images_enabled=True)

    async def first_page() -> Any:
        return await pages.page(db, portal="bench", token=FIELD_VOICES_TOKEN, stream="transcripts", view=None, cursor=None)

    out: dict[str, Any] = {}
    for name, run in (
        ("field voices: gone pass", sweep),
        ("field voices: gone pass after a write", sweep_after_write),
        ("GET /api/cross-portal/peer/field-voices (state)", state),
        ("GET /api/cross-portal/peer/field-voices/transcripts (page)", first_page),
    ):
        samples, result = await timed(run, repeats)
        out[name] = {
            "status": 200, **summary(samples), "hash": fingerprint(result), "setHash": set_fingerprint(result),
            "profile": await profiled(run),
        }
        print(name, json.dumps(out[name]), flush=True)
    return out


async def raw_round_trip(db: Any) -> dict[str, float]:
    samples, _ = await timed(lambda: db.query_raw("SELECT 1 AS one"), 30)
    return summary(samples)


async def measure(repeats: int) -> dict[str, Any]:
    import httpx
    from fastapi import FastAPI

    from app.api.router import api_router
    from app.core import deps
    from app.core.db import db

    install_probe(type(db))
    await db.connect()
    try:
        admin = await db.user.find_unique(where={"id": "pu-1"})
        if admin is None:
            raise SystemExit("seed the database first: user pu-1 is missing")
        app = FastAPI()
        app.include_router(api_router)
        for dependency in ("get_current_user", "require_dataset_downloader", "require_admin", "require_master_admin"):
            if hasattr(deps, dependency):
                app.dependency_overrides[getattr(deps, dependency)] = lambda: admin
        transport = httpx.ASGITransport(app=app)
        results: dict[str, Any] = {"selectOne": await raw_round_trip(db)}
        async with httpx.AsyncClient(transport=transport, base_url="http://bench", timeout=600) as client:
            results["calls"] = await http_calls(client, repeats)
        results["calls"].update(await field_voice_calls(db, repeats))
        return results
    finally:
        await db.disconnect()


def order_volatile(entry: dict[str, Any]) -> bool:
    strict = {entry.get("hash"), *entry.get("callHashes", []), *entry.get("jitterHashes", [])}
    loose = {entry.get("setHash"), *entry.get("jitterSetHashes", [])}
    return len(strict) > 1 and len(loose) == 1


def timing_dependent(entry: dict[str, Any]) -> bool:
    seen = {entry.get("hash"), *entry.get("callHashes", []), *entry.get("jitterHashes", [])}
    return len(seen | set(entry.get("lockstepHashes", []))) > 1


def verdict(before: dict[str, Any], after: dict[str, Any]) -> str:
    if before.get("hash") == after.get("hash"):
        return "yes"
    if before.get("setHash") == after.get("setHash") and order_volatile(before):
        return "yes, same items; the before side's order changes with database timing alone"
    locked = before.get("lockstepHashes", [])
    if len(locked) == 1 and after.get("hash") == locked[0] and timing_dependent(before):
        return (
            "yes, byte-identical to the before side's own output when each folder listing finishes in the "
            "order it started; its other outputs change with database timing alone"
        )
    return "NO"


def deterministic(entry: dict[str, Any]) -> str:
    if "lockstepHashes" not in entry and "jitterHashes" not in entry:
        return "—"
    return "yes" if not timing_dependent(entry) else "NO"


def first_difference(before: dict[str, Any], after: dict[str, Any]) -> str | None:
    left, right = before.get("body"), after.get("body")
    if not isinstance(left, dict) or not isinstance(right, dict):
        return None
    for key in ("files", "items", "entries", "artisans"):
        a, b = left.get(key), right.get(key)
        if not isinstance(a, list) or not isinstance(b, list):
            continue
        for index, (x, y) in enumerate(zip(a, b, strict=False)):
            if x != y:
                return f"{key}[{index}]: before {json.dumps(x, default=str)[:300]} after {json.dumps(y, default=str)[:300]}"
        if len(a) != len(b):
            return f"{key}: before {len(a)} items, after {len(b)}"
    for key in sorted(set(left) | set(right)):
        if left.get(key) != right.get(key):
            return f"{key}: before {json.dumps(left.get(key), default=str)[:300]} after {json.dumps(right.get(key), default=str)[:300]}"
    return None


def _cold(entry: dict[str, Any]) -> str:
    cold = entry.get("cold")
    return f"{cold['p50']} / {cold['p95']}" if cold else "—"


def _profile_line(side: str, name: str, entry: dict[str, Any]) -> list[str]:
    prof = entry.get("profile")
    if not prof:
        return []
    sites = "; ".join(f"`{s['site']}` ×{s['calls']} {s['ms']} ms" for s in prof["sites"][:3])
    return [
        f"| {name} | {side} | {prof['wallMs']} | {prof['cpuMs']} | {prof['dbCalls']} | {prof['dbMs']} | {sites} |"
    ]


def compare(base: dict[str, Any], head: dict[str, Any]) -> tuple[str, list[str]]:
    lines = [
        f"Raw `SELECT 1` round trip: base p50 {base['selectOne']['p50']} ms, head p50 {head['selectOne']['p50']} ms.",
        "",
        "Warm = 7 timed calls after one untimed call. Cold = 3 calls with the walk cache emptied before each.",
        "",
        "| Endpoint | Before p50 / p95 ms | Before cold p50 / p95 ms | After warm p50 / p95 ms | × warm (p50) "
        "| After cold p50 / p95 ms | × cold (p50) | DB calls before → after | After deterministic | Same output |",
        "|---|---|---|---|---|---|---|---|---|---|",
    ]
    differ: list[str] = []
    notes: list[str] = []
    profile = [
        "",
        "Where the time goes (one extra profiled call per side, walk cache emptied first):",
        "",
        "| Endpoint | Side | Wall ms | Python CPU ms | DB calls | DB ms (summed) | Top call sites |",
        "|---|---|---|---|---|---|---|",
    ]
    for name, after in head["calls"].items():
        before = base["calls"].get(name, {})
        if after.get("status") != 200 or before.get("status") != 200:
            lines.append(
                f"| {name} | status {before.get('status')} | — | status {after.get('status')} | — | — | — | — | — | — |"
            )
            continue
        same = verdict(before, after)
        if same == "NO":
            differ.append(name)
            found = first_difference(before, after)
            if found:
                notes.append(f"- {name}: first difference at {found}")
        ratio = before["p50"] / after["p50"] if after["p50"] else float("inf")
        cold = after.get("cold")
        base_cold = before.get("cold") or before
        cold_ratio = f"{base_cold['p50'] / cold['p50']:.1f}×" if cold and cold["p50"] else "—"
        calls = f"{(before.get('profile') or {}).get('dbCalls', '—')} → {(after.get('profile') or {}).get('dbCalls', '—')}"
        lines.append(
            f"| {name} | {before['p50']} / {before['p95']} | {_cold(before)} | {after['p50']} / {after['p95']} | "
            f"{ratio:.1f}× | {_cold(after)} | {cold_ratio} | {calls} | {deterministic(after)} | {same} |"
        )
        profile += _profile_line("before", name, before) + _profile_line("after", name, after)
    volatile = [n for n, e in base["calls"].items() if e.get("status") == 200 and order_volatile(e)]
    moving = [n for n, e in base["calls"].items() if e.get("status") == 200 and timing_dependent(e)]
    lines += [
        "",
        "Before side order checks: "
        + (", ".join(volatile) if volatile else "none")
        + " returned the same items in a different order when only the database timing changed.",
        "",
        "Before side timing checks: "
        + (", ".join(moving) if moving else "none")
        + " returned a different body when only the database timing changed (repeat calls, random delays "
        "before each query, or every folder listing finishing in the order it started).",
    ]
    if notes:
        lines += ["", "Differences:", "", *notes]
    return "\n".join(lines + profile), differ


def main() -> None:
    parser = argparse.ArgumentParser(description="Time the hot endpoints in-process against a seeded database.")
    sub = parser.add_subparsers(dest="command", required=True)
    run = sub.add_parser("run")
    run.add_argument("--out", type=Path, required=True)
    run.add_argument("--repeats", type=int, default=7)
    diff = sub.add_parser("compare")
    diff.add_argument("base", type=Path)
    diff.add_argument("head", type=Path)
    diff.add_argument("--markdown", type=Path, required=True)
    args = parser.parse_args()
    if args.command == "run":
        results = asyncio.run(measure(args.repeats))
        args.out.write_text(json.dumps(results, indent=2), encoding="utf-8")
        return
    table, differ = compare(
        json.loads(args.base.read_text(encoding="utf-8")), json.loads(args.head.read_text(encoding="utf-8"))
    )
    args.markdown.write_text(table + "\n", encoding="utf-8")
    print(table)
    if differ:
        print("output changed for: " + ", ".join(differ), file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
