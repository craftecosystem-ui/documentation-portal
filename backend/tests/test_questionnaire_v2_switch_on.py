from __future__ import annotations

import asyncio
import hashlib
import uuid
from types import SimpleNamespace
from typing import Any

import pytest
from fastapi import HTTPException
from qv2_fixtures import (
    complete_request,
    connect,
    key_for,
    needs_db,
    no_outside_calls,
    patch_db,
    record_take,
    run,
    seed,
    session_create,
    settings_v2,
    t,
)


def _code(exc: pytest.ExceptionInfo) -> str:
    return exc.value.detail["code"]


def _presign(ids: Any, session_id: str, clip: str, **extra: Any) -> Any:
    from app.questionnaire.schemas import PresignRequest

    return PresignRequest.model_validate({
        "linkedRecordType": "questionnaire_session", "sessionId": session_id, "clientClipKey": clip, "sizeBytes": 3_400_000,
        "contentType": "audio/mp4", "extension": "m4a", "targets": [{"questionLineageId": ids.questions["D3"]}],
        "subjectArtisanIds": [ids.artisans[0]], "deviceCapturedAt": "2026-06-20T12:54:00Z", "clockOffsetMs": 0, **extra,
    })


def _today() -> str:
    from app.questionnaire.common import today_ist

    return today_ist().isoformat()


@needs_db
def test_h1_a_replace_removes_only_for_a_content_admin_and_only_in_the_same_session(monkeypatch) -> None:
    from app.questionnaire import recordings, sessions

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        other, _ = await sessions.create_session(session_create(ids, ids.artisans[1:2], day="2026-06-21"), ids.other)
        mine = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(0))
        theirs = await record_take(client, ids, other["id"], ids.other, targets=[{"sectionId": ids.sections["D"]}], at=t(24))
        await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["B"]}], at=t(0.1),
                          replacesRecordingId=theirs["id"])
        assert (await recordings.recording_payload(client, theirs["id"]))["removedAt"] is None
        redo = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(0.2),
                                 replacesRecordingId=mine["id"], ackedRecordingIds=[mine["id"]])
        assert (await recordings.recording_payload(client, mine["id"]))["removedAt"] is None
        assert redo["subjects"][0]["repeatReason"] == "REDO"
        admin_take = await record_take(client, ids, s["id"], ids.admin, targets=[{"sectionId": ids.sections["D"]}], at=t(0.3),
                                       replacesRecordingId=redo["id"], ackedRecordingIds=[mine["id"], redo["id"]])
        assert (await recordings.recording_payload(client, redo["id"]))["removedAt"] is not None
        await record_take(client, ids, s["id"], ids.admin, targets=[{"sectionId": ids.sections["F"]}], at=t(0.4),
                          replacesRecordingId=theirs["id"])
        assert (await recordings.recording_payload(client, theirs["id"]))["removedAt"] is None
        assert admin_take["filing"] == "FILED"
        await client.disconnect()

    run(go())


@needs_db
def test_h2_decide_needs_a_live_other_take_in_the_session_on_the_same_target(monkeypatch) -> None:
    from app.questionnaire import recordings, sessions
    from app.questionnaire.schemas import DecideRequest

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        elsewhere, _ = await sessions.create_session(session_create(ids, ids.artisans[:1], day="2026-06-22"), ids.lead)
        one = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(0))
        two = await record_take(client, ids, s["id"], ids.other, targets=[{"sectionId": ids.sections["D"]}], at=t(0.5))
        assert two["filing"] == "NEEDS_DECISION"
        far = await record_take(client, ids, elsewhere["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(48))
        section_b = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["B"]}], at=t(0.6))
        for other in (two["id"], far["id"], section_b["id"], "no-such-take"):
            with pytest.raises(HTTPException) as bad:
                await recordings.decide(two["id"], DecideRequest(action="CONTINUATION", otherRecordingId=other), ids.lead, client=client)
            assert _code(bad) == "VALIDATION_FAILED", other
        with pytest.raises(HTTPException) as keep:
            await recordings.decide(two["id"], DecideRequest(action="KEEP_THIS", otherRecordingId=one["id"]), ids.prof, client=client)
        assert keep.value.status_code == 403
        kept = await recordings.decide(two["id"], DecideRequest(action="KEEP_THIS", otherRecordingId=one["id"]), ids.admin, client=client)
        assert kept["filing"] == "FILED"
        assert (await recordings.recording_payload(client, one["id"]))["removedAt"] is not None
        await client.disconnect()

    run(go())


@needs_db
def test_h4_presign_complete_and_the_client_key_follow_a_merge_and_merges_never_chain(monkeypatch) -> None:
    from app.questionnaire import recordings, sessions

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        a_body = session_create(ids, ids.artisans[:1])
        a, _ = await sessions.create_session(a_body, ids.lead)
        b, _ = await sessions.create_session(session_create(ids, ids.artisans[1:2]), ids.lead)
        c, _ = await sessions.create_session(session_create(ids, ids.artisans[2:3]), ids.lead)
        await sessions.merge_into(a["id"], b["id"], ids.admin)
        merged = await sessions.merge_into(c["id"], a["id"], ids.admin)
        assert merged["id"] == b["id"]
        intent = await recordings.presign(_presign(ids, a["id"], f"h4-{ids.tag}"), ids.lead)
        rows = await client.query_raw('SELECT "sessionId" FROM "MediaUploadIntent" WHERE "clientClipKey" = $1', f"h4-{ids.tag}")
        assert rows[0]["sessionId"] == b["id"]
        rec, _ = await recordings.complete(complete_request(intent["objectKey"], a["id"], clip=f"h4-{ids.tag}",
                                                            targets=[{"sectionId": ids.sections["D"]}]), ids.lead, client=client)
        assert rec["sessionId"] == b["id"], "a queued clip for a merged-away session is filed where it now lives"
        again, created = await sessions.create_session(a_body, ids.lead)
        assert again["id"] == b["id"] and created is False
        await client.disconnect()

    run(go())


@needs_db
def test_h8_a_dropped_multipart_upload_restarts_on_the_same_key_and_h9_a_closed_intent_signs_nothing(monkeypatch) -> None:
    from app.questionnaire import recordings, sessions
    from app.services import s3

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        stubs = no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        big = _presign(ids, s["id"], f"big-{ids.tag}", sizeBytes=40_000_000, extension="wav", contentType="audio/wav")
        first = await recordings.multipart_create(big, ids.lead)

        def gone(key: str, upload_id: str) -> list:
            raise s3.NoSuchUpload(upload_id)

        monkeypatch.setattr(s3, "list_uploaded_parts", gone)
        again = await recordings.multipart_create(big, ids.lead)
        assert again["uploadId"] != first["uploadId"] and again["objectKey"] == first["objectKey"] and again["partsDone"] == []
        state = await recordings.upload_state(f"big-{ids.tag}", ids.lead)
        assert state["multipartUploadId"] is None, "a dead id is cleared, never a 500"
        small = _presign(ids, s["id"], f"small-{ids.tag}")
        signed = await recordings.presign(small, ids.lead)
        await recordings.complete(complete_request(signed["objectKey"], s["id"], clip=f"small-{ids.tag}",
                                                   targets=[{"sectionId": ids.sections["D"]}]), ids.lead, client=client)
        presigned = len(stubs["calls"]["presign"])
        replay = await recordings.presign(small, ids.lead)
        assert replay == {"objectKey": signed["objectKey"], "closed": True}
        assert len(stubs["calls"]["presign"]) == presigned, "a filed clip's object is never signed again"
        assert (await recordings.multipart_create(_presign(ids, s["id"], f"small-{ids.tag}"), ids.lead))["closed"] is True
        await client.disconnect()

    run(go())


@needs_db
def test_h10_the_sha_worker_keeps_the_earliest_copy_whichever_is_verified_first(monkeypatch) -> None:
    from app.questionnaire import recordings, sessions

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:2]), ids.lead)
        same = lambda key: (hashlib.sha256(f"same bytes {ids.tag}".encode()).hexdigest(), 9)  # noqa: E731
        early = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["B"]}], at=t(0),
                                  subjects=[{"artisanId": ids.artisans[0], "role": "ANSWERED"}])
        late = await record_take(client, ids, s["id"], ids.other, targets=[{"sectionId": ids.sections["D"]}], at=t(0.1),
                                 subjects=[{"artisanId": ids.artisans[1], "role": "ANSWERED"}])
        assert (await recordings.verify_sha(late["mediaFileId"], client=client, hasher=same))["status"] == "VERIFIED"
        out = await recordings.verify_sha(early["mediaFileId"], client=client, hasher=same)
        assert out["status"] == "KEPT_EARLIEST"
        kept = await recordings.recording_payload(client, early["id"])
        gone = await recordings.recording_payload(client, late["id"])
        assert kept["removedAt"] is None and gone["removedAt"] is not None
        assert {x["artisanId"] for x in kept["subjects"]} == set(ids.artisans[:2])
        assert {x["targetKey"] for x in kept["targets"]} == {f"S:{ids.sections['B']}", f"S:{ids.sections['D']}"}, "the copy's targets join the kept take"
        other, _ = await sessions.create_session(session_create(ids, ids.artisans[2:3], day="2026-06-25"), ids.other)
        far = await record_take(client, ids, other["id"], ids.other, targets=[{"sectionId": ids.sections["B"]}], at=t(100))
        assert (await recordings.verify_sha(far["mediaFileId"], client=client, hasher=same))["status"] == "SAME_FILE_OTHER_SESSION"
        row = await client.query_raw(
            'SELECT "status"::text AS s, "extraMetadata"->\'questionnaireV2\'->>\'twinRecordingId\' AS twin FROM "MediaFile" WHERE "id" = $1',
            far["mediaFileId"],
        )
        assert row[0]["s"] == "PENDING" and row[0]["twin"] == early["id"]
        jobs = await client.query_raw(
            "SELECT \"status\"::text AS s FROM \"MediaProcessingJob\" WHERE \"mediaFileId\" = $1 AND \"jobType\" = 'TRANSCRIPTION'",
            far["mediaFileId"],
        )
        assert jobs and all(j["s"] == "QUEUED" for j in jobs)
        await client.disconnect()

    run(go())


def _old_body(ids: Any, artisans: list[str], **extra: Any) -> dict[str, Any]:
    return {
        "title": "typed by an old build", "questionnaireId": ids.q, "language": "Bangla", "artisanIds": artisans,
        "location": {"latitude": 26.8, "longitude": 75.5, "state": "Rajasthan", "district": "Jaipur"}, **extra,
    }


@needs_db
def test_h5_an_old_create_attaches_only_a_member_of_the_open_session(monkeypatch) -> None:
    from app.api.routes import questionnaire
    from app.questionnaire import sessions
    from app.schemas.questionnaire import QuestionnaireInterviewCreate

    settings_v2(monkeypatch, True)

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client, workshop=False)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:2], day=_today()), ids.lead)
        request = SimpleNamespace(headers={"x-app-version": "0.0.13"})
        body = _old_body(ids, ids.artisans[:2], responses=[{"questionId": ids.questions["D1"], "answerText": "Chisels"}])

        async def members() -> dict[str, str]:
            rows = await client.query_raw(
                'SELECT "userId", "role"::text AS role FROM "QuestionnaireInterviewResearcher" WHERE "interviewId" = $1', s["id"]
            )
            return {r["userId"]: r["role"] for r in rows}

        with pytest.raises(HTTPException) as outsider:
            await questionnaire.create_interview(QuestionnaireInterviewCreate.model_validate(body), request, ids.vol)
        assert outsider.value.status_code == 403
        assert ids.vol.id not in await members(), "an old create never grants itself membership"

        await sessions.add_researcher(client, s["id"], ids.vol.id, "VOLUNTEER")
        attached = await questionnaire.create_interview(QuestionnaireInterviewCreate.model_validate(body), request, ids.vol)
        assert attached["id"] == s["id"], "a member is attached to the matching open session"
        assert (await members())[ids.vol.id] == "VOLUNTEER"
        count = await client.query_raw('SELECT count(*) AS n FROM "QuestionnaireInterview" WHERE "questionnaireId" = $1', ids.q)
        assert int(count[0]["n"]) == 1, "no new session"
        with pytest.raises(HTTPException) as nothing:
            await questionnaire.create_interview(QuestionnaireInterviewCreate.model_validate(_old_body(ids, ids.artisans[2:3])), request, ids.vol)
        assert nothing.value.status_code == 403
        await client.disconnect()

    run(go())


@needs_db
def test_h5_old_responses_are_create_only_and_the_patch_shim_keeps_v2_whole(monkeypatch) -> None:
    from app.api.routes import questionnaire
    from app.questionnaire import answers, sessions
    from app.questionnaire.schemas import AnswersPut
    from app.schemas.questionnaire import QuestionnaireInterviewCreate, QuestionnaireInterviewUpdate

    settings_v2(monkeypatch, True)

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client, workshop=False)
        a0, a1, a2 = ids.artisans
        s, _ = await sessions.create_session(session_create(ids, [a0, a1]), ids.lead)
        await answers.put_answers(AnswersPut.model_validate({"items": [
            {"artisanId": a0, "questionLineageId": ids.questions["D1"], "text": "Teak", "sessionId": s["id"]}]}), ids.prof)
        request = SimpleNamespace(headers={})
        body = _old_body(ids, [a0], responses=[{"questionId": ids.questions["D1"], "answerText": "stale words"}])
        await questionnaire.create_interview(QuestionnaireInterviewCreate.model_validate(body), request, ids.lead)
        current = await answers.current_answer(client, a0, ids.questions["D1"])
        assert current["text"] == "Teak", "an old build's text never overwrites a newer answer"
        await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(0),
                          subjects=[{"artisanId": a0, "role": "ANSWERED"}])
        before = await client.query_raw('SELECT "title" FROM "QuestionnaireInterview" WHERE "id" = $1', s["id"])
        patch = QuestionnaireInterviewUpdate.model_validate({
            "title": "renamed by hand", "artisanIds": [a1, a2],
            "responses": [{"questionId": ids.questions["D2"], "answerText": "Sheesham"}],
        })
        await questionnaire.update_interview(s["id"], patch, ids.lead)
        row = await client.query_raw('SELECT "title", "legacyTitle" FROM "QuestionnaireInterview" WHERE "id" = $1', s["id"])
        assert (row[0]["legacyTitle"] or "").lower() == "renamed by hand" and row[0]["title"].lower() != "renamed by hand"
        assert row[0]["title"].startswith("Group-Interview_") and before[0]["title"].startswith("Group-Interview_")
        people = await sessions.participant_ids(client, s["id"])
        assert set(people) == {a0, a1, a2}, "a participant with takes is never dropped by an old edit; a new one is added"
        written = await answers.current_answer(client, a2, ids.questions["D2"])
        assert written and written["text"] == "Sheesham"
        frozen = await client.query_raw('SELECT count(*) AS n FROM "QuestionnaireResponse" WHERE "interviewId" = $1', s["id"])
        assert int(frozen[0]["n"]) == 0, "nothing is written to the frozen table v2 never reads"
        await client.disconnect()

    run(go())


@needs_db
def test_m2_an_undecided_take_covers_nothing_and_a_retired_question_never_completes_a_section(monkeypatch) -> None:
    from app.questionnaire import coverage, sessions

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client, sections={"B": 2, "D": 2})
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        take = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(0))
        await client.execute_raw('UPDATE "QuestionnaireRecording" SET "filing" = \'NEEDS_DECISION\' WHERE "id" = $1', take["id"])
        grid = await coverage.grid(ids.q, artisan_ids=ids.artisans[:1], client=client)
        cell = next(sec for sec in grid["sections"] if sec["code"] == "D")["cells"][0]
        assert cell["state"] == "NEEDS_DECISION" and not coverage.section_covered(cell)
        for code in ("B1", "B2"):
            await record_take(client, ids, s["id"], ids.lead, targets=[{"questionLineageId": ids.questions[code]}], at=t(1))
        await client.execute_raw('UPDATE "QuestionnaireQuestion" SET "retiredAt" = now(), "isActive" = false WHERE "id" = $1', ids.questions["B2"])
        await client.execute_raw(
            'INSERT INTO "QuestionnaireQuestion" ("id", "questionnaireId", "sectionCode", "sectionTitle", "prompt", "sortOrder", "sectionId", "updatedAt") '
            "VALUES ($1, $2, 'B', 'Section B', 'A new question nobody answered', 9, $3, now())", f"qB9{ids.tag}", ids.q, ids.sections["B"],
        )
        grid = await coverage.grid(ids.q, artisan_ids=ids.artisans[:1], client=client)
        b = next(sec for sec in grid["sections"] if sec["code"] == "B")["cells"][0]
        assert b["covered"] == 1 and b["total"] == 2 and not coverage.section_covered(b), "the retired B2 does not count"
        await client.disconnect()

    run(go())


def test_m7_the_queue_writes_a_refusal_as_refused_consent(monkeypatch) -> None:
    from app.services import media_queue
    from app.transcription.consent import verdict_for

    notes: list[dict] = []

    class _Media:
        async def update(self, **kwargs: Any) -> None:
            notes.append(kwargs["data"])

    monkeypatch.setattr(media_queue, "db", SimpleNamespace(mediafile=_Media()))
    asyncio.run(media_queue._record_consent_refusal({"id": "m-1"}, verdict_for("REFUSED")))
    assert notes[-1]["transcriptStatus"] == "REFUSED_CONSENT"
    asyncio.run(media_queue._record_consent_refusal({"id": "m-2"}, verdict_for(None)))
    assert notes[-1]["transcriptStatus"] == media_queue.FAILED, "an unreadable store retries; it is not a refusal"


@needs_db
def test_m7_a_grant_requeues_held_recordings_by_every_link_the_gate_reads(monkeypatch) -> None:
    from app.questionnaire import sessions
    from app.services import consent_gate, transcription_enqueue as transcription
    from app.transcription.consent import CONSENT_REFUSED_MESSAGE

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        held = {}
        for name, status, error in (("legacy", "FAILED", CONSENT_REFUSED_MESSAGE), ("refused", "REFUSED_CONSENT", None), ("other", "FAILED", "network")):
            mid = f"{name}{ids.tag}"
            held[name] = mid
            await client.execute_raw(
                'INSERT INTO "MediaFile" ("id", "originalFilename", "mediaType", "mimeType", "sizeBytes", "bucket", "objectKey", '
                '"questionnaireInterviewId", "uploadedById", "transcriptStatus", "transcriptError", "updatedAt") '
                "VALUES ($1, 'x.m4a', 'AUDIO', 'audio/mp4', 5, 'b', $2, $3, $4, $5, $6, now())",
                mid, f"media/{ids.lead.id}/{mid}.m4a", s["id"], ids.lead.id, status, error,
            )
        await consent_gate.record_artisan_consent(ids.artisans[0], state="GRANTED", basis="VERBAL_RECORDED", actor_id=ids.lead.id, client=client)
        queued = await transcription.requeue_held(artisan_id=ids.artisans[0], requested_by_id=ids.lead.id, client=client)
        assert queued == 2, "the old FAILED-for-consent note and REFUSED_CONSENT, never an unrelated failure"
        rows = await client.query_raw('SELECT "id", "transcriptStatus" FROM "MediaFile" WHERE "id" = ANY($1::text[])', list(held.values()))
        by = {r["id"]: r["transcriptStatus"] for r in rows}
        assert by[held["legacy"]] == "QUEUED" and by[held["refused"]] == "QUEUED" and by[held["other"]] == "FAILED"
        await client.disconnect()

    run(go())


@needs_db
def test_m10_m11_a_relink_and_a_move_add_the_subjects_and_m12_removed_takes_are_listed(monkeypatch) -> None:
    from app.questionnaire import recordings, sessions
    from app.questionnaire.schemas import RecordingPatch

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        a, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        b, _ = await sessions.create_session(session_create(ids, ids.artisans[1:2], day="2026-06-21"), ids.lead)
        c, _ = await sessions.create_session(session_create(ids, ids.artisans[2:3], day="2026-06-22"), ids.lead)
        take = await record_take(client, ids, a["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(0))
        moved = await recordings.relink_take(take["id"], b["id"], ids.admin, client=client)
        assert moved["sessionId"] == b["id"]
        assert ids.artisans[0] in await sessions.participant_ids(client, b["id"]), "the take's subject joins the session it moved to"
        events = await client.query_raw('SELECT "kind" FROM "QuestionnaireRecordingEvent" WHERE "recordingId" = $1', take["id"])
        assert "MOVE" in {e["kind"] for e in events}
        title = await client.query_raw('SELECT "title" FROM "QuestionnaireInterview" WHERE "id" = $1', b["id"])
        assert title[0]["title"].startswith("Group-Interview_"), "the title follows the new participant"
        patched = await recordings.patch(take["id"], RecordingPatch(version=moved["version"], sessionId=c["id"]), ids.lead, client=client)
        assert patched["sessionId"] == c["id"] and ids.artisans[0] in await sessions.participant_ids(client, c["id"])
        await recordings.remove(take["id"], ids.admin, client=client)
        listed = await recordings.removed_takes(ids.lead, session_id=c["id"], client=client)
        assert [r["id"] for r in listed["items"]] == [take["id"]]
        by_artisan = await recordings.removed_takes(ids.lead, artisan_id=ids.artisans[0], client=client)
        assert take["id"] in [r["id"] for r in by_artisan["items"]]
        await client.disconnect()

    run(go())


@needs_db
def test_m13_new_content_on_an_approved_session_is_back_in_review_and_m14_primary_changes_are_logged(monkeypatch) -> None:
    from app.api.routes import review
    from app.questionnaire import inbox, recordings, sessions
    from app.schemas.common import ReviewAction
    from app.services import email_outbox

    async def no_mail(**kwargs: Any) -> int:
        return 0

    monkeypatch.setattr(email_outbox, "notify_review_decision", no_mail)
    settings_v2(monkeypatch, True)

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        first = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(0))
        await review.set_review_status("questionnaire", s["id"], "APPROVED", ReviewAction(notes=None), ids.admin, notify=False)
        assert review.pending_where("questionnaire", review.PendingFilters())["OR"][1]["pendingChangesAt"] == {"not": None}
        second = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(30))
        row = await client.query_raw('SELECT "status"::text AS s, "pendingChangesAt" FROM "QuestionnaireInterview" WHERE "id" = $1', s["id"])
        assert row[0]["s"] == "APPROVED" and row[0]["pendingChangesAt"] is not None, "back in the review queue, still approved"
        await review.set_review_status("questionnaire", s["id"], "APPROVED", ReviewAction(notes=None), ids.admin, notify=False)
        row = await client.query_raw('SELECT "pendingChangesAt" FROM "QuestionnaireInterview" WHERE "id" = $1', s["id"])
        assert row[0]["pendingChangesAt"] is None
        await recordings.make_primary(first["id"], SimpleNamespace(artisanId=ids.artisans[0], targetKey=f"S:{ids.sections['D']}"),
                                      ids.prof, client=client)
        changed = (await inbox.inbox(ids.lead, client=client))["primaryChanged"]
        import json

        moves = [c["change"] if isinstance(c["change"], dict) else json.loads(c["change"]) for c in changed if c["recordingId"] == first["id"]]
        assert any(m["from"] == second["id"] for m in moves), "the inbox's Primary changed section is fed"
        await client.disconnect()

    run(go())


@needs_db
def test_m15_answer_writes_and_proposals_are_permissioned(monkeypatch) -> None:
    from app.questionnaire import answers, sessions
    from app.questionnaire.schemas import AnswersPut

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        out = await answers.put_answers(AnswersPut.model_validate({"items": [
            {"artisanId": ids.artisans[2], "questionLineageId": ids.questions["D1"], "text": "Not here", "sessionId": s["id"]},
            {"artisanId": ids.artisans[0], "questionLineageId": ids.questions["D1"], "text": "Here", "sessionId": s["id"]},
        ]}), ids.lead)
        assert [r["status"] for r in out["results"]] == ["FORBIDDEN", "SAVED"]
        take = await record_take(client, ids, s["id"], ids.lead, targets=[{"questionLineageId": ids.questions["D2"]}], at=t(0))
        with pytest.raises(HTTPException) as refused:
            await answers.proposals(take["id"], ids.vol)
        assert refused.value.status_code == 403
        await client.disconnect()

    run(go())


@needs_db
def test_m16_sessions_start_only_on_live_instruments_and_the_builder_keeps_coverage(monkeypatch) -> None:
    from app.api.routes import questionnaire
    from app.questionnaire import sessions
    from app.schemas.questionnaire import (
        QuestionnaireDefaultUpdate,
        QuestionnaireQuestionReorder,
        QuestionnaireQuestionUpdate,
        QuestionnaireSectionUpdate,
        QuestionnaireUpdate,
    )

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        await client.execute_raw('UPDATE "Questionnaire" SET "createdById" = $1 WHERE "id" = $2', ids.prof.id, ids.q)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        await record_take(client, ids, s["id"], ids.lead, targets=[{"questionLineageId": ids.questions["D1"]}], at=t(0))
        new = await questionnaire.update_question(ids.questions["D1"], QuestionnaireQuestionUpdate(prompt="Which chisel do you reach for first?"), ids.prof)
        assert new["id"] != ids.questions["D1"]
        old = await client.query_raw('SELECT "supersededById", "retiredAt" FROM "QuestionnaireQuestion" WHERE "id" = $1', ids.questions["D1"])
        assert old[0]["supersededById"] == new["id"] and old[0]["retiredAt"] is not None
        lineage = await client.query_raw('SELECT "lineageId", "displayCode" FROM "QuestionnaireQuestion" WHERE "id" = $1', new["id"])
        assert lineage[0]["lineageId"] == ids.questions["D1"] and lineage[0]["displayCode"] == ids.codes[ids.questions["D1"]]
        with pytest.raises(HTTPException) as moved:
            await questionnaire.reorder_questions(QuestionnaireQuestionReorder(sectionId=ids.sections["F"], questionIds=[new["id"]]), ids.prof)
        assert moved.value.status_code == 409
        await client.execute_raw('UPDATE "QuestionnaireQuestion" SET "isActive" = false WHERE "id" = $1', ids.questions["B2"])
        await questionnaire.delete_section(ids.sections["B"], ids.admin)
        await questionnaire.update_section(ids.sections["B"], QuestionnaireSectionUpdate(isActive=True), ids.prof)
        active = await client.query_raw('SELECT "id", "isActive" FROM "QuestionnaireQuestion" WHERE "sectionId" = $1', ids.sections["B"])
        assert {r["id"]: r["isActive"] for r in active} == {ids.questions["B1"]: True, ids.questions["B2"]: False}
        other_q = f"q2{ids.tag}"
        await client.execute_raw('INSERT INTO "Questionnaire" ("id", "title", "sortOrder", "updatedAt") VALUES ($1, $2, 2, now())', other_q, f"Second {ids.tag}")
        with pytest.raises(HTTPException) as retire:
            await questionnaire.update_questionnaire(other_q, QuestionnaireUpdate(isActive=False), ids.prof)
        assert retire.value.status_code == 403
        await questionnaire.set_default_questionnaire(ids.q, QuestionnaireDefaultUpdate(isDefault=True), ids.admin)
        await questionnaire.set_default_questionnaire(other_q, QuestionnaireDefaultUpdate(isDefault=False), ids.admin)
        default = await client.query_raw('SELECT "isDefault" FROM "Questionnaire" WHERE "id" = $1', ids.q)
        assert default[0]["isDefault"] is True
        await client.execute_raw('UPDATE "Questionnaire" SET "isActive" = false WHERE "id" = $1', other_q)
        body = session_create(ids, ids.artisans[:1], workshopId=None).model_copy(update={"questionnaireId": other_q})
        with pytest.raises(HTTPException) as retired:
            await sessions.create_session(body, ids.lead)
        assert _code(retired) == "VALIDATION_FAILED"
        await client.disconnect()

    run(go())


@needs_db
def test_m24_the_artisan_merge_moves_v2_rows_and_deletes_in_one_transaction(monkeypatch) -> None:
    from app.questionnaire import merge, sessions

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        keep, dupe = ids.artisans[0], ids.artisans[1]
        s, _ = await sessions.create_session(session_create(ids, [keep]), ids.lead)
        await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(0),
                          subjects=[{"artisanId": dupe, "role": "ANSWERED"}])
        await client.execute_raw('DELETE FROM "QuestionnaireInterviewArtisan" WHERE "artisanId" = $1', dupe)

        async def boom(*_a: Any, **_k: Any) -> None:
            raise RuntimeError("the delete failed")

        real = merge.move_rows

        async def moved_then_fail(tx: Any, keep_id: str, merge_id: str) -> dict:
            out = await real(tx, keep_id, merge_id)
            await boom()
            return out

        monkeypatch.setattr(merge, "move_rows", moved_then_fail)
        with pytest.raises(RuntimeError):
            await merge.merge_and_delete(keep, dupe, client=client)
        still = await client.query_raw('SELECT "artisanId" FROM "QuestionnaireRecordingSubject" WHERE "artisanId" = $1', dupe)
        assert still, "a failure part-way moves nothing: one transaction"
        monkeypatch.setattr(merge, "move_rows", real)
        await merge.merge_and_delete(keep, dupe, client=client)
        gone = await client.query_raw('SELECT count(*) AS n FROM "Artisan" WHERE "id" = $1', dupe)
        moved = await client.query_raw('SELECT count(*) AS n FROM "QuestionnaireRecordingSubject" WHERE "artisanId" = $1', keep)
        assert int(gone[0]["n"]) == 0 and int(moved[0]["n"]) == 1
        await client.disconnect()

    run(go())


@needs_db
def test_low_part_two_names_end_p2_and_complete_checks_its_object_and_its_caller(monkeypatch) -> None:
    from app.questionnaire import recordings, sessions

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        stubs = no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        part1 = await record_take(client, ids, s["id"], ids.lead, targets=[{"questionLineageId": ids.questions["D3"]}], at=t(0))
        p2 = await recordings.presign(_presign(ids, s["id"], f"p2-{ids.tag}", continuationOfId=part1["id"]), ids.lead)
        assert p2["objectKey"].endswith("_Recording_D-Q03-P2.m4a"), p2["objectKey"]
        missing = key_for(ids.lead)
        stubs["missing"].add(missing)
        with pytest.raises(HTTPException) as nothing:
            await recordings.complete(complete_request(missing, s["id"]), ids.lead, client=client)
        assert nothing.value.status_code == 404 and nothing.value.detail["reason"] == "UPLOAD_MISSING"
        with pytest.raises(HTTPException) as wrong:
            await recordings.complete(complete_request(key_for(ids.lead), s["id"], clip=f"p2-{ids.tag}"), ids.lead, client=client)
        assert _code(wrong) == "VALIDATION_FAILED"
        with pytest.raises(HTTPException) as volunteer:
            await recordings.complete(complete_request(key_for(ids.vol), s["id"]), ids.vol, client=client)
        assert volunteer.value.status_code == 403
        await client.disconnect()

    run(go())


@needs_db
def test_low_an_expired_intent_is_rearmed_never_closed_and_the_sweep_aborts_its_upload(monkeypatch) -> None:
    from app.questionnaire import recordings, sessions

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        stubs = no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        big = _presign(ids, s["id"], f"old-{ids.tag}", sizeBytes=40_000_000, extension="wav", contentType="audio/wav")
        first = await recordings.multipart_create(big, ids.lead)
        await client.execute_raw("UPDATE \"MediaUploadIntent\" SET \"expiresAt\" = now() - interval '1 day' WHERE \"clientClipKey\" = $1", f"old-{ids.tag}")
        swept = await recordings.sweep_expired_intents(client=client)
        assert swept >= 1 and (first["objectKey"], first["uploadId"]) in stubs["calls"]["aborted"]
        again = await recordings.multipart_create(big, ids.lead)
        assert again["closed"] is False and again["objectKey"] == first["objectKey"] and again["uploadId"] != first["uploadId"]
        row = await client.query_raw('SELECT "expiresAt" > (now() AT TIME ZONE \'UTC\') AS fresh, "closedAt" FROM "MediaUploadIntent" WHERE "clientClipKey" = $1',
                                     f"old-{ids.tag}")
        assert row[0]["fresh"] is True and row[0]["closedAt"] is None
        await client.disconnect()

    run(go())


@needs_db
def test_a_discarded_take_is_closed_only_by_its_uploader_or_an_admin_and_is_never_signed_or_filed_again(monkeypatch) -> None:
    from app.questionnaire import recordings, sessions

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        stubs = no_outside_calls(monkeypatch)
        aborted = stubs["calls"]["aborted"]
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        clip, old = f"gone-{ids.tag}", f"stale-{ids.tag}"
        big = _presign(ids, s["id"], clip, sizeBytes=40_000_000, extension="wav", contentType="audio/wav")
        upload = await recordings.multipart_create(big, ids.lead)

        async def intent(key: str) -> dict:
            rows = await client.query_raw('SELECT "closedAt", "multipartUploadId" FROM "MediaUploadIntent" WHERE "clientClipKey" = $1', key)
            return rows[0]

        with pytest.raises(HTTPException) as unknown:
            await recordings.abandon(f"none-{ids.tag}", ids.lead)
        assert unknown.value.status_code == 404
        with pytest.raises(HTTPException) as stranger:
            await recordings.abandon(clip, ids.prof)
        assert stranger.value.status_code == 403
        untouched = await intent(clip)
        assert untouched["closedAt"] is None and untouched["multipartUploadId"] == upload["uploadId"] and aborted == []
        assert (await recordings.abandon(clip, ids.lead))["abandoned"] is True
        assert aborted == [(upload["objectKey"], upload["uploadId"])]
        assert (await intent(clip))["closedAt"] is not None
        assert (await recordings.abandon(clip, ids.admin))["abandoned"] is False and len(aborted) == 1
        for sign in (recordings.presign, recordings.multipart_create):
            with pytest.raises(HTTPException) as refused:
                await sign(big, ids.lead)
            assert refused.value.status_code == 404
        with pytest.raises(HTTPException) as filed:
            await recordings.complete(complete_request(upload["objectKey"], s["id"], clip=clip), ids.lead, client=client)
        assert filed.value.status_code == 404 and "reason" not in filed.value.detail
        await recordings.multipart_create(_presign(ids, s["id"], old, sizeBytes=40_000_000, extension="wav", contentType="audio/wav"), ids.lead)
        await client.execute_raw("UPDATE \"MediaUploadIntent\" SET \"expiresAt\" = now() - interval '1 day' WHERE \"clientClipKey\" = $1", old)
        assert (await recordings.abandon(old, ids.lead))["abandoned"] is False and len(aborted) == 1
        assert (await intent(old))["closedAt"] is None
        await client.disconnect()

    run(go())


@needs_db
def test_low_continue_is_idempotent_and_join_checks_the_workshop_and_limits_guesses(monkeypatch) -> None:
    from app.questionnaire import sessions
    from app.questionnaire.schemas import ContinueRequest

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:2]), ids.lead)
        ask = ContinueRequest(fromSessionId=s["id"], artisanIds=ids.artisans[:2], split="EACH", sessionDate="2026-06-23")
        one = await sessions.continue_sessions(ask, ids.lead)
        two = await sessions.continue_sessions(ask, ids.lead)
        assert [x["id"] for x in one["sessions"]] == [x["id"] for x in two["sessions"]], "a replay makes no new sessions"
        sessions._JOIN_MISSES.clear()
        for _ in range(sessions.JOIN_MISSES_PER_WINDOW):
            with pytest.raises(HTTPException):
                await sessions.join("ZZZZZ9", ids.other)
        with pytest.raises(HTTPException) as limited:
            await sessions.join("ZZZZZ8", ids.other)
        assert limited.value.status_code == 429
        sessions._JOIN_MISSES.clear()

        async def refuse(user: Any, workshop_id: Any, **_k: Any) -> None:
            raise HTTPException(status_code=403, detail="not assigned")

        from app.services import workshop_access

        monkeypatch.setattr(workshop_access, "enforce_workshop_submission", refuse)
        with pytest.raises(HTTPException) as unassigned:
            await sessions.join(s["joinCode"], ids.other)
        assert unassigned.value.status_code == 403
        await client.disconnect()

    run(go())


@needs_db
def test_low_an_unexpected_answer_error_is_a_conflict_that_carries_the_stored_answer(monkeypatch) -> None:
    from app.questionnaire import answers, sessions
    from app.questionnaire.schemas import AnswersPut

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        item = {"artisanId": ids.artisans[0], "questionLineageId": ids.questions["D1"], "text": "Teak", "sessionId": s["id"]}
        await answers.put_answers(AnswersPut.model_validate({"items": [item]}), ids.lead)

        async def broken(*_a: Any, **_k: Any) -> dict:
            raise RuntimeError("connection reset")

        monkeypatch.setattr(answers, "_write_one", broken)
        out = await answers.put_answers(AnswersPut.model_validate({"items": [{**item, "text": "Sal", "baseVersion": 1}]}), ids.lead)
        assert out["results"][0]["status"] == "CONFLICT" and out["results"][0]["current"]["text"] == "Teak"
        await client.disconnect()

    run(go())


def test_low_the_checksum_filler_refuses_an_unnamed_host() -> None:
    from scripts import backfill_media_checksums as filler

    with pytest.raises(SystemExit):
        filler.main(["--database-url", "postgresql://u:p@prod.example/db", "--allow-host", "throwaway.invalid"])


@needs_db
def test_not_needed_sets_a_clip_aside_on_the_server_once_and_file_it_takes_named_subjects(monkeypatch) -> None:
    from app.api.routes import questionnaire_v2 as routes
    from app.questionnaire import inbox, recordings, sessions
    from app.questionnaire.schemas import FileMediaRequest

    async def clip(client: Any, ids: Any, name: str) -> str:
        media_id = f"{name}{ids.tag}"
        await client.execute_raw(
            'INSERT INTO "MediaFile" ("id", "originalFilename", "mediaType", "mimeType", "sizeBytes", "bucket", "objectKey", '
            '"linkedRecordType", "uploadedById", "updatedAt") VALUES ($1, \'clip.m4a\', \'AUDIO\', \'audio/mp4\', 5, \'b\', $2, '
            "'questionnaire', $3, now())",
            media_id, f"media/{ids.lead.id}/{uuid.uuid4().hex}/clip.m4a", ids.lead.id,
        )
        return media_id

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        aside = await clip(client, ids, "aside")
        with pytest.raises(HTTPException) as stranger:
            await recordings.not_needed(aside, ids.other, client=client)
        assert stranger.value.status_code == 403
        first = await routes.media_not_needed(aside, ids.lead)
        again = await recordings.not_needed(aside, ids.admin, client=client)
        assert first["notNeeded"] is True and again["by"] == ids.lead.id and again["at"] == first["at"], "idempotent: the first mark stands"
        assert aside not in [m["mediaId"] for m in (await inbox.inbox(ids.lead, client=client))["toFile"]]
        live = await client.query_raw('SELECT "removedAt" FROM "MediaFile" WHERE "id" = $1', aside)
        assert live[0]["removedAt"] is None, "set aside, never deleted"
        named = await clip(client, ids, "named")
        rec = await recordings.file_media(named, FileMediaRequest.model_validate({
            "sessionId": s["id"], "targets": [{"sectionId": ids.sections["D"]}],
            "subjects": [{"artisanId": ids.artisans[1], "role": "ANSWERED"}],
        }), ids.lead, client=client)
        assert [x["artisanId"] for x in rec["subjects"]] == [ids.artisans[1]]
        assert ids.artisans[1] in await sessions.participant_ids(client, s["id"]), "a named subject joins the session"
        await client.disconnect()

    run(go())
