from __future__ import annotations

import pytest
from fastapi import HTTPException
from qv2_fixtures import (
    connect,
    needs_db,
    no_outside_calls,
    patch_db,
    record_take,
    run,
    seed,
    session_create,
    t,
)

pytestmark = needs_db


def _put(*items):
    from app.questionnaire.schemas import AnswersPut

    return AnswersPut.model_validate({"items": list(items)})


async def _world(monkeypatch, **kw):
    client = await connect()
    patch_db(monkeypatch, client)
    no_outside_calls(monkeypatch)
    return client, await seed(client, **kw)


def _code(raised) -> str:
    return raised.value.detail["code"]


def test_a_session_with_only_a_guest_saves_and_the_guest_answers(monkeypatch) -> None:
    from app.questionnaire import answers, respondents, sessions

    async def go() -> None:
        client, ids = await _world(monkeypatch)
        try:
            s, created = await sessions.create_session(
                session_create(ids, [], respondents=[{"name": "Ravi, a shopper", "kind": "GUEST"}], source="APP"), ids.lead
            )
            assert created and s["participantCount"] == 0 and s["source"] == "APP"
            guest = s["respondents"][0]
            assert guest["name"] == "Ravi, a shopper" and guest["subjectKey"] == f"R:{guest['id']}"
            d1 = ids.questions["D1"]
            item = {"respondentId": guest["id"], "questionLineageId": d1, "text": "Cotton, from Sanganer", "sessionId": s["id"], "note": "asked twice"}
            first = await answers.put_answers(_put(item), ids.lead)
            assert first["results"][0]["status"] == "SAVED"
            again = await answers.put_answers(_put({**item, "text": "Silk"}), ids.lead)
            assert again["results"][0]["status"] == "CONFLICT", "create-only without baseVersion, one answer per lineage"
            rows = await client.query_raw('SELECT count(*) AS n FROM "QuestionnaireAnswer" WHERE "respondentId" = $1', guest["id"])
            assert int(rows[0]["n"]) == 1
            note = await client.query_raw(
                'SELECT rv."note" FROM "QuestionnaireAnswerRevision" rv JOIN "QuestionnaireAnswer" a ON a."id" = rv."answerId" WHERE a."respondentId" = $1',
                guest["id"],
            )
            assert note[0]["note"] == "asked twice"
            retracted = await respondents.patch(s["id"], guest["id"], {"name": "", "notes": None}, ids.lead)
            assert retracted["name"] == "Respondent"
            with pytest.raises(HTTPException) as held:
                await respondents.remove(s["id"], guest["id"], ids.lead)
            assert _code(held) == "RESPONDENT_HAS_ROWS"
            with pytest.raises(HTTPException) as stranger:
                await respondents.add(s["id"], [{"name": "X"}], ids.vol)
            assert stranger.value.status_code == 403
        finally:
            await client.disconnect()

    run(go())


def test_registering_a_guest_moves_their_rows_in_one_transaction(monkeypatch) -> None:
    from app.questionnaire import answers, respondents, sessions

    async def go() -> None:
        client, ids = await _world(monkeypatch)
        try:
            s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1], respondents=[{"name": "Guest"}]), ids.lead)
            guest = s["respondents"][0]["id"]
            d1, d2 = ids.questions["D1"], ids.questions["D2"]
            await answers.put_answers(_put(
                {"respondentId": guest, "questionLineageId": d1, "text": "Indigo", "sessionId": s["id"]},
                {"artisanId": ids.artisans[1], "questionLineageId": d1, "text": "Madder", "sessionId": s["id"]},
            ), ids.lead)
            other, _ = await sessions.create_session(session_create(ids, ids.artisans[1:2]), ids.lead)
            await answers.put_answers(_put({"artisanId": ids.artisans[1], "questionLineageId": d1, "text": "Madder", "sessionId": other["id"]}), ids.lead)
            with pytest.raises(HTTPException) as clash:
                await respondents.register(guest, ids.artisans[1], ids.lead)
            assert _code(clash) == "RESPONDENT_HAS_ROWS"
            still = await client.query_raw('SELECT count(*) AS n FROM "QuestionnaireAnswer" WHERE "respondentId" = $1', guest)
            assert int(still[0]["n"]) == 1
            await answers.put_answers(_put({"respondentId": guest, "questionLineageId": d2, "text": "Teak", "sessionId": s["id"]}), ids.lead)
            done = await respondents.register(guest, ids.artisans[2], ids.lead)
            assert done["artisanId"] == ids.artisans[2]
            moved = await client.query_raw(
                'SELECT count(*) AS n FROM "QuestionnaireAnswer" WHERE "artisanId" = $1 AND "respondentId" IS NULL', ids.artisans[2]
            )
            assert int(moved[0]["n"]) == 2
            place = await client.query_raw(
                'SELECT count(*) AS n FROM "QuestionnaireInterviewArtisan" WHERE "interviewId" = $1 AND "artisanId" = $2', s["id"], ids.artisans[2]
            )
            assert int(place[0]["n"]) == 1
            assert (await respondents.register(guest, ids.artisans[2], ids.lead))["artisanId"] == ids.artisans[2], "idempotent"
        finally:
            await client.disconnect()

    run(go())


def test_the_lock_refuses_others_per_item_and_the_guests_answers_too(monkeypatch) -> None:
    from app.questionnaire import answers, sessions

    async def go() -> None:
        client, ids = await _world(monkeypatch)
        try:
            s, _ = await sessions.create_session(session_create(ids, ids.artisans[:2], respondents=[{"name": "Guest"}]), ids.lead)
            a, b = ids.artisans[0], ids.artisans[1]
            guest = s["respondents"][0]["id"]
            d1, d2 = ids.questions["D1"], ids.questions["D2"]
            await sessions.add_researcher_route(s["id"], ids.other.id, "CONTRIBUTOR", ids.lead)
            await answers.put_answers(_put(
                {"artisanId": a, "questionLineageId": d1, "text": "Chisels", "sessionId": s["id"]},
                {"respondentId": guest, "questionLineageId": d1, "text": "Looms", "sessionId": s["id"]},
            ), ids.other)
            change = {"artisanId": a, "questionLineageId": d1, "text": "Files", "sessionId": s["id"], "baseVersion": 1}
            out = await answers.put_answers(_put(
                change, {"artisanId": b, "questionLineageId": d2, "text": "Teak", "sessionId": s["id"]},
                {**change, "text": "Chisels"},
                {"respondentId": guest, "questionLineageId": d1, "text": "Spindles", "sessionId": s["id"], "baseVersion": 1},
            ), ids.prof)
            statuses = [(r["status"], r.get("code")) for r in out["results"]]
            assert statuses == [("FORBIDDEN", "ANSWER_LOCKED"), ("SAVED", None), ("UNCHANGED", None), ("FORBIDDEN", "ANSWER_LOCKED")], statuses
            assert out["results"][0]["current"]["text"] == "Chisels"
            lead = await answers.put_answers(_put(change), ids.lead)
            assert lead["results"][0]["status"] == "SAVED", "the session lead may change it"
            admin = await answers.put_answers(_put({**change, "text": "Saws", "baseVersion": 2}), ids.admin)
            assert admin["results"][0]["status"] == "SAVED", "an admin may change it"
            history = await answers.answer_revisions(admin["results"][0]["answer"]["id"])
            assert [r["text"] for r in history["revisions"]] == ["Saws", "Files", "Chisels"]
            assert history["revisions"][0]["current"] and not history["revisions"][1]["current"]
        finally:
            await client.disconnect()

    run(go())


def test_a_session_with_recordings_is_soft_deleted_and_restored_by_a_content_admin(monkeypatch) -> None:
    from app.questionnaire import answers, coverage, sessions

    async def go() -> None:
        client, ids = await _world(monkeypatch)
        try:
            s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
            await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(0))
            await answers.put_answers(_put({"artisanId": ids.artisans[0], "questionLineageId": ids.questions["B1"], "text": "Yes", "sessionId": s["id"]}), ids.lead)
            before = await coverage.grid(ids.q, artisan_ids=ids.artisans[:1], client=client)
            for who in (ids.lead, ids.prof):
                with pytest.raises(HTTPException) as refused:
                    await sessions.delete_session(s["id"], who)
                assert refused.value.status_code == 403
            await sessions.delete_session(s["id"], ids.admin)
            listed = await sessions.list_sessions(client=client, questionnaireId=ids.q)
            assert s["id"] not in {x["id"] for x in listed["items"]}
            deleted = await sessions.list_sessions(client=client, questionnaireId=ids.q, deleted=True)
            assert s["id"] in {x["id"] for x in deleted["items"]}
            with pytest.raises(HTTPException) as gone:
                await sessions.session_payload(client, s["id"])
            assert _code(gone) == "SESSION_UNKNOWN"
            hidden = await coverage.grid(ids.q, artisan_ids=ids.artisans[:1], client=client)
            assert all(c["state"] == "NOT_RECORDED" for sec in hidden["sections"] for c in sec["cells"]), "its takes and answers are hidden"
            assert await answers.answers_for(client, session_id=s["id"]) == []
            with pytest.raises(HTTPException):
                await sessions.restore_session(s["id"], ids.lead)
            restored = await sessions.restore_session(s["id"], ids.admin)
            assert restored["id"] == s["id"] and restored["deletedAt"] is None
            after = await coverage.grid(ids.q, artisan_ids=ids.artisans[:1], client=client)
            assert after == before, "restore brings everything back"
        finally:
            await client.disconnect()

    run(go())


def test_finish_counts_required_questions_and_never_blocks(monkeypatch) -> None:
    from app.questionnaire import answers, sessions

    async def go() -> None:
        client, ids = await _world(monkeypatch, sections={"B": 3})
        try:
            await client.execute_raw('UPDATE "QuestionnaireQuestion" SET "isRequired" = true WHERE "questionnaireId" = $1', ids.q)
            s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1], respondents=[{"name": "Guest"}]), ids.lead)
            guest = s["respondents"][0]["id"]
            await answers.put_answers(_put(
                {"artisanId": ids.artisans[0], "questionLineageId": ids.questions["B1"], "text": "x", "sessionId": s["id"]},
                {"respondentId": guest, "questionLineageId": ids.questions["B2"], "text": "y", "sessionId": s["id"]},
            ), ids.lead)
            await record_take(client, ids, s["id"], ids.lead, targets=[{"questionLineageId": ids.questions["B3"]}], at=t(0))
            done = await sessions.finish(s["id"], ids.lead)
            assert done["state"] == "CLOSED", "never blocks"
            assert done["requiredUnanswered"]["bySubject"] == {f"A:{ids.artisans[0]}": 1, f"R:{guest}": 2}
            assert done["requiredUnanswered"]["count"] == 3
        finally:
            await client.disconnect()

    run(go())
