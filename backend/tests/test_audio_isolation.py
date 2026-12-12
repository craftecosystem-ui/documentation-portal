from __future__ import annotations

import asyncio
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest

from app.services import audio_isolation
from app.transcription import isolation

REPO = Path(__file__).resolve().parents[2]


@pytest.fixture
def world(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> SimpleNamespace:
    media = SimpleNamespace(
        id="m1", mediaType="AUDIO", objectKey="media/u1/abc/Recording.m4a", originalFilename="Recording.m4a",
        mimeType="audio/mp4", uploadedById="u1", cleanedObjectKey=None, removedAt=None,
    )
    state = SimpleNamespace(on=False, media=media, updates=[], created=[], puts=[], consent=(True, None), key="k")

    async def find_unique(*, where: dict[str, Any], **_kw: Any) -> Any:
        return state.media

    async def find_first(**_kw: Any) -> Any:
        return None

    async def create(*, data: dict[str, Any]) -> Any:
        state.created.append(data)
        return SimpleNamespace(id="job1", **data)

    async def update(*, where: dict[str, Any], data: dict[str, Any]) -> Any:
        state.updates.append(data)
        return SimpleNamespace(**data)

    async def delete_many(*, where: dict[str, Any]) -> int:
        return 0

    db = SimpleNamespace(
        mediafile=SimpleNamespace(find_unique=find_unique, update=update),
        mediaprocessingjob=SimpleNamespace(
            find_first=find_first, create=create, delete_many=delete_many
        ),
    )

    async def enabled() -> bool:
        return state.on

    async def may_send_audio(_media: Any) -> tuple[bool, str | None]:
        return state.consent

    async def get_secret(_name: str) -> str | None:
        return state.key

    clip = tmp_path / "dl.m4a"

    def download(key: str, *, suffix: str = "", max_bytes: Any = None) -> str:
        clip.write_bytes(b"\x01" * 16)
        return str(clip)

    def put(key: str, data: bytes, *, mime_type: str) -> None:
        state.puts.append((key, data, mime_type))

    from app.services import s3

    monkeypatch.setattr(audio_isolation, "db", db)
    monkeypatch.setattr(audio_isolation, "enabled", enabled)
    monkeypatch.setattr(audio_isolation.transcript_portal, "may_send_audio", may_send_audio)
    monkeypatch.setattr(audio_isolation.managed_secrets, "get_secret", get_secret)
    monkeypatch.setattr(s3, "download_to_temp", download)
    monkeypatch.setattr(s3, "put_object_bytes", put, raising=False)
    monkeypatch.setattr(
        isolation, "isolate", lambda path, name, mime, *, key: isolation.Isolated(b"clean-audio", "audio/mpeg")
    )
    return state


def test_nothing_is_queued_or_sent_while_it_is_switched_off(world: SimpleNamespace) -> None:
    assert asyncio.run(audio_isolation.enqueue_if_enabled("m1")) is None
    assert asyncio.run(audio_isolation.process(world.media)) == {"status": "SKIPPED", "reason": "off"}
    assert world.created == [] and world.puts == []


def test_when_on_one_job_is_queued_and_the_copy_is_stored_beside_the_original(world: SimpleNamespace) -> None:
    world.on = True
    job = asyncio.run(audio_isolation.enqueue_if_enabled("m1"))
    assert job is not None and world.created[0]["jobType"] == "AUDIO_ISOLATION"
    out = asyncio.run(audio_isolation.process(world.media))
    assert out["status"] == "COMPLETED"
    ((key, data, mime),) = world.puts
    assert key.startswith("media/u1/") and key.endswith("/Recording.mp3") and key != world.media.objectKey
    assert data == b"clean-audio" and mime == "audio/mpeg"
    (update,) = world.updates
    assert update["cleanedObjectKey"] == key and "objectKey" not in update, "the original is never replaced"


def test_a_refused_consent_sends_nothing(world: SimpleNamespace) -> None:
    world.on = True
    world.consent = (False, "refused")
    assert asyncio.run(audio_isolation.process(world.media))["status"] == "REFUSED"
    assert world.puts == []


def test_the_switch_ships_off() -> None:
    sql = (REPO / "backend/prisma/migrations/20261115090000_audio_isolation/migration.sql").read_text(encoding="utf-8")
    assert '"audioIsolationEnabled" BOOLEAN NOT NULL DEFAULT false' in sql
    schema = (REPO / "backend/prisma/schema.prisma").read_text(encoding="utf-8")
    assert "audioIsolationEnabled        Boolean @default(false)" in schema
