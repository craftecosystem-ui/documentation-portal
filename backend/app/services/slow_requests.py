from __future__ import annotations

import asyncio
import logging
import time
from collections import Counter, deque
from typing import Any

from starlette.types import ASGIApp, Message, Receive, Scope, Send

from app.services.usage import UNMATCHED_ROUTE

logger = logging.getLogger(__name__)

SLOW_REQUEST_SECONDS = 1.0
HELD_LOOP_SECONDS = 1.0
LAG_CHECK_SECONDS = 0.25
LAG_KEPT_SECONDS = 0.05
LAG_SAMPLES_KEPT = 512
IN_FLIGHT_NAMED = 10
STATUS_WHEN_NOBODY_ANSWERED = 499


class LoopLag:
    def __init__(self) -> None:
        self._samples: deque[tuple[float, float]] = deque(maxlen=LAG_SAMPLES_KEPT)
        self._due: float | None = None

    def worst_since(self, started: float) -> float:
        overdue = time.perf_counter() - self._due if self._due is not None else 0.0
        return max(0.0, overdue, *(lag for woke, lag in self._samples if woke >= started))

    async def watch(self) -> None:
        try:
            while True:
                self._due = time.perf_counter() + LAG_CHECK_SECONDS
                await asyncio.sleep(LAG_CHECK_SECONDS)
                woke = time.perf_counter()
                lag = woke - self._due
                if lag >= LAG_KEPT_SECONDS:
                    self._samples.append((woke, lag))
                if lag >= HELD_LOOP_SECONDS:
                    logger.warning("event loop held for %d ms; in flight: %s", lag * 1000, in_flight_summary())
        finally:
            self._due = None


LOOP_LAG = LoopLag()
_in_flight: dict[int, Scope] = {}


def route_label(scope: Scope) -> str:
    template: Any = getattr(scope.get("route"), "path_format", None) or UNMATCHED_ROUTE
    return f"{scope.get('method') or '?'} {template}"


def in_flight_summary() -> str:
    counts = Counter(route_label(scope) for scope in list(_in_flight.values()))
    if not counts:
        return "nothing"
    named = ", ".join(f"{label} x{count}" for label, count in counts.most_common(IN_FLIGHT_NAMED))
    more = len(counts) - IN_FLIGHT_NAMED
    return f"{named} and {more} more routes" if more > 0 else named


class SlowRequestMiddleware:
    def __init__(self, app: ASGIApp) -> None:
        self.app = app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return

        started = time.perf_counter()
        answered: float | None = None
        status_code = STATUS_WHEN_NOBODY_ANSWERED

        async def watch_start(message: Message) -> None:
            nonlocal answered, status_code
            if message["type"] == "http.response.start":
                answered = time.perf_counter()
                status_code = message["status"]
            await send(message)

        _in_flight[id(scope)] = scope
        try:
            await self.app(scope, receive, watch_start)
        finally:
            _in_flight.pop(id(scope), None)
            took = (answered if answered is not None else time.perf_counter()) - started
            if took >= SLOW_REQUEST_SECONDS:
                logger.warning(
                    "slow request: %s %s answered in %d ms; event loop held up to %d ms",
                    route_label(scope), status_code, took * 1000, LOOP_LAG.worst_since(started) * 1000,
                )
