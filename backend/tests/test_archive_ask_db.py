from __future__ import annotations

import asyncio
import json
import os
import socket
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

KEPT = "We dye the cotton with indigo from the village pond."
REFUSED = "Our indigo vat recipe is a family secret."
UNREADABLE = "Indigo prices doubled in the winter market."


class _Response:
    def __init__(self, payload: Any) -> None:
        self.status_code = 200
        self._payload = payload
        self.headers: dict[str, str] = {}

    def json(self) -> Any:
        return self._payload


class _Gemini:
    def __init__(self) -> None:
        self.bodies: list[str] = []

    def __call__(self, url: str, **kwargs: Any) -> _Response:
        assert urlsplit(url).hostname == "generativelanguage.googleapis.com", "only Gemini may be called here"
        self.bodies.append(json.dumps(kwargs.get("json"), ensure_ascii=False))
        reply = {
            "covered": True,
            "answer": "They dye cotton with pond indigo.",
            "citations": [{"id": "t1", "quote": "indigo from the village pond"}],
        }
        return _Response(
            {
                "candidates": [
                    {"content": {"parts": [{"text": json.dumps(reply)}]}, "finishReason": "STOP"}
                ],
                "usageMetadata": {"promptTokenCount": 100, "candidatesTokenCount": 20},
            }
        )


async def _recording(db: Any, owner: Any, text: str) -> Any:
    from app.services import transcript_pipeline

    tag = uuid4().hex[:10]
    media = await db.mediafile.create(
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
    version = await transcript_pipeline.store_transcription(
        media,
        {
            "status": "COMPLETED",
            "text": text,
            "provider": "elevenlabs",
            "model": "scribe_v2",
            "languageCode": "en",
            "audioMs": 9_000,
        },
    )
    assert version is not None
    return media


def test_an_archive_question_never_sends_a_refused_or_unreadable_recording(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    from app.core.db import db
    from app.services import archive_portal
    from app.services.archive import engine
    from app.services.archive.scope import RECORDINGS, Scope
    from app.transcription.contract import ApiKey

    gemini = _Gemini()

    async def scenario() -> None:
        tag = uuid4().hex[:10]
        researcher = await db.user.create(
            data={"email": f"ask-{tag}@example.org", "name": "Nandini", "role": "RESEARCHER"}
        )
        stranger = await db.user.create(
            data={"email": f"ask-x-{tag}@example.org", "name": "Other", "role": "RESEARCHER"}
        )
        made: list[Any] = []
        try:
            kept = await _recording(db, researcher, KEPT)
            refused = await _recording(db, researcher, REFUSED)
            unreadable = await _recording(db, stranger, UNREADABLE)
            made = [kept, refused, unreadable]

            async def may_send(media: Any) -> tuple[bool, str | None]:
                if str(media.id) == refused.id:
                    return False, "Consent was refused, so this recording stays on this server."
                return True, None

            monkeypatch.setattr(archive_portal, "may_send", may_send)
            scope = Scope(RECORDINGS, None, (kept.id, refused.id, unreadable.id))
            composed = await engine.compose(
                researcher,
                scope,
                "How is indigo used?",
                keys=[ApiKey("GEMINI_API_KEY#1", "test-key")],
                post=gemini,
            )
            sent = "".join(gemini.bodies)
            assert KEPT in sent
            assert REFUSED not in sent, "a recording whose consent was refused reached the model"
            assert UNREADABLE not in sent, "a recording the asker may not read reached the model"
            assert composed.gathered.readable == 2 and composed.gathered.withheld == 1
            assert composed.result.covered and [c.media_id for c in composed.result.citations] == [
                kept.id
            ]
        finally:
            for media in made:
                await db.mediafile.delete(where={"id": media.id})
            await db.user.delete_many(where={"id": {"in": [researcher.id, stranger.id]}})

    async def wrapper() -> None:
        await db.connect()
        try:
            await scenario()
        finally:
            await db.disconnect()

    asyncio.run(wrapper())
