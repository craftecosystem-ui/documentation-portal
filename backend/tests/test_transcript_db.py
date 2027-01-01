from __future__ import annotations

import asyncio
import json
import os
import socket
from pathlib import Path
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

FIXTURES = Path(__file__).resolve().parent / "fixtures" / "transcript"
CONTRACT = json.loads(
    (Path(__file__).resolve().parents[2] / "shared" / "transcript-contract.json").read_text(encoding="utf-8")
)


def fixture(name: str) -> dict[str, Any]:
    return json.loads((FIXTURES / f"{name}.json").read_text(encoding="utf-8"))


class _Response:
    def __init__(self, payload: Any) -> None:
        self.status_code = 200
        self._payload = payload
        self.headers: dict[str, str] = {}

    def json(self) -> Any:
        return self._payload


class _Gemini:
    def __init__(self, *payloads: Any) -> None:
        self.payloads = list(payloads)
        self.calls = 0

    def __call__(self, url: str, **_kwargs: Any) -> _Response:
        assert "generativelanguage.googleapis.com" in url, "only Gemini may be called here"
        self.calls += 1
        return _Response(self.payloads.pop(0))


def _reply(obj: dict[str, Any]) -> dict[str, Any]:
    return {
        "candidates": [{"content": {"parts": [{"text": json.dumps(obj, ensure_ascii=False)}]}, "finishReason": "STOP"}],
        "usageMetadata": {"promptTokenCount": 100, "candidatesTokenCount": 20},
    }


@pytest.fixture
def wired(monkeypatch: pytest.MonkeyPatch) -> Any:
    import requests

    from app.services import transcript_insights, transcript_pipeline, transcript_portal
    from app.transcription.contract import ApiKey

    async def keys() -> list[Any]:
        return [ApiKey("GEMINI_API_KEY#1", "test-key")]

    async def allowed(_media: Any) -> tuple[bool, str | None]:
        return True, None

    async def readable(rows: list[Any], _viewer: Any) -> set[str]:
        return {str(r.id) for r in rows}

    monkeypatch.setattr(transcript_pipeline, "enabled", lambda: True)
    monkeypatch.setattr(transcript_insights, "enabled", lambda: True)
    monkeypatch.setattr(transcript_pipeline, "gemini_keys", keys)
    monkeypatch.setattr(transcript_portal, "may_send", allowed)
    monkeypatch.setattr(transcript_portal, "readable_ids", readable)
    monkeypatch.setattr(transcript_portal, "audio_url", lambda _media: None)

    class Wiring:
        def gemini(self, *payloads: Any) -> _Gemini:
            fake = _Gemini(*payloads)
            monkeypatch.setattr(requests, "post", fake)
            return fake

        def refuse(self) -> None:
            async def refused(_media: Any) -> tuple[bool, str | None]:
                return False, "Consent was refused, so this recording stays on this server."

            monkeypatch.setattr(transcript_portal, "may_send", refused)

    return Wiring()


def _run(body: Any) -> Any:
    from app.core.db import db

    async def wrapper() -> Any:
        await db.connect()
        try:
            return await body()
        finally:
            await db.disconnect()

    return asyncio.run(wrapper())


async def _seed() -> dict[str, Any]:
    from app.core.db import db

    tag = uuid4().hex[:10]
    researcher = await db.user.create(data={"email": f"tr-{tag}@example.org", "name": "Nandini", "role": "RESEARCHER"})
    admin = await db.user.create(data={"email": f"tr-admin-{tag}@example.org", "name": "Admin", "role": "ADMIN"})
    media = await db.mediafile.create(
        data={
            "originalFilename": "interview.m4a",
            "mediaType": "AUDIO",
            "mimeType": "audio/mp4",
            "sizeBytes": 1024,
            "bucket": "ci",
            "objectKey": f"media/{researcher.id}/{tag}/interview.m4a",
            "uploadedBy": {"connect": {"id": researcher.id}},
        }
    )
    return {"researcher": researcher, "admin": admin, "media": media}


async def _cleanup(seed: dict[str, Any]) -> None:
    from app.core.db import db

    await db.transcriptspend.delete_many(where={"mediaFileId": seed["media"].id})
    await db.mediafile.delete(where={"id": seed["media"].id})
    await db.notification.delete_many(where={"userId": {"in": [seed["admin"].id, seed["researcher"].id]}})
    await db.user.delete_many(where={"id": {"in": [seed["admin"].id, seed["researcher"].id]}})


def _scribe_result() -> dict[str, Any]:
    from app.transcription.providers import elevenlabs

    payload = fixture("scribe_v2")
    return {
        "status": "COMPLETED",
        "text": payload["text"],
        "provider": "elevenlabs",
        "model": "scribe_v2",
        "languageCode": payload["language_code"],
        "audioMs": 25_000,
        "words": elevenlabs.parse_words(payload),
    }


def test_the_pipeline_end_to_end_on_a_real_database(wired: Any) -> None:
    from app.core.db import db
    from app.services import transcript_pipeline as pipeline, transcript_store
    from app.transcription.transcript import render

    async def scenario() -> None:
        seed = await _seed()
        media = seed["media"]
        try:
            version = await pipeline.store_transcription(media, _scribe_result(), keyterm_count=12)
            assert version is not None and version.version == 1 and version.turnCount == 4
            assert version.languages == ["hi", "en"] and version.speakerCount == 2 and version.keytermCount == 12

            view = await pipeline.build_view(media, seed["researcher"])
            assert set(view) == set(CONTRACT["types"]["TranscriptView"])
            assert all(set(t) == set(CONTRACT["types"]["Turn"]) for t in view["turns"])
            assert view["status"] == "READY" and view["cost"] is None, "cost is for admins"
            assert [t["translation"]["status"] for t in view["turns"]] == [
                "NOT_REQUESTED", "NOT_REQUESTED", "ALREADY_ENGLISH", "NOT_REQUESTED"
            ], "no translation job, so never 'Translating'"
            assert view["badges"] == [], "the model names are for administrators only"
            assert all(s["sample"] and s["sample"]["endMs"] - s["sample"]["startMs"] <= 8000 for s in view["speakers"])
            assert view["turns"][1]["lowConfidence"] == [[3, 7], [25, 29]]
            assert view["readOnly"] is None and view["permissions"]["edit"] and view["permissions"]["mapSpeakers"]
            from types import SimpleNamespace

            stranger = SimpleNamespace(id="not-the-uploader", role="RESEARCHER", email="x@example.org")
            other = await pipeline.build_view(media, stranger)
            assert other["readOnly"]["code"] == "NOT_EDITOR" and other["readOnly"]["message"]
            assert not any(other["permissions"][k] for k in ("edit", "retry", "autodraft", "mapSpeakers"))

            fake = wired.gemini(fixture("gemini_translate"))
            outcome = await pipeline.generate(media, user_id=None)
            assert outcome["status"] == "COMPLETED" and outcome["failed"] == 0 and fake.calls == 1
            rows = await transcript_store.turns_of(version.id)
            assert [r.translationStatus for r in rows] == ["TRANSLATED", "TRANSLATED", "ALREADY_ENGLISH", "TRANSLATED"]
            assert rows[1].machineEnglish == "We mix clay and gum for dabu (mud-resist printing)."
            insight = await db.transcriptinsight.find_first(where={"mediaFileId": media.id, "supersededAt": None})
            assert insight is not None and insight.provider == "gemini" and insight.summaryLines
            assert [q["turnId"] for q in insight.quotes] == [rows[1].id]
            spend = await db.transcriptspend.find_many(where={"mediaFileId": media.id})
            assert len(spend) == 1 and spend[0].costUsd > 0 and spend[0].kind == "TRANSLATE"
            terms = await db.transcriptglossarysighting.find_many(where={"mediaFileId": media.id}, include={"term": True})
            assert [s.term.term for s in terms] == ["dabu"], "a term nobody said is not in the glossary"

            admin_view = await pipeline.build_view(media, seed["admin"])
            assert admin_view["cost"]["translationUsd"] > 0
            assert [b["label"] for b in admin_view["badges"]] == ["Scribe v2", "Gemini 3.8 Flash"]

            current = await transcript_store.current_version(media.id)
            from app.transcription.transcript.schema import SpeakerMapping

            await pipeline.map_speakers(media, seed["researcher"], current.revision, [
                SpeakerMapping(speakerKey="speaker_0", name="Nandini", role="RESEARCHER", personId=seed["researcher"].id),
                SpeakerMapping(speakerKey="speaker_1", name="Giriraj", role="ARTISAN"),
            ])
            with pytest.raises(pipeline.PipelineRefused) as stale:
                await pipeline.map_speakers(media, seed["researcher"], current.revision, [])
            assert stale.value.code == "STALE_REVISION"
            edited = await pipeline.edit_turn(media, seed["researcher"], rows[0].id, base_revision=rows[0].revision,
                                              text="आप ये रंग कैसे बनाते हो?", english=None)
            assert edited["textSource"] == "EDITED" and edited["translation"]["status"] == "STALE"
            assert edited["words"] == [] and edited["speakerName"] == "Nandini (researcher)"
            history = await pipeline.turn_history(media, rows[0].id)
            assert [(h["field"], h["source"]) for h in history] == [("ORIGINAL", "MACHINE"), ("ORIGINAL", "EDITED")]
            with pytest.raises(pipeline.PipelineRefused):
                await pipeline.edit_turn(media, seed["researcher"], rows[0].id, base_revision=rows[0].revision, text="x", english=None)

            wired.gemini(_reply({"translations": [{"id": "t1", "english": "How do you make these colours?", "alreadyEnglish": False}]}))
            again = await pipeline.retranslate_turn(media, seed["researcher"], rows[0].id)
            assert again["translation"]["status"] == "TRANSLATED"

            doc, _context = await pipeline.render_doc(media)
            copy = render.copy_all(doc, render.BOTH)
            assert "**Nandini (researcher)** · `00:00:04`\nआप ये रंग कैसे बनाते हो?\n> How do you make these colours?" in copy
            assert "**Giriraj** · `00:00:16`" not in copy and "**Nandini (researcher)** · `00:00:16`\nAnd how long does it dry?\n\n" in copy

            wired.gemini(fixture("gemini_ask"))
            answer = await pipeline.ask(media, "How does he make the paste?")
            assert answer["covered"] is True and answer["citations"]
            by_id = {r.id: r for r in await transcript_store.turns_of(version.id)}
            for citation in answer["citations"]:
                turn = by_id[citation["turnId"]]
                said = " ".join(filter(None, [turn.editedText or turn.machineText, turn.editedEnglish or turn.machineEnglish]))
                assert citation["quote"] is None or citation["quote"] in said
                assert citation["startMs"] == turn.startMs

            wired.refuse()
            with pytest.raises(pipeline.PipelineRefused) as refused:
                await pipeline.ask(media, "Anything else?")
            assert refused.value.code == "CONSENT_REFUSED"
            with pytest.raises(pipeline.PipelineRefused) as quoted:
                await pipeline.quote_card(media, [rows[1].id])
            assert quoted.value.code == "CONSENT_REFUSED"
        finally:
            await _cleanup(seed)

    _run(scenario)


def test_the_budget_alerts_then_pauses_transcription_once(wired: Any) -> None:
    from app.core.db import db
    from app.services import app_settings, transcript_pipeline as pipeline, transcript_store
    from app.transcription.transcript import insight

    async def scenario() -> None:
        seed = await _seed()
        before = await db.appsetting.find_unique(where={"id": "singleton"})
        try:
            await db.appsetting.upsert(
                where={"id": "singleton"},
                data={"create": {"id": "singleton", "transcriptionPaused": False},
                      "update": {"transcriptionPaused": False, "transcriptBudgetAlertedMonth": None,
                                 "transcriptBudgetPausedMonth": None}},
            )
            stt, gem = await transcript_store.month_spend()
            spent = stt + gem
            await pipeline.set_budget(spent + 10.0, seed["admin"].id)
            await db.sttusage.create(data={"provider": "elevenlabs", "model": "scribe_v2", "mediaFileId": seed["media"].id,
                                           "audioMs": 60_000, "latencyMs": 1, "outcome": "COMPLETED", "costUsd": 8.5})
            meter = await pipeline.check_budget()
            assert meter is not None and meter.state == insight.ALERT
            row = await db.appsetting.find_unique(where={"id": "singleton"})
            assert row.transcriptBudgetAlertedMonth == insight.month_key() and row.transcriptionPaused is False
            alerts = await db.notification.count(where={"userId": seed["admin"].id, "kind": pipeline.BUDGET_NOTICE_KIND})
            assert alerts == 1
            await pipeline.check_budget()
            assert await db.notification.count(where={"userId": seed["admin"].id, "kind": pipeline.BUDGET_NOTICE_KIND}) == 1, "once a month"

            await db.sttusage.create(data={"provider": "elevenlabs", "model": "scribe_v2", "mediaFileId": seed["media"].id,
                                           "audioMs": 60_000, "latencyMs": 1, "outcome": "COMPLETED", "costUsd": 5.0})
            meter = await pipeline.check_budget()
            assert meter.state == insight.PAUSED
            row = await db.appsetting.find_unique(where={"id": "singleton"})
            assert row.transcriptionPaused is True and pipeline.holds_translation(row)
            view = await pipeline.budget_view()
            assert view["state"] == "PAUSED" and view["pausedByBudget"] is True
            assert set(view) == set(CONTRACT["types"]["BudgetMeter"])

            async def paused_after_the_month() -> bool:
                await pipeline.lift_last_months_pause()
                return (await db.appsetting.find_unique(where={"id": "singleton"})).transcriptionPaused

            assert await paused_after_the_month() is True, "the same month"
            await db.appsetting.update(where={"id": "singleton"}, data={"transcriptBudgetPausedMonth": "2020-01"})
            assert await paused_after_the_month() is False, "a new month"
            await app_settings.save_transcription_switches(paused=True)
            await pipeline.check_budget()
            row = await db.appsetting.find_unique(where={"id": "singleton"})
            assert row.transcriptBudgetPausedMonth is None and not pipeline.holds_translation(row)
            assert await paused_after_the_month() is True, "a person's pause stays"
        finally:
            await db.sttusage.delete_many(where={"mediaFileId": seed["media"].id})
            restore = {
                "transcriptionPaused": True if before is None else before.transcriptionPaused,
                "transcriptMonthlyBudgetUsd": 100.0 if before is None else before.transcriptMonthlyBudgetUsd,
                "transcriptBudgetAlertedMonth": None if before is None else before.transcriptBudgetAlertedMonth,
                "transcriptBudgetPausedMonth": None if before is None else before.transcriptBudgetPausedMonth,
            }
            await db.appsetting.update(where={"id": "singleton"}, data=restore)
            await _cleanup(seed)

    _run(scenario)


def test_a_removed_recording_ships_its_transcript_in_no_format(wired: Any) -> None:
    import io
    import zipfile
    from datetime import UTC, datetime

    import httpx
    from fastapi import FastAPI

    from app.api.router import api_router
    from app.core import deps
    from app.core.db import db
    from app.services import transcript_pipeline as pipeline

    async def scenario() -> None:
        seed = await _seed()
        media = seed["media"]
        app = FastAPI()
        app.include_router(api_router)
        app.dependency_overrides[deps.get_current_user] = lambda: seed["admin"]
        try:
            await pipeline.store_transcription(media, _scribe_result())
            transport = httpx.ASGITransport(app=app)
            async with httpx.AsyncClient(transport=transport, base_url="http://t") as client:
                bundle = await client.get(f"/api/transcripts/{media.id}/download", params={"format": "zip"})
                assert bundle.status_code == 200 and bundle.headers["content-type"] == "application/zip"
                assert "_Transcript-All-Formats" in bundle.headers["content-disposition"]
                with zipfile.ZipFile(io.BytesIO(bundle.content)) as archive:
                    names = archive.namelist()
                    assert archive.testzip() is None
                assert any(n.endswith(".md") for n in names) and any(n.endswith(".docx") for n in names)
                await db.mediafile.update(where={"id": media.id}, data={"removedAt": datetime.now(UTC)})
                for fmt in ("zip", "md", "docx", "srt", "vtt"):
                    gone = await client.get(f"/api/transcripts/{media.id}/download", params={"format": fmt, "track": "original"})
                    assert gone.status_code == 404, fmt
        finally:
            await _cleanup(seed)

    _run(scenario)


async def _legacy(seed: dict[str, Any]) -> Any:
    from app.core.db import db

    return await db.mediafile.update(
        where={"id": seed["media"].id},
        data={"transcriptText": "**Speaker 1:** आप कैसे हैं?\n\n**Speaker 2:** Fine, thank you.",
              "transcriptStatus": "COMPLETED", "transcriptProvider": "deepgram"},
    )


async def _insight_jobs(media_id: str) -> list[Any]:
    from app.core.db import db

    return await db.mediaprocessingjob.find_many(where={"mediaFileId": media_id, "jobType": "TRANSCRIPT_INSIGHTS"})


def _stranger() -> Any:
    from types import SimpleNamespace

    return SimpleNamespace(id="not-the-uploader", role="RESEARCHER", email="x@example.org")


def test_an_old_transcript_queues_nothing_without_consent_the_switch_or_over_an_edited_summary(
    wired: Any, monkeypatch: pytest.MonkeyPatch
) -> None:
    from datetime import UTC, datetime

    from app.core.db import db
    from app.services import (
        transcript_insights,
        transcript_pipeline as pipeline,
        transcript_portal,
        transcript_store,
    )
    from prisma import Json

    async def allowed(_media: Any) -> tuple[bool, str | None]:
        return True, None

    async def scenario() -> None:
        seed = await _seed()
        try:
            media = await _legacy(seed)
            wired.refuse()
            view = await pipeline.build_view(media, seed["researcher"])
            assert view["version"] == 1 and await _insight_jobs(media.id) == [], "consent refused: nothing queued"

            monkeypatch.setattr(transcript_portal, "may_send", allowed)
            current = await transcript_store.current_version(media.id)
            await db.transcriptversion.update(where={"id": current.id}, data={"supersededAt": datetime.now(UTC)})
            monkeypatch.setattr(transcript_insights, "enabled", lambda: False)
            await pipeline.build_view(media, seed["researcher"])
            assert await _insight_jobs(media.id) == [], "the switch is off: nothing queued"

            monkeypatch.setattr(transcript_insights, "enabled", lambda: True)
            current = await transcript_store.current_version(media.id)
            await db.transcriptversion.update(where={"id": current.id}, data={"supersededAt": datetime.now(UTC)})
            await db.transcriptinsight.create(data={
                "mediaFileId": media.id, "version": 1, "sourceHash": "x", "summaryLines": ["Edited."],
                "quotes": Json([]), "translationStatus": "NOT_NEEDED", "provider": "gemini", "modelId": "m",
                "promptVersion": "p", "generated": Json({}), "generatedAt": datetime.now(UTC),
                "editedAt": datetime.now(UTC),
            })
            await pipeline.build_view(media, seed["researcher"])
            assert await _insight_jobs(media.id) == [], "a researcher's summary is never replaced automatically"
        finally:
            await _cleanup(seed)

    _run(scenario)


def test_the_english_route_takes_whoever_may_edit_and_refuses_a_stale_revision(wired: Any) -> None:
    import httpx
    from fastapi import FastAPI

    from app.api.router import api_router
    from app.core import deps
    from app.services import transcript_pipeline as pipeline

    async def scenario() -> None:
        seed = await _seed()
        media = seed["media"]
        app = FastAPI()
        app.include_router(api_router)
        stranger = _stranger()
        app.dependency_overrides[deps.get_current_user] = lambda: stranger
        try:
            await pipeline.store_transcription(media, _scribe_result())
            transport = httpx.ASGITransport(app=app)
            async with httpx.AsyncClient(transport=transport, base_url="http://t") as client:
                view = (await client.get(f"/api/transcripts/{media.id}")).json()
                body = {"baseRevision": view["revision"], "text": "One.\n\nTwo.\n\nThree."}
                refused = await client.post(f"/api/transcripts/{media.id}/english", json=body)
                assert refused.status_code == 403
                app.dependency_overrides[deps.get_current_user] = lambda: seed["researcher"]
                stale = await client.post(f"/api/transcripts/{media.id}/english", json={**body, "baseRevision": view["revision"] + 5})
                assert stale.status_code == 409 and stale.json()["detail"]["code"] == "STALE_REVISION"
                bad = await client.post(f"/api/transcripts/{media.id}/english", json={"baseRevision": 0, "text": ""})
                assert bad.status_code == 422
                done = await client.post(f"/api/transcripts/{media.id}/english", json=body)
                assert done.status_code == 200
                got = done.json()
                assert set(got) == set(CONTRACT["types"]["TranscriptView"]) and got["revision"] > view["revision"]
                assert [t["translation"]["text"] for t in got["turns"] if t["translation"]["status"] != "ALREADY_ENGLISH"] == [
                    "One.", "Two.", "Three."
                ]
        finally:
            await _cleanup(seed)

    _run(scenario)


def test_the_sweep_leaves_refused_consent_and_a_declined_recording_alone(wired: Any) -> None:
    from app.core.db import db
    from app.scripts import queue_pending_translations as sweep
    from app.services import transcript_pipeline as pipeline

    async def scenario() -> None:
        seed = await _seed()
        try:
            media = await _legacy(seed)
            wired.refuse()
            refused = await sweep.sweep(apply=True, ids=[media.id])
            assert refused[sweep.CONSENT_REFUSED] == 1 and await _insight_jobs(media.id) == []
            await db.mediaprocessingjob.create(data={
                "jobType": "TRANSCRIPT_INSIGHTS", "status": "FAILED", "mediaFileId": media.id,
                "error": pipeline.gemini.MESSAGES[pipeline.gemini.DECLINED],
            })
            declined = await sweep.sweep(apply=True, ids=[media.id])
            assert declined[sweep.DECLINED] == 1 and declined[sweep.QUEUED] == 0
        finally:
            await _cleanup(seed)

    _run(scenario)
