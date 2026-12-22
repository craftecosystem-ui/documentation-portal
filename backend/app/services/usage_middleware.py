from __future__ import annotations

import logging
import time
from typing import Any

from fastapi import FastAPI
from fastapi.routing import APIRoute
from starlette.types import ASGIApp, Message, Receive, Scope, Send

from app.services import usage

logger = logging.getLogger(__name__)

STATUS_WHEN_THE_HANDLER_RAISED = 500

STATUS_WHEN_NOBODY_ANSWERED = 499

_CLIENT_APP_HEADER = usage.CLIENT_APP_HEADER.encode("latin-1")


def _client_app(scope: Scope) -> str:
    for key, value in scope.get("headers", ()):
        if key == _CLIENT_APP_HEADER:
            return value.decode("latin-1")
    return ""


class UsageEventMiddleware:
    def __init__(self, app: ASGIApp) -> None:
        self.app = app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return

        scope.setdefault("state", {})
        started = time.perf_counter()
        status_code: int | None = None

        async def watch_status(message: Message) -> None:
            nonlocal status_code
            if message["type"] == "http.response.start":
                status_code = message["status"]
            await send(message)

        failure: BaseException | None = None
        try:
            await self.app(scope, receive, watch_status)
        except BaseException as exc:
            failure = exc
            raise
        finally:
            self._record(
                scope,
                status_code=status_code,
                duration_ms=(time.perf_counter() - started) * 1000.0,
                failure=failure,
            )

    def _record(
        self,
        scope: Scope,
        *,
        status_code: int | None,
        duration_ms: float,
        failure: BaseException | None,
    ) -> None:
        try:
            template = getattr(scope.get("route"), "path_format", None) or usage.UNMATCHED_ROUTE
            if template in usage.UNRECORDED_TEMPLATES:
                return

            if status_code is None:
                status_code = (
                    STATUS_WHEN_THE_HANDLER_RAISED
                    if isinstance(failure, Exception)
                    else STATUS_WHEN_NOBODY_ANSWERED
                )

            state = scope.get("state") or {}
            consent = state.get(usage.USAGE_CONSENT_KEY)
            basis = state.get(usage.USAGE_CONSENT_BASIS_KEY)
            usage.record_event(
                route_template=template,
                method=scope.get("method") or "?",
                status_code=status_code,
                duration_ms=duration_ms,
                client_app=_client_app(scope),
                user_id=state.get(usage.USAGE_USER_ID_KEY),
                consent=consent if isinstance(consent, usage.UsageConsent) else None,
                consent_basis=basis if isinstance(basis, usage.UsageConsentBasis) else None,
            )
        except Exception as exc:  # noqa: BLE001 - the response is already on the wire
            logger.warning("Usage instrumentation could not record a request: %s", exc)


def mounted_route_templates(app: FastAPI) -> list[str]:
    found: list[str] = []
    seen: set[int] = set()

    def walk(routes: Any) -> None:
        for route in routes or ():
            if id(route) in seen:
                continue
            seen.add(id(route))
            included = getattr(route, "original_router", None)
            if included is not None:
                walk(getattr(included, "routes", ()))
                continue
            if not isinstance(route, APIRoute):
                continue
            template = getattr(route, "path_format", None)
            if template:
                found.append(template)

    walk(app.routes)
    own = {
        getattr(route, "path_format", None) for route in app.routes if isinstance(route, APIRoute)
    }
    if not set(found) - own:
        logger.error(
            "Usage instrumentation could not enumerate the mounted routes (%s found, none of them "
            "from an included router). The route allow-list is NOT installed; templates will be "
            "checked by shape only. This means the router layout changed shape — see "
            "usage_middleware.mounted_route_templates",
            len(found),
        )
        return []
    return found


def install_route_allow_list(app: FastAPI) -> int:
    return usage.register_known_templates(mounted_route_templates(app))
