from __future__ import annotations

from typing import Any

from app.core.db import db
from app.core.deps import is_content_admin
from app.services import transcript_pipeline as pipeline
from app.services.themes import access
from app.services.themes.errors import not_found
from app.services.themes.wire import iso

RECENT_RUNS = 5


def enabled() -> bool:
    return pipeline.enabled()


def run_view(run: Any) -> dict[str, Any]:
    return {
        "id": run.id,
        "codebookId": run.codebookId,
        "status": str(getattr(run.status, "value", run.status)),
        "suggested": run.suggested,
        "withheld": run.withheld,
        "skipped": len(run.skippedMediaIds or []),
        "error": run.error,
        "mediaIds": list(run.mediaFileIds or []),
        "createdAt": iso(run.createdAt),
        "finishedAt": iso(run.finishedAt),
    }


async def recent_runs(codebook_id: str, viewer: Any) -> list[dict[str, Any]]:
    rows = await db.themesuggestionrun.find_many(
        where={"codebookId": codebook_id, "requestedById": access.user_id(viewer)},
        order=[{"createdAt": "desc"}, {"id": "desc"}],
        take=RECENT_RUNS,
    )
    return [run_view(r) for r in rows]


async def get_run(run_id: str, viewer: Any) -> dict[str, Any]:
    access.require_coder(viewer)
    run = await db.themesuggestionrun.find_unique(where={"id": run_id})
    if run is None or not (run.requestedById == access.user_id(viewer) or is_content_admin(viewer)):
        raise not_found()
    return run_view(run)
