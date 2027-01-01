from __future__ import annotations

import asyncio
import io
import json
import uuid
import zipfile
from datetime import UTC, datetime, timedelta
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from prisma.enums import UserRole
from qv2_fixtures import needs_db

from app.api.routes import media as media_routes
from app.core.config import get_settings
from app.core.db import db
from app.core.security import create_access_token
from app.main import app
from app.services import (
    access_roster,
    media_queue,
    transcribe_recordings as recordings,
    transcript_insights,
    transcript_pipeline,
    transcript_store,
)
from app.services.archive import retrieval
from app.transcription.transcript import insight, translate
from app.transcription.transcript.turns import Turn
from prisma import Json
from tests.report_worker import running_worker

pytestmark = needs_db

ROLES = {
    "master": "MASTER_ADMIN",
    "admin": "ADMIN",
    "ministry": "MINISTRY_ADMIN" if "MINISTRY_ADMIN" in UserRole.__members__ else "RESEARCHER",
    "professor": "PROFESSOR",
    "holder": "RESEARCHER",
    "chosen": "RESEARCHER",
    "downloader": "RESEARCHER",
    "grantee": "RESEARCHER",
    "stranger": "RESEARCHER",
}
WITH_RIGHT = {"master", "admin", "professor", "holder", "owner"}
NAMES = json.loads((Path(__file__).parent / "fixtures/transcript/naming.json").read_text("utf-8"))
OWN_ROUTES = ("/transcribe-recordings",)


def _run(work: Any) -> None:
    async def connected() -> None:
        await db.connect()
        try:
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
                await work(Stage(client))
        finally:
            await db.disconnect()

    asyncio.run(connected())


class Stage:
    def __init__(self, client: Any) -> None:
        self.client = client
        self.stamp = uuid.uuid4().hex[:10]
        self.users: dict[str, Any] = {}

    async def people(self) -> Stage:
        if await db.questionnaire.find_first(where={"isActive": True}) is None:
            await db.questionnaire.create(data={"title": f"Questions {self.stamp}", "sortOrder": 1})
        for who, role in {**ROLES, "owner": "RESEARCHER"}.items():
            email = f"{who}-{self.stamp}@example.org"
            self.users[who] = await db.user.create(
                data={"email": email, "name": f"Test {who}", "role": role, "canDownloadDataset": who == "downloader"}
            )
            row = {"email": email, "status": "ACTIVE", "fullName": f"Test {who}"}
            if who in {"holder", "owner"}:
                row["transcribeRecordings"] = True
            await db.accessroster.create(data=row)
        await db.dataaccessgrant.create(
            data={
                "ownerId": self.users["owner"].id, "granteeId": self.users["grantee"].id,
                "status": "GRANTED", "allData": True,
            }
        )
        return self

    async def call(self, who: str, method: str, path: str, **kw: Any) -> Any:
        token = create_access_token(subject=self.users[who].id)
        return await self.client.request(
            method, f"/api{path}", headers={"Authorization": f"Bearer {token}"}, **kw
        )

    async def upload(self, who: str = "owner", **extra: Any) -> Any:
        name = extra.pop("name", f"rec {self.stamp}.m4a")
        return await self.call(who, "POST", "/media/complete", json={
            "originalFilename": name, "mediaType": "AUDIO", "mimeType": "audio/mp4", "sizeBytes": 1000,
            "objectKey": f"media/{self.users[who].id}/{uuid.uuid4().hex}/a.m4a",
            "checksum": extra.pop("checksum", uuid.uuid4().hex * 2),
            "processingRequests": ["TRANSCRIPTION"], "transcribeRecording": True, **extra,
        })

    async def transcript(self, media_id: str, words: str) -> Any:
        await db.mediafile.update(
            where={"id": media_id},
            data={"transcriptText": words, "transcriptStatus": "COMPLETED", "transcriptLanguage": "hi"},
        )
        turns = [Turn(index=0, speaker_key="speaker_0", start_ms=0, end_ms=2000, text=words, language="hi")]
        return await transcript_store.create_version(
            media_id, turns, stt_provider="elevenlabs", stt_model="scribe_v3", detected="hi", duration_ms=2000,
        )


@pytest.fixture(autouse=True)
def _no_store(monkeypatch: pytest.MonkeyPatch) -> None:
    async def landed(*_args: Any, **_kw: Any) -> None:
        return None

    for name in ("_assert_upload_landed", "_assert_stored_object_within_ceiling"):
        if hasattr(media_routes, name):
            monkeypatch.setattr(media_routes, name, landed)
    monkeypatch.setattr(transcript_pipeline, "enabled", lambda: True)
    monkeypatch.setattr(transcript_insights, "enabled", lambda: True)


def _texts(content: bytes) -> str:
    if content[:2] != b"PK":
        return content.decode("utf-8", "ignore")
    with zipfile.ZipFile(io.BytesIO(content)) as archive:
        return "".join(name + _texts(archive.read(name)) for name in archive.namelist())


def _listings() -> list[str]:
    paths = [
        path.removeprefix("/api") for path, methods in app.openapi()["paths"].items()
        if "get" in methods and path.startswith("/api/") and "{" not in path
    ]
    return sorted(path for path in paths if not path.startswith(OWN_ROUTES))


async def _found_in(stage: Stage, who: str, needles: tuple[str, ...]) -> list[str]:
    found = []
    async with running_worker():
        for path in _listings():
            for query in ("", f"?q={stage.stamp}&search={stage.stamp}&pageSize=100"):
                try:
                    answer = await stage.call(who, "GET", path + query)
                except Exception as exc:
                    raise AssertionError(f"{path} as {who}: {type(exc).__name__}: {exc}") from exc
                assert answer.status_code < 500, f"{path} as {who}: {answer.status_code}"
                if answer.status_code == 200 and any(n in _texts(answer.content) for n in needles):
                    found.append(path)
    return sorted(set(found))


async def _inner_listings(needle: str) -> dict[str, bool]:
    from app.services import workshop_inference
    from app.services.field_voices import images, transcripts

    ladder = await workshop_inference.run_ladder()
    rows = {
        "field voices": await db.query_raw(transcripts.CANDIDATES_SQL),
        "pictures": await db.query_raw(images.CANDIDATES_SQL),
        "search": await db.query_raw('SELECT "entityId" AS "id" FROM "SearchDocument"'),
    }
    found = {name: any(str(r["id"]) == needle for r in listed) for name, listed in rows.items()}
    plan = ladder.plans["media"]
    found["workshop"] = needle in {row.id for row in (*plan.resolved, *plan.unresolved)}
    return found


@pytest.mark.parametrize("who", sorted({*ROLES, "owner"}))
def test_a_recording_of_no_record_is_in_no_other_list(who: str) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        await stage.transcript(made["id"], f"neela {stage.stamp}")
        needles = (made["id"], f"rec {stage.stamp}", f"neela {stage.stamp}")
        assert await _found_in(stage, who, needles) == []
        assert not any((await _inner_listings(made["id"])).values())

    _run(work)


def test_linked_it_is_listed_and_unlinked_it_is_hidden_again() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        artisan = await db.artisan.create(
            data={"name": f"Kamla {stage.stamp}", "place": "Bagru", "createdById": stage.users["owner"].id}
        )
        body = {"ids": [made["id"]], "linkedRecordType": "artisan", "linkedRecordId": artisan.id}
        linked = await stage.call("owner", "POST", "/transcribe-recordings/link", json=body)
        assert linked.status_code == 200, linked.text
        assert linked.json()["items"][0]["link"] == {
            "type": "artisan", "id": artisan.id, "name": f"Kamla {stage.stamp}"
        }
        assert "/media" in await _found_in(stage, "professor", (made["id"],))
        listed = await stage.call("owner", "GET", "/transcribe-recordings")
        assert [r["id"] for r in listed.json()["items"]] == [made["id"]]
        gone = await stage.call("owner", "POST", f"/transcribe-recordings/{made['id']}/unlink")
        assert gone.status_code == 200 and gone.json()["link"] is None
        row = await db.mediafile.find_unique(where={"id": made["id"]})
        assert row.apart and row.artisanId is None and row.linkedRecordId is None and row.workshopId is None
        assert await _found_in(stage, "professor", (made["id"],)) == []

    _run(work)


def test_a_removed_file_is_in_no_list_and_in_no_count() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        artisan = await db.artisan.create(
            data={"name": f"Meena {stage.stamp}", "place": "Bagru", "createdById": stage.users["owner"].id}
        )

        async def counts() -> list[Any]:
            stats = (await stage.call("professor", "GET", "/dashboard/stats")).json()
            return [stats, (await stage.call("owner", "GET", "/dashboard/stats")).json()]

        before = await counts()
        made = await db.mediafile.create(data={
            "originalFilename": f"rec {stage.stamp}.m4a", "mediaType": "AUDIO", "mimeType": "audio/mp4",
            "sizeBytes": 1000, "objectKey": f"media/{stage.users['owner'].id}/{uuid.uuid4().hex}/a.m4a",
            "bucket": "test", "url": "", "uploadedById": stage.users["owner"].id, "artisanId": artisan.id,
            "linkedRecordType": "artisan", "linkedRecordId": artisan.id,
        })
        await stage.transcript(made.id, f"neela {stage.stamp}")
        present = await counts()
        assert present != before
        assert "/media" in await _found_in(stage, "professor", (made.id,))
        await db.mediafile.update(where={"id": made.id}, data={"removedAt": datetime.now(UTC)})
        assert await counts() == before
        assert await _found_in(stage, "professor", (made.id, f"rec {stage.stamp}", f"neela {stage.stamp}")) == []
        assert not any((await _inner_listings(made.id)).values())

    _run(work)


def test_it_reaches_a_record_only_through_its_own_link() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        doors = [
            ("POST", f"/media/{made['id']}/relink", {"linkedRecordType": "artisan", "linkedRecordId": "none"}),
            ("POST", f"/questionnaire/media/{made['id']}/file", {}),
            ("POST", f"/questionnaire/media/{made['id']}/not-needed", {}),
            ("GET", f"/media/{made['id']}/recording-consent", None),
        ]
        for who in ("owner", "admin", "stranger"):
            for method, path, body in doors:
                answer = await stage.call(who, method, path, json=body)
                assert answer.status_code in {403, 404}, (who, path, answer.status_code)
        for who in ("admin", "professor", "downloader", "grantee", "stranger"):
            for end in ("download", "preview", "thumbnail", "transcript", "peaks"):
                answer = await stage.call(who, "GET", f"/data/media/{made['id']}/{end}")
                assert answer.status_code in {403, 404}, (who, end, answer.status_code)
        row = await db.mediafile.find_unique(where={"id": made["id"]})
        assert row.apart and row.linkedRecordId is None

    _run(work)


@pytest.mark.parametrize("who", ["holder", "stranger", "professor"])
def test_only_who_may_edit_the_record_links_to_it_and_only_their_own(who: str) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        artisan = await db.artisan.create(
            data={"name": f"Asha {stage.stamp}", "place": "Bagru", "createdById": stage.users["master"].id}
        )
        body = {"ids": [made["id"]], "linkedRecordType": "artisan", "linkedRecordId": artisan.id}
        refused = await stage.call(who, "POST", "/transcribe-recordings/link", json=body)
        assert refused.status_code in {403, 404}
        owner = await stage.call("owner", "POST", "/transcribe-recordings/link", json=body)
        assert owner.status_code == 403

    _run(work)


def test_who_opens_what() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        await stage.transcript(made["id"], "neela kapda")
        one = f"/transcribe-recordings/{made['id']}"
        reads = (one, f"/transcripts/{made['id']}", f"/media/{made['id']}", f"/media/{made['id']}/insights",
                 f"/transcripts/{made['id']}/download?format=txt")

        async def opens(who: str) -> bool:
            codes = {path: (await stage.call(who, "GET", path)).status_code for path in reads}
            assert set(codes.values()) in ({200}, {404}), (who, codes)
            return set(codes.values()) == {200}

        everybody = [*ROLES, "owner"]
        assert {w for w in everybody if await opens(w)} == WITH_RIGHT
        for who in everybody:
            listed = await stage.call(who, "GET", "/transcribe-recordings?show=all")
            assert listed.status_code == (200 if who in WITH_RIGHT else 403)
            assert (await stage.upload(who)).status_code == (201 if who in WITH_RIGHT else 403)
            batch = await stage.call(who, "GET", f"/transcripts/batch?ids={made['id']}")
            assert bool(batch.json()["items"]) == (who in WITH_RIGHT)
            insights = await stage.call(who, "GET", f"/media/insights?ids={made['id']}")
            assert bool(insights.json()["items"]) == (who in WITH_RIGHT)

        chosen = {"userIds": [stage.users["chosen"].id]}
        assert (await stage.call("stranger", "POST", f"{one}/shares", json=chosen)).status_code == 403
        assert (await stage.call("holder", "POST", f"{one}/shares", json=chosen)).status_code == 200
        assert {w for w in everybody if await opens(w)} == WITH_RIGHT | {"chosen"}
        shared = await stage.call("chosen", "GET", "/transcribe-recordings?show=shared")
        assert [r["id"] for r in shared.json()["items"]] == [made["id"]]
        told = await stage.call("chosen", "GET", "/notifications")
        assert one in told.text

        private = await stage.call("owner", "PATCH", one, json={"private": True})
        assert private.status_code == 200 and private.json()["shares"] == []
        assert {w for w in everybody if await opens(w)} == {"owner", "admin", "master"}
        assert (await stage.call("owner", "POST", f"{one}/shares", json=chosen)).status_code == 200
        assert {w for w in everybody if await opens(w)} == {"owner", "admin", "master", "chosen"}
        allowed = await stage.call("holder", "GET", "/transcribe-recordings?show=all")
        assert made["id"] not in allowed.text

    _run(work)


def test_who_changes_what() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        for who in [*ROLES, "owner"]:
            made = (await stage.upload()).json()
            await stage.transcript(made["id"], "neela kapda")
            await db.transcriberecordingshare.create(
                data={"mediaFileId": made["id"], "userId": stage.users["chosen"].id}
            )
            one = f"/transcribe-recordings/{made['id']}"
            answers = [
                await stage.call(who, "PATCH", one, json={"title": "Mine"}),
                await stage.call(who, "POST", f"/transcripts/{made['id']}/retry"),
                await stage.call(who, "PUT", f"/transcripts/{made['id']}/speakers",
                                 json={"baseRevision": 1, "mappings": [{"speakerKey": "speaker_0", "name": "Kamla"}]}),
                await stage.call(who, "POST", f"/transcripts/{made['id']}/retranscribe",
                                 json={"spokenLanguage": "hi"}),
                await stage.call(who, "DELETE", one),
            ]
            refused = [a.status_code in {403, 404} for a in answers]
            assert refused == [who not in {"owner", "admin", "master"}] * len(answers), (who, [a.text for a in answers])

    _run(work)


def test_the_right_follows_the_role_until_it_is_given_or_taken() -> None:
    may = access_roster.may_transcribe_recordings
    assert [may(r, None) for r in ("MASTER_ADMIN", "ADMIN", "PROFESSOR")] == [True] * 3
    assert not any(may(r, None) for r in ("MINISTRY_ADMIN", "RESEARCHER", "CONTRIBUTOR", None))
    off, on = SimpleNamespace(transcribeRecordings=False), SimpleNamespace(transcribeRecordings=True)
    assert may("ADMIN", off) and not may("PROFESSOR", off) and may("MINISTRY_ADMIN", on)


def test_the_same_file_is_named_only_to_who_may_open_it() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        sha = uuid.uuid4().hex * 2
        made = (await stage.upload(checksum=sha)).json()
        one = f"/transcribe-recordings/{made['id']}"

        async def known(who: str) -> bool:
            answer = await stage.call(who, "POST", "/transcribe-recordings/check", json={"sha256": [sha]})
            return sha in answer.json()["items"]

        assert await known("holder") and await known("owner")
        await stage.call("owner", "PATCH", one, json={"private": True})
        assert not await known("holder") and await known("owner")
        await stage.call("owner", "PATCH", one, json={"private": False})
        await stage.call("owner", "DELETE", one)
        assert not await known("holder") and not await known("owner")

    _run(work)


def test_the_bin_keeps_it_thirty_days(monkeypatch: pytest.MonkeyPatch) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        one = f"/transcribe-recordings/{made['id']}"
        assert (await stage.call("owner", "DELETE", one)).status_code == 204
        assert (await stage.call("owner", "GET", one)).status_code == 404
        in_bin = await stage.call("owner", "GET", "/transcribe-recordings?show=bin")
        assert [r["id"] for r in in_bin.json()["items"]] == [made["id"]]
        other = await stage.call("holder", "GET", "/transcribe-recordings?show=bin")
        assert other.json()["items"] == []
        assert (await stage.call("owner", "POST", f"{one}/restore")).status_code == 200
        await stage.call("owner", "DELETE", one)
        deleted: list[str] = []
        monkeypatch.setattr("app.services.s3.delete_object", deleted.append)
        monkeypatch.setattr(recordings, "_last_purge", 0.0)
        await recordings.purge_bin()
        assert await db.mediafile.find_unique(where={"id": made["id"]}) is not None
        await db.execute_raw(
            'UPDATE "MediaFile" SET "removedAt" = now() - interval \'31 days\' WHERE "id" = $1', made["id"]
        )
        monkeypatch.setattr(recordings, "_last_purge", 0.0)
        await recordings.purge_bin()
        assert await db.mediafile.find_unique(where={"id": made["id"]}) is None and len(deleted) == 1

    _run(work)


def test_consent_language_and_place_in_the_queue() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload(extraMetadata={"spokenLanguage": "gu"})).json()
        consent = await db.query_raw(
            'SELECT "state"::text, "actorId" FROM "Consent" WHERE "subjectId" = $1', made["id"]
        )
        assert consent == [{"state": "GRANTED", "actorId": stage.users["owner"].id}]
        job = await db.mediaprocessingjob.find_first(where={"mediaFileId": made["id"]})
        assert job.jobType == "TRANSCRIPTION" and job.priority > 50
        one = (await stage.call("owner", "GET", f"/transcribe-recordings/{made['id']}")).json()
        assert one["language"] == {"code": "gu", "label": "Gujarati", "detected": False}

    _run(work)


def test_names_and_downloads() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        place = f"Bagru {stage.stamp}"
        one = (await stage.upload(name="AUD-20261228-WA1.m4a")).json()["id"]
        two = (await stage.upload(name="AUD-20261228-WA2.m4a")).json()["id"]
        for media_id in (one, two):
            await stage.transcript(media_id, "neela kapda")
            await recordings.name_from_transcript(
                media_id, {"place": place, "craft": "Hand Block Printing", "technique": "Indigo Vat", "kind": "interview"},
                speakers=2,
            )
        view = (await stage.call("owner", "GET", f"/transcribe-recordings/{one}")).json()
        title = f"Interview_2026-12-28_Bagru-{stage.stamp.capitalize()}_Hand-Block-Printing_Indigo-Vat"
        assert view["title"].casefold() == title.casefold() and view["originalFilename"] == "AUD-20261228-WA1.m4a"
        second = (await stage.call("owner", "GET", f"/transcribe-recordings/{two}")).json()
        assert second["title"] == f"{view['title']}_2"
        path = f"/transcribe-recordings/{one}"
        for fmt in ("txt", "md", "docx", "pdf", "xlsx", "srt", "vtt"):
            file = await stage.call("owner", "GET", f"/transcripts/{one}/download?format={fmt}&track=original")
            assert file.status_code == 200 and view["title"] in file.headers["content-disposition"], file.text
        plain = (await stage.call("owner", "PATCH", path, json={"title": None})).json()
        assert plain["title"] == "AUD-20261228-WA1" and plain["named"] is False
        await recordings.name_from_transcript(one, {"place": "Jaipur"}, speakers=1)
        assert (await stage.call("owner", "GET", path)).json()["title"] == "AUD-20261228-WA1"
        typed = (await stage.call("owner", "PATCH", path, json={"title": f"Dadi / {stage.stamp}"})).json()
        await recordings.name_from_transcript(one, {"place": "Jaipur"}, speakers=1)
        assert typed["title"] == (await stage.call("owner", "GET", path)).json()["title"] == f"Dadi / {stage.stamp}"
        several = await stage.call("owner", "GET", f"/transcribe-recordings/zip?ids={one},{two}&files=txt,pdf")
        with zipfile.ZipFile(io.BytesIO(several.content)) as archive:
            assert len(archive.namelist()) == 4 and not any("/" in name for name in archive.namelist())
        who = [who for who in ("holder", "owner", "professor", "admin")
               if (await stage.call(who, "GET", f"{path}/downloads")).status_code == 200]
        assert who == ["admin"]
        history = (await stage.call("admin", "GET", f"{path}/downloads")).json()["items"]
        assert len(history) == 8 and history[0]["who"]["name"] == "Test owner"

    _run(work)


@pytest.mark.parametrize(
    "case", NAMES, ids=lambda case: case["id"],
)
def test_a_name_holds_only_what_was_said(case: dict[str, Any]) -> None:
    assert translate.parse_naming(case["reply"], case["turns"], case.get("english", [])) == case["kept"]


@pytest.mark.parametrize("language", ["en", "hi"])
def test_the_name_comes_in_the_one_call_of_the_summary(language: str) -> None:
    calls: list[dict[str, Any]] = []

    def post(*args: Any, **kw: Any) -> Any:
        calls.append({"args": args, **kw})
        raise AssertionError("no second call")

    reply = SimpleNamespace(
        data={"translations": [{"id": "t1", "english": "We live in Bagru.", "alreadyEnglish": False}], "summary": ["Blue cloth."], "primaryLanguage": "hi",
              "naming": {"place": {"name": "Bagru", "heard": "बगरू में"}}},
        model="test", cost_usd=0.0, input_tokens=1, output_tokens=1,
    )
    with pytest.MonkeyPatch.context() as patch:
        asked: list[dict[str, Any]] = []
        patch.setattr(translate.gemini, "generate_json", lambda **kw: asked.append(kw) or reply)
        result = translate.run_pass(
            [translate.TurnIn("a", "Speaker 1", language, "हम बगरू में रहते हैं")],
            keys=[], naming=True, post=post,
        )
    assert len(asked) == 1 and result.naming == {"place": "Bagru"} and result.summary == ["Blue cloth."]
    assert "naming" in asked[0]["schema"]["properties"] and not calls


@pytest.mark.parametrize(
    ("kind", "speakers", "entity"),
    [("interview", 2, "Interview"), ("interview", 1, "Recording"), ("group", 4, "Group-Interview"),
     ("group", 2, "Interview"), ("recording", 3, "Recording"), (None, 2, "Recording")],
)
def test_what_a_recording_is_called(kind: str | None, speakers: int, entity: str) -> None:
    assert recordings.entity_of(kind, speakers) == entity


@pytest.mark.parametrize(
    ("name", "day"),
    [("AUD-20261228-WA0003.m4a", "2026-12-28"), ("Recording 2026.12.28.mp3", "2026-12-28"), ("recording-38.m4a", None),
     ("20991231.m4a", None), ("20261341.m4a", None), ("call_120261228.m4a", None)],
)
def test_the_day_comes_from_the_name_or_not_at_all(name: str, day: str | None) -> None:
    assert recordings.day_in_name(name) == day


@pytest.mark.parametrize(
    ("inside", "day"),
    [("2026-12-27T20:00:00.000000Z\n", "2026-12-28"), ("1904-01-01T00:00:00.000000Z", None), ("", None), ("noon", None)],
)
def test_the_day_inside_the_file(inside: str, day: str | None) -> None:
    from app.transcription import audio

    done = SimpleNamespace(returncode=0, stdout=inside)
    assert audio.probe_made_on("recording.m4a", lambda _args: done) == day


def test_private_from_the_first_moment() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        sha = uuid.uuid4().hex * 2
        made = (await stage.upload(private=True, checksum=sha)).json()
        one = f"/transcribe-recordings/{made['id']}"
        assert (await stage.call("owner", "GET", one)).json()["private"] is True
        for who in ("holder", "professor", "stranger", "grantee", "downloader"):
            assert (await stage.call(who, "GET", one)).status_code == 404
        assert await recordings.is_private(made["id"])
        told = await stage.call("holder", "POST", "/transcribe-recordings/check", json={"sha256": [sha]})
        assert told.json()["items"] == {}

        other = uuid.uuid4().hex * 2
        later = (await stage.upload(checksum=other)).json()
        await db.transcriptcache.create(
            data={"sha256": other, "optionsHash": stage.stamp, "provider": "elevenlabs", "text": "neela", "segments": Json([])}
        )
        changed = await stage.call("owner", "PATCH", f"/transcribe-recordings/{later['id']}", json={"private": True})
        assert changed.status_code == 200
        assert await db.transcriptcache.count(where={"sha256": other}) == 0

    _run(work)


@pytest.mark.parametrize("asked", [{}, {"processingRequests": []}, {"processingRequests": None}])
def test_it_is_transcribed_whatever_the_client_asked_for(asked: dict[str, Any]) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        body = {
            "originalFilename": "a.m4a", "mediaType": "AUDIO", "mimeType": "audio/mp4", "sizeBytes": 1000,
            "objectKey": f"media/{stage.users['owner'].id}/{uuid.uuid4().hex}/a.m4a",
            "checksum": uuid.uuid4().hex * 2, "transcribeRecording": True, **asked,
        }
        made = (await stage.call("owner", "POST", "/media/complete", json=body)).json()
        jobs = {"mediaFileId": made["id"], "jobType": "TRANSCRIPTION"}
        assert await db.mediaprocessingjob.count(where=jobs) == 1
        again = await stage.call("owner", "POST", "/media/complete", json=body)
        assert again.json()["id"] == made["id"]
        assert await db.mediaprocessingjob.count(where=jobs) == 1

        await db.mediaprocessingjob.delete_many(where=jobs)
        await db.mediafile.update(where={"id": made["id"]}, data={"transcribeRequested": False, "transcriptStatus": None})
        seen = await stage.call("owner", "GET", f"/transcribe-recordings/{made['id']}")
        assert seen.json()["transcript"]["status"] == insight.NEEDS_ATTENTION, "without a job it waits for nothing"
        for state, count in {"failed": 1, "waiting": 0}.items():
            listed = await stage.call("owner", "GET", f"/transcribe-recordings?state={state}")
            assert listed.json()["total"] == count, state
        await stage.call("owner", "POST", "/media/complete", json=body)
        assert await db.mediaprocessingjob.count(where=jobs) == 1

    _run(work)


@pytest.mark.parametrize(("name", "mime", "kind", "stored"), [
    ("MSG.OPUS", "application/octet-stream", "AUDIO", "audio/ogg"),
    ("clip.mp4", "application/octet-stream", "VIDEO", "video/mp4"),
    ("notes.bin", "application/octet-stream", "DOCUMENT", "application/octet-stream"),
    ("talk.mp4", "audio/mp4", "AUDIO", "audio/mp4"),
])
def test_an_unpacked_file_without_a_type_is_what_its_name_says(name: str, mime: str, kind: str, stored: str) -> None:
    data: dict[str, Any] = {"originalFilename": name, "mimeType": mime, "mediaType": kind if mime != "application/octet-stream" else "DOCUMENT"}
    recordings.as_apart(data, None, private=False)
    assert (data["mediaType"], data["mimeType"]) == (kind, stored)


def test_several_are_linked_all_or_none(monkeypatch: pytest.MonkeyPatch) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        ids = [(await stage.upload(name=f"{n} {stage.stamp}.m4a")).json()["id"] for n in range(3)]
        artisan = await db.artisan.create(
            data={"name": f"Rani {stage.stamp}", "place": "Bagru", "createdById": stage.users["owner"].id}
        )
        rows = [await recordings.find(media_id) for media_id in ids]
        write, written = recordings._set_apart, []

        async def breaks(media_id: str, data: dict[str, Any], **kw: Any) -> None:
            if len(written) == 2:
                raise RuntimeError("the line broke")
            written.append(media_id)
            await write(media_id, data, **kw)

        monkeypatch.setattr(recordings, "_set_apart", breaks)
        with pytest.raises(RuntimeError):
            await recordings.link(rows, "artisan", artisan.id, stage.users["owner"])
        after = await db.mediafile.find_many(where={"id": {"in": ids}})
        assert [(m.apart, m.artisanId) for m in after] == [(True, None)] * 3
        monkeypatch.setattr(recordings, "_set_apart", write)
        await recordings.link(rows, "artisan", artisan.id, stage.users["owner"])
        after = await db.mediafile.find_many(where={"id": {"in": ids}})
        assert [(m.apart, m.artisanId) for m in after] == [(False, artisan.id)] * 3

        other = await db.artisan.create(
            data={"name": f"Meera {stage.stamp}", "place": "Bagru", "createdById": stage.users["owner"].id}
        )
        fresh = (await stage.upload()).json()["id"]
        body = {"ids": [fresh, ids[0]], "linkedRecordType": "artisan", "linkedRecordId": other.id}
        refused = await stage.call("owner", "POST", "/transcribe-recordings/link", json=body)
        assert refused.status_code == 409 and "already linked" in refused.json()["detail"]
        after = {m.id: m for m in await db.mediafile.find_many(where={"id": {"in": [fresh, ids[0]]}})}
        assert after[fresh].apart and after[fresh].artisanId is None and after[ids[0]].artisanId == artisan.id

    _run(work)


def test_search_finds_what_was_said_only_for_who_may_open_it() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        version = await stage.transcript(made["id"], f"\u0928\u0940\u0932\u093e kapda {stage.stamp}")
        await db.transcriptturn.update_many(
            where={"versionId": version.id}, data={"machineEnglish": f"Blue_cloth {stage.stamp}"}
        )
        spoken, english = f"\u0928\u0940\u0932\u093e kapda {stage.stamp}", f"Blue_cloth {stage.stamp}"
        for words, held in ((f"kapda {stage.stamp}", (spoken, english)), (f"blue_cloth {stage.stamp}", (english, None))):
            listed = await stage.call("holder", "GET", "/transcribe-recordings", params={"show": "all", "q": words})
            (item,) = listed.json()["items"]
            assert item["id"] == made["id"] and (item["foundIn"]["text"], item["foundIn"]["english"]) == held
        in_english = (await stage.upload(name=f"english {stage.stamp}.m4a")).json()
        version = await stage.transcript(in_english["id"], f"We dye twice {stage.stamp}")
        await db.transcriptturn.update_many(
            where={"versionId": version.id}, data={"machineEnglish": f"We dye twice {stage.stamp}"}
        )
        listed = await stage.call(
            "holder", "GET", "/transcribe-recordings", params={"show": "all", "q": f"dye twice {stage.stamp}"}
        )
        (item,) = listed.json()["items"]
        assert (item["foundIn"]["text"], item["foundIn"]["english"]) == (f"We dye twice {stage.stamp}", None)
        nothing = await stage.call(
            "holder", "GET", "/transcribe-recordings", params={"show": "all", "q": f"blue%cloth {stage.stamp}"}
        )
        assert nothing.json()["items"] == []
        await stage.call("owner", "PATCH", f"/transcribe-recordings/{made['id']}", json={"private": True})
        hidden = await stage.call(
            "holder", "GET", "/transcribe-recordings", params={"show": "all", "q": f"kapda {stage.stamp}"}
        )
        assert hidden.json()["items"] == []

    _run(work)


def test_one_message_when_all_are_through_and_the_failed_go_again(monkeypatch: pytest.MonkeyPatch) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        owner = stage.users["owner"].id
        ids = [(await stage.upload(name=f"{n} {stage.stamp}.m4a")).json()["id"] for n in range(3)]

        async def notices() -> list[str]:
            monkeypatch.setattr(recordings, "_last_waited", 0.0)
            await recordings.tell_who_waited()
            rows = await db.notification.find_many(
                where={"userId": owner, "kind": recordings.READY_KIND}, order={"createdAt": "asc"}
            )
            return [row.title for row in rows]

        early = datetime.now(UTC) - timedelta(minutes=10)
        await db.mediafile.update_many(where={"id": {"in": ids}}, data={"createdAt": early})
        assert await notices() == []
        for media_id, state in zip(ids, ("COMPLETED", "COMPLETED", "FAILED"), strict=True):
            error = "It stopped." if state == "FAILED" else None
            await db.mediafile.update(where={"id": media_id}, data={"transcriptStatus": state, "transcriptError": error})
            await db.mediaprocessingjob.update_many(
                where={"mediaFileId": media_id},
                data={"status": state, "openKey": None, "completedAt": datetime.now(UTC)},
            )
        assert await notices() == ["2 of 3 recordings are ready, 1 needs a look"]
        assert len(await notices()) == 1

        failed = await stage.call("owner", "GET", "/transcribe-recordings?state=failed")
        assert [r["id"] for r in failed.json()["items"]] == [ids[2]]
        assert (await stage.call("stranger", "POST", "/transcribe-recordings/retry", json={})).status_code == 403
        assert (await stage.call("holder", "POST", "/transcribe-recordings/retry", json={"show": "all"})).json() == {"count": 0}
        assert (await stage.call("owner", "POST", "/transcribe-recordings/retry", json={})).json() == {"count": 1}
        assert await db.mediaprocessingjob.count(where={"mediaFileId": ids[2], "status": "QUEUED"}) == 1
        again = (await stage.call("owner", "GET", f"/transcribe-recordings/{ids[2]}")).json()["transcript"]
        assert again["status"] == insight.QUEUED and again["statusMessage"] in (None, insight.WAITS["PAUSED"])
        assert (await db.mediafile.find_unique(where={"id": ids[2]})).transcriptError is None
        assert len(await notices()) == 1

    _run(work)


def test_english_is_made_whatever_the_general_switch_says(monkeypatch: pytest.MonkeyPatch) -> None:
    async def off(*_args: Any, **_kw: Any) -> bool:
        return False

    async def work(stage: Stage) -> None:
        await stage.people()
        monkeypatch.setattr(transcript_insights.app_settings, "load_translation_on", off)
        made = (await stage.upload()).json()
        await stage.transcript(made["id"], "neela kapda")
        job = await transcript_insights.enqueue_after_transcript(made["id"])
        assert job is not None
        await transcript_pipeline.stop_automatic_translation()
        assert (await db.mediaprocessingjob.find_unique(where={"id": job.id})).status == "QUEUED"
        seen = (await stage.call("owner", "GET", f"/transcripts/{made['id']}")).json()
        assert "NOT_AUTOMATIC" not in json.dumps(seen)

    _run(work)


def test_without_a_key_it_only_waits() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        job = await db.mediaprocessingjob.find_first(where={"mediaFileId": made["id"]}, include={"mediaFile": True})
        await media_queue._apply_transcription_result(
            job, {"available": False, "status": "UNAVAILABLE", "reason": "no_key", "text": None, "message": "No key."}
        )
        job = await db.mediaprocessingjob.find_unique(where={"id": job.id})
        media = await db.mediafile.find_unique(where={"id": made["id"]})
        assert (job.status, media.transcriptStatus, media.transcriptError) == ("QUEUED", "QUEUED", "No key.")

    _run(work)


@pytest.mark.parametrize(
    ("parts", "craft", "subject"),
    [({"technique": "dabu", "topic": "Dabu Printing On Cloth"}, None, "Dabu Printing On Cloth"),
     ({"technique": "Kantha Sewing", "topic": "Kantha Embroidery Work"}, "Kantha", "Sewing"),
     ({"technique": "Loom", "topic": "Bank Loan For Looms"}, "Loom", "Bank Loan"),
     ({"technique": "Indigo Vat", "topic": "Blue Cloth"}, "Hand Block Printing", "Indigo Vat"),
     ({"technique": "Potter's wheel", "topic": "Clay Pot"}, "Pottery", "Wheel"),
     ({"technique": "Bandhani", "topic": "Bandhani"}, "Bandhani", None)],
)
def test_the_subject_says_something_the_craft_does_not(parts: dict[str, str], craft: str | None, subject: str | None) -> None:
    assert recordings.subject_of(parts, craft, "Jaipur") == subject


def _settings(**change: Any) -> SimpleNamespace:
    return SimpleNamespace(**{"transcriptionPaused": False, "batchWindowEnabled": False, "transcriptBudgetPausedMonth": None, **change})


@pytest.mark.parametrize(
    ("settings", "recording_runs", "interview_runs", "line"),
    [
        (_settings(), True, True, None),
        (_settings(batchWindowEnabled=True), True, False, None),
        (_settings(transcriptionPaused=True), False, False, insight.WAITS["PAUSED"]),
        (_settings(transcriptionPaused=True, transcriptBudgetPausedMonth=insight.month_key()), True, False, None),
    ],
)
def test_what_a_recording_waits_for(
    monkeypatch: pytest.MonkeyPatch, settings: Any, recording_runs: bool, interview_runs: bool, line: str | None
) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        other = await db.mediafile.create(data={
            "mediaType": "AUDIO", "originalFilename": f"interview {stage.stamp}.m4a", "mimeType": "audio/mp4", "sizeBytes": 1,
            "bucket": "t", "objectKey": f"t/{uuid.uuid4().hex}", "url": "http://t/x", "uploadedById": stage.users["owner"].id,
        })
        interview = await db.mediaprocessingjob.create(
            data={"jobType": "TRANSCRIPTION", "status": "QUEUED", "priority": 1, "mediaFileId": other.id}
        )
        taken: list[str] = []

        async def lock(job_id: str, _worker: str) -> None:
            taken.append(job_id)

        async def row() -> Any:
            return settings

        monkeypatch.setattr(media_queue, "_lock_job", lock)
        monkeypatch.setattr(media_queue, "load_app_settings", row)
        monkeypatch.setattr(media_queue, "within_processing_window", lambda found: not found.batchWindowEnabled)
        monkeypatch.setattr(transcript_pipeline, "_settings_row", row)
        mine = await db.mediaprocessingjob.find_first(where={"mediaFileId": made["id"], "jobType": "TRANSCRIPTION"})
        await media_queue.process_next_media_jobs(limit=100_000)
        assert (mine.id in taken, interview.id in taken) == (recording_runs, interview_runs)
        path = f"/transcribe-recordings/{made['id']}"
        assert (await stage.call("owner", "GET", path)).json()["transcript"]["statusMessage"] == line
        await db.mediafile.update(where={"id": made["id"]}, data={"transcriptStatus": "QUEUED", "transcriptError": "No key."})
        assert (await stage.call("owner", "GET", path)).json()["transcript"]["statusMessage"] == (line or "No key.")

    _run(work)


def test_a_sound_nobody_asked_to_transcribe_is_not_called_waiting() -> None:
    def state(stored: str | None, job: str | None) -> tuple[str, str | None]:
        found = insight.pipeline_status(
            transcript_status=stored, transcript_error=None, has_text=False, stt_job=job, translate_job=None,
            translate_error=None, version_ready=False, pending_turns=0, paused=False, budget_paused=False, in_window=True,
            consent_refused=False,
        )
        return found.status, found.queue_reason

    assert state(None, None) == (insight.QUEUED, insight.NOT_REQUESTED)
    assert state(None, "QUEUED") == state("QUEUED", None) == (insight.QUEUED, "WAITING")


def test_at_the_monthly_limit_the_english_waits_and_says_so() -> None:
    state = insight.pipeline_status(
        transcript_status="COMPLETED", transcript_error=None, has_text=True, stt_job="COMPLETED", translate_job="QUEUED",
        translate_error=None, version_ready=True, pending_turns=3, paused=True, budget_paused=True, in_window=True,
        consent_refused=False, apart=True,
    )
    assert (state.status, state.message) == ("TRANSLATING", insight.ENGLISH_WAITS)


@pytest.mark.parametrize("process", ["main.py", "worker.py"])
def test_every_queue_process_empties_the_bin_and_tells_who_waited(process: str) -> None:
    source = (Path(recordings.__file__).parents[1] / process).read_text(encoding="utf-8")
    assert all(f"await {step}()" in source for step in ("purge_bin", "tell_who_waited", "lift_last_months_pause"))


def test_in_the_bin_nothing_waits() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        path = f"/transcribe-recordings/{made['id']}"
        assert (await stage.call("owner", "GET", path)).json()["transcript"]["status"] == insight.QUEUED
        assert (await stage.call("owner", "DELETE", path)).status_code == 204
        listed = (await stage.call("owner", "GET", "/transcribe-recordings?show=bin")).json()["items"]
        (item,) = [item for item in listed if item["id"] == made["id"]]
        assert (item["transcript"] or {}).get("status") not in insight.UNDER_WAY

    _run(work)


def test_deleted_for_good_only_from_the_bin_and_with_its_file(monkeypatch: pytest.MonkeyPatch) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        gone: list[str] = []
        monkeypatch.setattr("app.services.s3.delete_object", gone.append)
        made = (await stage.upload()).json()
        path, for_good = f"/transcribe-recordings/{made['id']}", f"/transcribe-recordings/{made['id']}?forGood=true"
        assert (await stage.call("owner", "DELETE", for_good)).status_code == 404
        assert (await stage.call("owner", "DELETE", path)).status_code == 204
        assert (await stage.call("holder", "DELETE", for_good)).status_code in {403, 404}
        media = await db.mediafile.find_unique(where={"id": made["id"]})
        assert (await stage.call("owner", "DELETE", for_good)).status_code == 204
        assert await db.mediafile.find_unique(where={"id": made["id"]}) is None
        assert await recordings.find(made["id"]) is None
        assert gone == [media.objectKey]

    _run(work)


def test_switched_off_the_page_is_gone_for_everybody(monkeypatch: pytest.MonkeyPatch) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        await recordings.share(await recordings.find(made["id"]), [stage.users["chosen"].id], stage.users["owner"])
        monkeypatch.setattr(get_settings(), "transcribe_recordings_enabled", False)
        for who in WITH_RIGHT:
            assert (await stage.call(who, "GET", "/transcribe-recordings")).status_code == 403
            assert (await stage.call(who, "GET", "/auth/me")).json()["mayTranscribeRecordings"] is False
        assert (await stage.call("chosen", "GET", f"/transcribe-recordings/{made['id']}")).status_code == 200

    _run(work)


def test_an_interview_goes_before_the_recordings_in_both_steps(monkeypatch: pytest.MonkeyPatch) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        monkeypatch.setattr(transcript_insights, "enabled", lambda: True)
        made = (await stage.upload()).json()
        other = await db.mediafile.create(data={
            "mediaType": "AUDIO", "originalFilename": f"interview {stage.stamp}.m4a", "mimeType": "audio/mp4", "sizeBytes": 1,
            "bucket": "t", "objectKey": f"t/{uuid.uuid4().hex}", "url": "http://t/x", "uploadedById": stage.users["owner"].id,
        })
        first = {}
        for media_id in (made["id"], other.id):
            await db.mediafile.update(where={"id": media_id}, data={"transcriptText": "We print.", "transcriptStatus": "COMPLETED"})
            first[media_id] = (await transcript_insights.enqueue(media_id)).priority
        speech = await db.mediaprocessingjob.find_first(where={"mediaFileId": made["id"], "jobType": "TRANSCRIPTION"})
        assert first[other.id] < first[made["id"]]
        assert speech.priority > 50

    _run(work)


@pytest.mark.parametrize("private", [False, True])
def test_no_other_door_changes_it(private: bool) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload(private=private)).json()
        await stage.transcript(made["id"], "neela kapda")
        job = await db.mediaprocessingjob.find_first(where={"mediaFileId": made["id"], "jobType": "TRANSCRIPTION"})
        await db.mediaprocessingjob.update(where={"id": job.id}, data={"status": "FAILED", "attempts": 7})
        reviews = [
            ("edit", {"fields": {"transcriptText": "changed"}, "approve": True}),
            ("approve", {"notes": "n"}),
            ("reject", {"notes": "n"}),
            ("revise", {"notes": "n"}),
        ]
        for who in stage.users:
            for end, body in reviews:
                answer = await stage.call(who, "POST", f"/review/media/{made['id']}/{end}", json=body)
                assert answer.status_code in {403, 404}, (who, end, answer.status_code)
            if who not in {"owner", "admin", "master"}:
                for method, path in (("DELETE", f"/media/{made['id']}"), ("POST", f"/media/jobs/{job.id}/retry")):
                    answer = await stage.call(who, method, path)
                    assert answer.status_code in {403, 404}, (who, path, answer.status_code)
        row = await db.mediafile.find_unique(where={"id": made["id"]})
        assert row.transcriptText == "neela kapda" and row.removedAt is None
        assert (await db.mediaprocessingjob.find_unique(where={"id": job.id})).attempts == 7

    _run(work)


def test_linked_and_then_deleted_it_is_gone_from_its_record_too() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        owner = stage.users["owner"].id
        about = {"craftName": "Dabu", "place": "Bagru", "artisanName": "Kamla", "createdById": owner}
        product = await db.productdocumentation.create(data={**about, "productName": f"Sari {stage.stamp}"})
        tool = await db.tooldocumentation.create(data={**about, "toolkitName": f"Block {stage.stamp}"})
        for kind, record, page in (("product", product, "products"), ("tool", tool, "tools")):
            made = (await stage.upload(name=f"{kind} {stage.stamp}.m4a")).json()
            await stage.transcript(made["id"], f"neela {stage.stamp}")
            body = {"ids": [made["id"]], "linkedRecordType": kind, "linkedRecordId": record.id}
            linked = await stage.call("owner", "POST", "/transcribe-recordings/link", json=body)
            assert linked.status_code == 200, linked.text
            assert made["id"] in (await stage.call("professor", "GET", f"/{page}/{record.id}")).text
            for who in ("stranger", "professor", "ministry"):
                assert (await stage.call(who, "DELETE", f"/media/{made['id']}")).status_code in {403, 404}, who
            assert (await stage.call("owner", "DELETE", f"/transcribe-recordings/{made['id']}")).status_code == 204
            for who in stage.users:
                assert (await stage.call(who, "GET", f"/media/{made['id']}")).status_code == 404, who
                assert made["id"] not in (await stage.call(who, "GET", f"/{page}/{record.id}")).text, who
            assert await _found_in(stage, "professor", (made["id"], f"{kind} {stage.stamp}.m4a")) == []
            edit = {"fields": {"transcriptText": "changed"}}
            assert (await stage.call("admin", "POST", f"/review/media/{made['id']}/edit", json=edit)).status_code == 404

    _run(work)


def test_answers_read_it_only_for_who_may_open_it() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        plain, private = (await stage.upload()).json()["id"], (await stage.upload(private=True)).json()["id"]
        for media_id in (plain, private):
            await stage.transcript(media_id, "neela kapda")
        for who, user in stage.users.items():
            opened = {
                media_id for media_id in (plain, private)
                if (await stage.call(who, "GET", f"/transcribe-recordings/{media_id}")).status_code == 200
            }
            assert await retrieval.readable_ids_of([plain, private], user) == opened, who
        assert await retrieval.readable_ids_of([plain, private], stage.users["stranger"]) == set()
        assert await retrieval.readable_ids_of([private], stage.users["professor"]) == set()

    _run(work)


def test_its_words_reach_other_prompts_only_while_it_is_linked() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        craft, term = f"craft-{stage.stamp}", f"dabu {stage.stamp}"
        await transcript_store.add_sightings(made["id"], craft, [insight.Sighting(term, "resist", None, None)], [])

        async def words() -> list[str]:
            return [row["term"] for row in await transcript_store.glossary_for([craft])]

        assert await words() == []
        await db.mediafile.update(where={"id": made["id"]}, data={"apart": False})
        assert await words() == [term]
        await db.mediafile.update(where={"id": made["id"]}, data={"removedAt": datetime.now(UTC)})
        assert await words() == []

    _run(work)


def test_made_private_only_the_uploaders_own_shares_stay() -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        made = (await stage.upload()).json()
        for who, by in (("chosen", "owner"), ("stranger", "holder"), ("grantee", None)):
            data = {"mediaFileId": made["id"], "userId": stage.users[who].id}
            await db.transcriberecordingshare.create(data={**data, **({"sharedById": stage.users[by].id} if by else {})})
        one = f"/transcribe-recordings/{made['id']}"
        assert (await stage.call("owner", "PATCH", one, json={"private": True})).status_code == 200
        kept = await db.transcriberecordingshare.find_many(where={"mediaFileId": made["id"]})
        assert [row.userId for row in kept] == [stage.users["chosen"].id]
        for who in ("stranger", "grantee"):
            assert (await stage.call(who, "GET", one)).status_code == 404

    _run(work)


@pytest.mark.parametrize(("status", "known"), [("ACTIVE", False), ("ACTIVE", True), ("SUSPENDED", False)])
def test_the_right_follows_a_changed_address(status: str, known: bool) -> None:
    async def work(stage: Stage) -> None:
        await stage.people()
        holder, new = stage.users["holder"], f"moved-{stage.stamp}@example.org"
        await db.accessroster.update(where={"email": holder.email}, data={"status": status})
        if known:
            await db.accessroster.create(data={"email": new, "status": "ACTIVE"})
        answer = await stage.call("master", "PATCH", f"/users/{holder.id}", json={"email": new})
        assert answer.status_code == 200, answer.text
        assert (await db.accessroster.find_unique(where={"email": new})).transcribeRecordings is True

    _run(work)
