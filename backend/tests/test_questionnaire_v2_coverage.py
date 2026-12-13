from __future__ import annotations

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


def _check(ids, artisans, targets, session_id=None, sha=None):
    from app.questionnaire.schemas import CoverageCheckRequest

    return CoverageCheckRequest.model_validate(
        {"questionnaireId": ids.q, "artisanIds": artisans, "targets": targets, "sessionId": session_id, "contentSha256": sha}
    )


def test_remove_then_restore_leaves_the_view_identical_and_removed_media_is_invisible(monkeypatch) -> None:
    from app.questionnaire import coverage, recordings, sessions
    from app.questionnaire.live import live_media_where

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        take = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["B"]}], at=t(0))
        before = await coverage.take_rows(client, ids.q)
        await recordings.remove(take["id"], ids.admin, client=client)
        assert await coverage.take_rows(client, ids.q) == []
        assert await client.mediafile.count(where=live_media_where({"id": take["mediaFileId"]}, always=True)) == 0
        await recordings.restore(take["id"], ids.admin, client=client)
        after = await coverage.take_rows(client, ids.q)
        strip = lambda rows: [{k: v for k, v in r.items() if k != "changeSeq"} for r in rows]  # noqa: E731
        assert strip(after) == strip(before)
        await client.disconnect()

    run(go())


def test_a_reword_keeps_the_lineage_and_a_reorder_moves_no_code(monkeypatch) -> None:
    from app.questionnaire import coverage, sessions

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        ids = await seed(client)
        s, _ = await sessions.create_session(session_create(ids, ids.artisans[:1]), ids.lead)
        d3 = ids.questions["D3"]
        take = await record_take(client, ids, s["id"], ids.lead, targets=[{"questionLineageId": d3}], at=t(0))
        assert take["targets"][0]["displayCode"] == "D3" and take["targets"][0]["askedQuestionId"] == d3
        new_id = f"qD3b{ids.tag}"
        await client.execute_raw(
            'INSERT INTO "QuestionnaireQuestion" ("id", "questionnaireId", "sectionCode", "sectionTitle", "prompt", "sortOrder", "sectionId", "updatedAt") '
            "VALUES ($1, $2, 'D', 'Section D', 'Which tools do you use the most?', 3, $3, now())", new_id, ids.q, ids.sections["D"],
        )
        await client.execute_raw('UPDATE "QuestionnaireQuestion" SET "retiredAt" = now(), "isActive" = false, "supersededById" = $2 WHERE "id" = $1', d3, new_id)
        row = await client.query_raw('SELECT "lineageId", "displayCode" FROM "QuestionnaireQuestion" WHERE "id" = $1', new_id)
        assert row[0]["lineageId"] == d3 and row[0]["displayCode"] == "D3"
        await client.execute_raw('UPDATE "QuestionnaireQuestion" SET "sortOrder" = 9 WHERE "id" = $1', ids.questions["D1"])
        codes = await client.query_raw('SELECT "id", "displayCode" FROM "QuestionnaireQuestion" WHERE "questionnaireId" = $1', ids.q)
        assert {r["id"]: r["displayCode"] for r in codes}[ids.questions["D1"]] == "D1"
        check = await coverage.check(_check_req(ids, d3), ids.lead)
        assert check["targets"][0]["perArtisan"][0]["state"] == "RECORDED"
        assert check["targets"][0]["label"].startswith("D3 Which tools")
        await client.disconnect()

    def _check_req(ids, lineage):
        return _check(ids, ids.artisans[:1], [{"questionLineageId": lineage}])

    run(go())


def test_a_grid_cell_counts_answered_questions_and_a_section_take_answers_them_all(monkeypatch) -> None:
    from app.questionnaire import answers, coverage, sessions
    from app.questionnaire.schemas import AnswersPut

    async def go() -> None:
        client = await connect()
        patch_db(monkeypatch, client)
        no_outside_calls(monkeypatch)
        try:
            ids = await seed(client)
            a, b = ids.artisans[0], ids.artisans[1]
            s, _ = await sessions.create_session(session_create(ids, [a, b]), ids.lead)
            await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(0),
                              subjects=[{"artisanId": a, "role": "ANSWERED"}])
            await record_take(client, ids, s["id"], ids.lead, targets=[{"questionLineageId": ids.questions["F2"]}], at=t(1),
                              subjects=[{"artisanId": b, "role": "ANSWERED"}])
            def typed(artisan, code):
                return {"artisanId": artisan, "questionLineageId": ids.questions[code], "text": "Teak", "sessionId": s["id"]}

            await answers.put_answers(AnswersPut.model_validate({"items": [typed(a, "D1"), typed(b, "F2"), typed(b, "F3")]}), ids.lead)
            grid = await coverage.grid(ids.q, artisan_ids=[a, b], client=client)
            cell = {(c["artisanId"], sec["code"]): c for sec in grid["sections"] for c in sec["cells"]}
            assert (cell[(a, "D")]["answeredQuestions"], cell[(a, "D")]["inSectionTake"], cell[(a, "D")]["covered"]) == (4, True, 1)
            assert (cell[(b, "D")]["answeredQuestions"], cell[(b, "D")]["inSectionTake"]) == (0, False)
            assert (cell[(b, "F")]["answeredQuestions"], cell[(b, "F")]["covered"], cell[(b, "F")]["state"]) == (2, 2, "PARTIAL")
            assert cell[(a, "F")]["answeredQuestions"] == 0 and cell[(a, "B")]["answeredQuestions"] == 0
        finally:
            await client.disconnect()

    run(go())
