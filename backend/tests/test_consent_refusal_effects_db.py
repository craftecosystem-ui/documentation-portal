from __future__ import annotations

import asyncio
import os
import socket
from datetime import UTC, datetime
from typing import Any
from urllib.parse import urlsplit
from uuid import uuid4

import pytest

_DSN = os.environ.get("DATABASE_URL", "")
_PARTS = urlsplit(_DSN) if _DSN else None
_LOCAL = bool(_PARTS and _PARTS.hostname in {"localhost", "127.0.0.1", "::1"})


def _listening() -> bool:
    if not _LOCAL or _PARTS is None:
        return False
    try:
        with socket.create_connection((_PARTS.hostname, _PARTS.port or 5432), timeout=1.0):
            return True
    except OSError:
        return False


pytestmark = pytest.mark.skipif(
    not _listening(),
    reason="needs an exported DATABASE_URL naming a running Postgres on this machine (never backend/.env)",
)


async def _media(db: Any, owner: Any) -> Any:
    tag = uuid4().hex[:10]
    return await db.mediafile.create(
        data={
            "originalFilename": f"{tag}.m4a",
            "mediaType": "AUDIO",
            "mimeType": "audio/mp4",
            "sizeBytes": 1024,
            "bucket": "ci",
            "objectKey": f"media/{owner.id}/{tag}/interview.m4a",
            "uploadedBy": {"connect": {"id": owner.id}},
        }
    )


def test_a_refusal_withdraws_only_machine_content_drawn_from_the_refused_recording() -> None:
    from app.core.db import db
    from app.services import consent_refusal_effects
    from prisma import Json

    async def scenario() -> None:
        tag = uuid4().hex[:10]
        user = await db.user.create(
            data={"email": f"refusal-{tag}@example.org", "name": "Meera", "role": "RESEARCHER"}
        )
        made: list[Any] = []
        workshop = codebook = None
        try:
            refused = await _media(db, user)
            other = await _media(db, user)
            made = [refused, other]

            async def answer(media_id: str) -> Any:
                return await db.archiveanswer.create(
                    data={
                        "askedById": user.id,
                        "scopeKind": "RECORDINGS",
                        "question": "How is the dye fixed?",
                        "status": "DONE",
                        "answer": "With alum.",
                        "citations": Json([{"mediaId": media_id, "startMs": 0}]),
                        "sourceMediaIds": [media_id],
                    }
                )

            from_refused = await answer(refused.id)
            from_other = await answer(other.id)

            codebook = await db.themecodebook.create(data={"title": f"Dyes {tag}", "scope": "REPOSITORY"})
            theme = await db.theme.create(data={"codebookId": codebook.id, "name": "Mordants"})

            async def tag_on(media_id: str, origin: str, status: str) -> Any:
                return await db.themetag.create(
                    data={"themeId": theme.id, "mediaFileId": media_id, "origin": origin, "status": status}
                )

            pending = await tag_on(refused.id, "SUGGESTION", "SUGGESTED")
            accepted = await tag_on(refused.id, "SUGGESTION", "ACCEPTED")
            written = await tag_on(refused.id, "RESEARCHER", "ACCEPTED")
            elsewhere = await tag_on(other.id, "SUGGESTION", "SUGGESTED")

            workshop = await db.workshop.create(
                data={"title": f"Visit {tag}", "date": datetime.now(UTC), "place": "Bagru", "createdById": user.id}
            )

            async def report(answer_id: str) -> Any:
                return await db.fieldvisitreport.create(
                    data={
                        "workshopId": workshop.id,
                        "status": "DONE",
                        "fileName": "Report.pdf",
                        "storageKey": f"reports/{tag}.pdf",
                        "sections": Json([{"archiveAnswerId": answer_id, "answer": "With alum.", "citations": []}]),
                        "requestedById": user.id,
                    }
                )

            stale = await report(from_refused.id)
            fresh = await report(from_other.id)

            await consent_refusal_effects.withdraw([refused.id])

            answers = {a.id: a for a in await db.archiveanswer.find_many(where={"askedById": user.id})}
            assert answers[from_refused.id].status == "DELETED" and answers[from_refused.id].answer == ""
            assert answers[from_other.id].status == "DONE"

            left = {t.id for t in await db.themetag.find_many(where={"themeId": theme.id})}
            assert pending.id not in left, "a pending machine suggestion on a refused recording survived"
            assert {accepted.id, written.id, elsewhere.id} <= left, "a tag a person kept was deleted"

            regenerating = await db.fieldvisitreport.find_unique(where={"id": stale.id})
            assert regenerating is not None
            assert str(regenerating.status).endswith("QUEUED") and regenerating.fileName is None
            assert regenerating.sections == []
            untouched = await db.fieldvisitreport.find_unique(where={"id": fresh.id})
            assert untouched is not None and str(untouched.status).endswith("DONE") and untouched.fileName
        finally:
            if workshop is not None:
                await db.workshop.delete(where={"id": workshop.id})
            if codebook is not None:
                await db.themecodebook.delete(where={"id": codebook.id})
            for media in made:
                await db.mediafile.delete(where={"id": media.id})
            await db.user.delete(where={"id": user.id})

    async def wrapper() -> None:
        await db.connect()
        try:
            await scenario()
        finally:
            await db.disconnect()

    asyncio.run(wrapper())
