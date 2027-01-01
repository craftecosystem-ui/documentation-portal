from __future__ import annotations

import asyncio
from datetime import UTC, datetime
from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from transcript_insights_fakes import FakeDb, Row

from app.ai_features import Capability
from app.ai_features.settings import build_settings
from app.services import transcribe_recordings, transcript_insights as ti
from app.transcription.consent import verdict_for

ENGLISH = "We do dabu printing in our village.\n\nThe mud is soaked overnight. The price is two hundred rupees."


def summary_reply(language: str = "hi", quotes: list[dict[str, Any]] | None = None) -> str:
    import json

    return json.dumps(
        {
            "primaryLanguage": language,
            "summary": ["Dabu printing is done in the village.", "Mud is soaked overnight.",
                        "The price is 200 rupees."],
            "quotes": quotes
            if quotes is not None
            else [{"original": "मिट्टी रात भर भिगोई जाती है।", "english": "The mud is soaked overnight.",
                   "speaker": "Artisan"}],
        },
        ensure_ascii=False,
    )


@pytest.fixture
def fake(monkeypatch):
    db = FakeDb()
    from app.api.routes import transcript_insights as routes
    from app.services import media_queue

    for module in (ti, media_queue, routes):
        monkeypatch.setattr(module, "db", db)
    monkeypatch.setattr(transcribe_recordings, "db", db)
    monkeypatch.setattr(ti, "enabled", lambda: True)
    monkeypatch.setattr(ti, "get_settings", lambda: SimpleNamespace(
        media_queue_job_max_attempts=3, openai_chat_model="gpt-6-luna"))
    db.consent = {}

    async def verdict(media):
        media_id = media if isinstance(media, str) else getattr(media, "id", None)
        return verdict_for(db.consent.get(media_id, "GRANTED"))

    monkeypatch.setattr(ti.recording_consent.gate, "verdict", verdict)
    return db


@pytest.fixture
def provider(monkeypatch):
    state = SimpleNamespace(calls=[], replies=[], fail_on=None, credential=object())

    async def resolve(_user_id, _task):
        return state.credential

    def chat_sync(system, user, _credential, _settings, *, json_mode):
        state.calls.append((system, user, json_mode))
        index = len(state.calls)
        if state.fail_on and index in state.fail_on:
            raise state.fail_on[index]
        text = state.replies.pop(0) if state.replies else "Translated."
        return {"text": text, "provider": "openai", "model": "gpt-6-luna",
                "modelVersion": "gpt-6-luna-2026-10-15"}

    monkeypatch.setattr(ti.user_ai_keys, "resolve", resolve)
    monkeypatch.setattr(ti, "_chat_sync", chat_sync)
    return state


def test_the_capability_is_off_by_default():
    settings = build_settings({})
    assert settings.capability_enabled(Capability.TRANSCRIPT_INSIGHTS) is False
    assert settings.transcript_insights_provider == "auto"
    assert settings.transcript_insights_max_translate_chars == 96_000


def test_a_non_verbatim_quote_is_dropped_and_a_verbatim_one_survives_whitespace_and_case():
    reply = summary_reply("en", quotes=[
        {"original": "the MUD is   soaked overnight.", "english": "x", "speaker": None},
        {"original": "We always use indigo from Jaipur.", "english": "x", "speaker": None},
    ])
    parsed = ti.parse_insight(reply, [ENGLISH])
    assert [q["original"] for q in parsed["quotes"]] == ["the MUD is   soaked overnight."]


def _completed_transcription(fake, media, text=ENGLISH):
    from app.services import media_queue

    job = Row(id="job_t", mediaFileId=media.id, jobType="TRANSCRIPTION")
    fake.mediaprocessingjob.rows.append(Row(id="job_t", mediaFileId=media.id, jobType="TRANSCRIPTION",
                                            status="PROCESSING", attempts=1, maxAttempts=3))
    asyncio.run(media_queue._apply_transcription_result(job, {"status": "COMPLETED", "text": text}))


def test_a_completed_transcription_queues_exactly_one_insights_job(fake):
    media = fake.add_media()
    _completed_transcription(fake, media)
    _completed_transcription(fake, media)
    jobs = [j for j in fake.mediaprocessingjob.rows if j.jobType == "TRANSCRIPT_INSIGHTS"]
    assert len(jobs) == 1
    assert jobs[0].requestedById is None and jobs[0].priority == 80 and jobs[0].status == "QUEUED"


def _insights_job(fake, media, requested_by=None, attempts=1):
    row = Row(id=f"job_{media.id}", mediaFileId=media.id, jobType="TRANSCRIPT_INSIGHTS",
              status="PROCESSING", attempts=attempts, maxAttempts=3, requestedById=requested_by,
              error=None)
    fake.mediaprocessingjob.rows.append(row)
    return Row(**{**row.__dict__, "mediaFile": media})


def test_an_automatic_job_does_not_replace_an_edited_insight(fake, provider):
    from app.services import media_queue

    media = fake.add_media(transcriptText=ENGLISH, transcriptStatus="COMPLETED")
    provider.replies = [summary_reply("en", quotes=[])]
    asyncio.run(ti.generate(media, user_id=None))
    fake.transcriptinsight.rows[0].editedAt = datetime.now(UTC)
    job = _insights_job(fake, media)
    asyncio.run(media_queue._process_job(job, SimpleNamespace()))
    assert len(fake.transcriptinsight.rows) == 1
    assert len(provider.calls) == 1


OWNER = SimpleNamespace(id="usr_owner", role="RESEARCHER")
OTHER = SimpleNamespace(id="usr_other", role="RESEARCHER")


def _client(user) -> TestClient:
    from app.api.routes import media as media_routes, transcript_insights as routes
    from app.core.deps import get_current_user

    app = FastAPI()
    app.include_router(routes.router, prefix="/api")
    app.include_router(media_routes.router, prefix="/api")
    app.dependency_overrides[get_current_user] = lambda: user
    return TestClient(app)


def _ready(fake, provider, text=ENGLISH, language="en"):
    media = fake.add_media(transcriptText=text, transcriptStatus="COMPLETED")
    provider.replies = [summary_reply(language, quotes=[])]
    asyncio.run(ti.generate(media, user_id=None))
    return media


def test_with_the_flag_off_all_four_routes_are_404(fake, monkeypatch):
    monkeypatch.setattr(ti, "enabled", lambda: False)
    media = fake.add_media(transcriptText=ENGLISH)
    client = _client(OWNER)
    responses = [
        client.get(f"/api/media/{media.id}/insights"),
        client.get(f"/api/media/insights?ids={media.id}"),
        client.patch(f"/api/media/{media.id}/insights", json={"version": 1, "summaryLines": ["x"]}),
        client.post(f"/api/media/{media.id}/insights/regenerate", json={}),
    ]
    assert [r.status_code for r in responses] == [404] * 4
    assert all(r.json() == {"detail": "Not found"} for r in responses)


def test_a_non_uploader_non_admin_gets_403_on_patch_and_regenerate(fake, provider):
    media = _ready(fake, provider)
    client = _client(OTHER)
    assert client.patch(f"/api/media/{media.id}/insights",
                        json={"version": 1, "summaryLines": ["x"]}).status_code == 403
    assert client.post(f"/api/media/{media.id}/insights/regenerate", json={}).status_code == 403


def test_patch_stamps_the_server_and_refuses_a_client_stamp(fake, provider):
    media = _ready(fake, provider)
    client = _client(OWNER)
    before = datetime.now(UTC)
    response = client.patch(f"/api/media/{media.id}/insights", json={
        "version": 1, "summaryLines": ["One.", "", "Two."],
        "quotes": [{"original": "The mud is soaked overnight.", "english": "", "speaker": None}],
    })
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["insight"]["summaryLines"] == ["One.", "Two."]
    assert body["insight"]["edited"]["at"]
    row = fake.transcriptinsight.rows[0]
    assert row.editedById == "usr_owner" and row.editedAt >= before
    assert row.generated["summaryLines"][0] == "Dabu printing is done in the village."
    refused = client.patch(f"/api/media/{media.id}/insights",
                           json={"version": 1, "summaryLines": ["x"], "editedAt": "2026-01-01T00:00:00Z"})
    assert refused.status_code == 422


def test_a_stale_version_is_a_409_version_conflict(fake, provider):
    media = _ready(fake, provider)
    response = _client(OWNER).patch(f"/api/media/{media.id}/insights",
                                    json={"version": 7, "summaryLines": ["x"]})
    assert response.status_code == 409
    assert response.json() == {"detail": "This summary changed since you opened it.",
                               "code": "VERSION_CONFLICT"}


def test_regenerating_an_edited_insight_needs_discard_edits(fake, provider):
    media = _ready(fake, provider)
    fake.transcriptinsight.rows[0].editedAt = datetime.now(UTC)
    client = _client(OWNER)
    refused = client.post(f"/api/media/{media.id}/insights/regenerate", json={"discardEdits": False})
    assert refused.status_code == 409
    assert refused.json() == {"detail": "Regenerating replaces your edits.",
                              "code": "EDITS_WOULD_BE_REPLACED"}
    accepted = client.post(f"/api/media/{media.id}/insights/regenerate", json={"discardEdits": True})
    assert accepted.status_code == 202 and accepted.json()["state"] == "QUEUED"
    jobs = [j for j in fake.mediaprocessingjob.rows if j.jobType == "TRANSCRIPT_INSIGHTS"]
    assert len(jobs) == 1 and jobs[0].requestedById == "usr_owner"
    again = client.post(f"/api/media/{media.id}/insights/regenerate", json={"discardEdits": True})
    assert again.status_code == 202
    assert len([j for j in fake.mediaprocessingjob.rows if j.jobType == "TRANSCRIPT_INSIGHTS"]) == 1


def test_editing_the_transcript_requeues_an_unedited_insight_and_only_marks_an_edited_one_stale(
    fake, provider, monkeypatch
):
    from app.api.routes import media as media_routes

    async def _public(row, _viewer=None, **_kwargs):
        return {"id": row.id}

    monkeypatch.setattr(media_routes, "db", fake)
    monkeypatch.setattr(media_routes, "_public", _public)

    async def require_record(_delegate, record_id):
        return fake.mediafile.get(record_id)

    monkeypatch.setattr(media_routes, "require_record", require_record)
    media = _ready(fake, provider)
    asyncio.run(media_routes.set_media_transcript(media.id, SimpleNamespace(text="New words."), OWNER))
    assert len([j for j in fake.mediaprocessingjob.rows if j.jobType == "TRANSCRIPT_INSIGHTS"]) == 1

    other = _ready(fake, provider)
    fake.transcriptinsight.rows[-1].editedAt = datetime.now(UTC)
    asyncio.run(media_routes.set_media_transcript(other.id, SimpleNamespace(text="Changed."), OWNER))
    assert not [j for j in fake.mediaprocessingjob.rows
                if j.jobType == "TRANSCRIPT_INSIGHTS" and j.mediaFileId == other.id]
    assert _client(OWNER).get(f"/api/media/{other.id}/insights").json()["stale"] is True


@pytest.mark.parametrize(
    ("code", "sentence"),
    [(401, ti.KEY_REFUSED), (400, ti.REQUEST_REFUSED)],
)
def test_a_refused_key_or_request_closes_the_job_without_retrying(fake, provider, code, sentence):
    import requests

    from app.services import media_queue

    provider.fail_on = {1: requests.HTTPError(response=SimpleNamespace(status_code=code))}
    media = fake.add_media(transcriptText=ENGLISH, transcriptStatus="COMPLETED")
    job = _insights_job(fake, media, requested_by="usr_owner")
    asyncio.run(media_queue._process_job(job, SimpleNamespace()))
    stored = fake.mediaprocessingjob.get(job.id)
    assert stored.status == "FAILED" and stored.error == sentence
    assert stored.result == {"status": "FAILED"}
    assert len(provider.calls) == 1


def test_signed_out_callers_are_refused_before_the_flag_is_read(fake, monkeypatch):
    from app.api.routes import transcript_insights as routes

    monkeypatch.setattr(ti, "enabled", lambda: False)
    app = FastAPI()
    app.include_router(routes.router, prefix="/api")
    client = TestClient(app)
    responses = [
        client.get("/api/media/m1/insights"),
        client.get("/api/media/insights?ids=m1"),
        client.patch("/api/media/m1/insights", json={"version": 1, "summaryLines": ["x"]}),
        client.post("/api/media/m1/insights/regenerate", json={}),
    ]
    assert [r.status_code for r in responses] == [401] * 4


@pytest.mark.parametrize("withdrawn", ["REFUSED"])
def test_a_withdrawn_consent_queues_no_insights_job_from_any_trigger(fake, provider, monkeypatch, withdrawn):
    from app.api.routes import media as media_routes

    async def _public(row, _viewer=None, **_kwargs):
        return {"id": row.id}

    async def require_record(_delegate, record_id):
        return fake.mediafile.get(record_id)

    monkeypatch.setattr(media_routes, "db", fake)
    monkeypatch.setattr(media_routes, "_public", _public)
    monkeypatch.setattr(media_routes, "require_record", require_record)
    media = fake.add_media(transcriptText=ENGLISH, transcriptStatus="COMPLETED")
    fake.consent[media.id] = withdrawn

    _completed_transcription(fake, media)
    asyncio.run(media_routes.set_media_transcript(media.id, SimpleNamespace(text="New words."), OWNER))
    refused = _client(OWNER).post(f"/api/media/{media.id}/insights/regenerate", json={"discardEdits": True})
    assert refused.status_code == 409
    expected = ti.CONSENT_REFUSED if withdrawn == "REFUSED" else ti.CONSENT_NOT_RECORDED
    assert refused.json() == {"detail": expected}
    assert not [j for j in fake.mediaprocessingjob.rows if j.jobType == "TRANSCRIPT_INSIGHTS"]
    assert provider.calls == []


def test_consent_withdrawn_after_the_job_was_queued_fails_the_job_and_sends_nothing(fake, provider):
    from app.services import media_queue

    media = fake.add_media(transcriptText=ENGLISH, transcriptStatus="COMPLETED")
    assert asyncio.run(ti.enqueue(media.id, requested_by_id="usr_owner")) is not None
    fake.mediaprocessingjob.rows.clear()
    job = _insights_job(fake, media, requested_by="usr_owner")
    fake.consent[media.id] = "REFUSED"
    asyncio.run(media_queue._process_job(job, SimpleNamespace()))
    stored = fake.mediaprocessingjob.get(job.id)
    assert stored.status == "FAILED" and stored.error == ti.CONSENT_REFUSED
    assert provider.calls == []
    assert not fake.transcriptinsight.rows
