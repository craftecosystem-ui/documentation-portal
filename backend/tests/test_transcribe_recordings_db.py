from __future__ import annotations

import asyncio
import io
import json
import uuid
import zipfile
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from prisma.enums import UserRole
from qv2_fixtures import needs_db

from app.api.routes import media as media_routes
from app.core.db import db
from app.core.security import create_access_token
from app.main import app
from app.services import (
    access_roster,
    transcribe_recordings as recordings,
    transcript_insights,
    transcript_pipeline,
    transcript_store,
)
from app.transcription.transcript import translate
from app.transcription.transcript.turns import Turn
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
        one = (await stage.upload(name="AUD-1.m4a", recordedAt="2026-12-28T05:00:00Z")).json()["id"]
        two = (await stage.upload(name="AUD-2.m4a", recordedAt="2026-12-28T05:00:00Z")).json()["id"]
        for media_id in (one, two):
            await stage.transcript(media_id, "neela kapda")
            await recordings.name_from_transcript(
                media_id, {"place": place, "craft": "Hand Block Printing", "technique": "Indigo Vat"}, speakers=2
            )
        view = (await stage.call("owner", "GET", f"/transcribe-recordings/{one}")).json()
        title = f"Interview_2026-12-28_Bagru-{stage.stamp.capitalize()}_Hand-Block-Printing_Indigo-Vat"
        assert view["title"].casefold() == title.casefold() and view["originalFilename"] == "AUD-1.m4a"
        second = (await stage.call("owner", "GET", f"/transcribe-recordings/{two}")).json()
        assert second["title"] == f"{view['title']}_2"
        path = f"/transcribe-recordings/{one}"
        for fmt in ("txt", "md", "docx", "pdf", "xlsx", "srt", "vtt"):
            file = await stage.call("owner", "GET", f"/transcripts/{one}/download?format={fmt}&track=original")
            assert file.status_code == 200 and view["title"] in file.headers["content-disposition"], file.text
        plain = (await stage.call("owner", "PATCH", path, json={"title": None})).json()
        assert plain["title"] == "AUD-1" and plain["named"] is False
        await recordings.name_from_transcript(one, {"place": "Jaipur"}, speakers=1)
        assert (await stage.call("owner", "GET", path)).json()["title"] == "AUD-1"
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
    assert translate.parse_naming(case["reply"], case["turns"]) == case["kept"]


@pytest.mark.parametrize("english", [True, False])
def test_the_name_comes_in_the_one_call_of_the_summary(english: bool) -> None:
    calls: list[dict[str, Any]] = []

    def post(*args: Any, **kw: Any) -> Any:
        calls.append({"args": args, **kw})
        raise AssertionError("no second call")

    reply = SimpleNamespace(
        data={"translations": [], "summary": ["Blue cloth."], "primaryLanguage": "hi",
              "naming": {"place": {"name": "Bagru", "heard": "बगरू में"}}},
        model="test", cost_usd=0.0, input_tokens=1, output_tokens=1,
    )
    with pytest.MonkeyPatch.context() as patch:
        asked: list[dict[str, Any]] = []
        patch.setattr(translate.gemini, "generate_json", lambda **kw: asked.append(kw) or reply)
        result = translate.run_pass(
            [translate.TurnIn("a", "Speaker 1", "en" if english else "hi", "हम बगरू में रहते हैं")],
            keys=[], english=english, naming=True, post=post,
        )
    assert len(asked) == 1 and result.naming == {"place": "Bagru"} and result.summary == ["Blue cloth."]
    assert "naming" in asked[0]["schema"]["properties"] and not calls
