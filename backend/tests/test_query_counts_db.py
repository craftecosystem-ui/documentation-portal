from __future__ import annotations

from types import SimpleNamespace
from typing import Any

from query_counter import counting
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


def _put(*items: Any) -> Any:
    from app.questionnaire.schemas import AnswersPut

    return AnswersPut.model_validate({"items": list(items)})


async def _world(monkeypatch: Any, **seed_args: Any) -> tuple[Any, SimpleNamespace]:
    client = await connect()
    patch_db(monkeypatch, client)
    no_outside_calls(monkeypatch)
    return client, await seed(client, **seed_args)


def test_a_stale_batch_read_never_misreports_unchanged_or_conflict(monkeypatch) -> None:
    from app.questionnaire import answers, sessions

    async def go() -> None:
        client, ids = await _world(monkeypatch, artisans=1, sections={"F": 3})
        try:
            s, _ = await sessions.create_session(session_create(ids, ids.artisans), ids.lead)

            def item(code: str, text: str, base: int | None) -> dict[str, Any]:
                return {"artisanId": ids.artisans[0], "questionLineageId": ids.questions[code], "text": text,
                        "sessionId": s["id"], "baseVersion": base}

            first = await answers.put_answers(_put(item("F1", "x", None), item("F2", "x", None)), ids.lead)
            assert [r["status"] for r in first["results"]] == ["SAVED", "SAVED"]
            later = _put(item("F1", "z", 2), item("F2", "x", 1))
            stale = await answers._prefetch(list(later.items), client)
            other = await answers.put_answers(_put(item("F1", "y", 1), item("F2", "y", 1)), ids.lead)
            assert [r["answer"]["version"] for r in other["results"]] == [2, 2]

            async def frozen(_items: Any, _client: Any) -> Any:
                return stale

            monkeypatch.setattr(answers, "_prefetch", frozen)
            out = (await answers.put_answers(later, ids.lead))["results"]
            assert out[0]["status"] == "SAVED" and out[0]["answer"]["version"] == 3, out[0]
            assert out[1]["status"] == "CONFLICT", out[1]
            assert (out[1]["current"]["version"], out[1]["current"]["text"]) == (2, "y"), out[1]
        finally:
            await client.disconnect()

    run(go())


def test_batched_consent_verdicts_match_asking_one_recording_at_a_time(monkeypatch) -> None:
    from app.questionnaire import sessions
    from app.services import consent_gate

    async def go() -> None:
        client, ids = await _world(monkeypatch, artisans=3)
        try:
            s, _ = await sessions.create_session(session_create(ids, ids.artisans), ids.lead)
            with_subjects = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["B"]}], at=t(0),
                                              subjects=[{"artisanId": ids.artisans[0], "role": "ANSWERED"},
                                                        {"artisanId": ids.artisans[1], "role": "PRESENT"}])
            no_subjects = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["D"]}], at=t(0.1))
            granted = await record_take(client, ids, s["id"], ids.lead, targets=[{"sectionId": ids.sections["F"]}], at=t(0.2),
                                        subjects=[{"artisanId": ids.artisans[2], "role": "ANSWERED"}])
            await consent_gate.record_artisan_consent(ids.artisans[1], state="REFUSED", basis="VERBAL_RECORDED",
                                                      actor_id=ids.lead.id, client=client)
            await consent_gate.record_recording_consent(granted["mediaFileId"], state="GRANTED", actor_id=ids.lead.id, client=client)
            record = {"craftName": "Block printing", "place": "Bagru", "createdById": ids.lead.id}
            refused_product = await client.productdocumentation.create(data={
                "productName": f"Stole {ids.tag}", "artisanName": "Refused", "artisanId": ids.artisans[1], **record,
            })
            allowed_product = await client.productdocumentation.create(data={
                "productName": f"Runner {ids.tag}", "artisanName": "Allowed", "artisanId": ids.artisans[2], **record,
            })
            refused_tool = await client.tooldocumentation.create(data={
                "toolkitName": f"Block {ids.tag}", "artisanName": "Refused", **record,
            })
            await client.toolartisan.create(data={"toolId": refused_tool.id, "artisanId": ids.artisans[1]})
            await client.toolartisan.create(data={"toolId": refused_tool.id, "artisanId": ids.artisans[2]})
            allowed_tool = await client.tooldocumentation.create(data={
                "toolkitName": f"Brush {ids.tag}", "artisanName": "Allowed", **record,
            })
            await client.toolartisan.create(data={"toolId": allowed_tool.id, "artisanId": ids.artisans[2]})
            links = (
                {"artisan": ids.artisans[1]}, {"artisan": ids.artisans[2]}, {"questionnaireInterview": s["id"]},
                {"product": refused_product.id}, {"product": allowed_product.id},
                {"tool": refused_tool.id}, {"tool": allowed_tool.id},
            )
            loose = []
            for n, link in enumerate(links):
                data: dict[str, Any] = {
                    "originalFilename": f"loose{n}.m4a", "mediaType": "AUDIO", "mimeType": "audio/mp4", "sizeBytes": 1,
                    "bucket": "b", "objectKey": f"loose/{ids.tag}/{n}", "url": "u", "uploadedBy": {"connect": {"id": ids.lead.id}},
                }
                ((relation, target),) = link.items()
                data[relation] = {"connect": {"id": target}}
                loose.append((await client.mediafile.create(data=data)).id)
            media = [with_subjects["mediaFileId"], no_subjects["mediaFileId"], granted["mediaFileId"], *loose, "no-such-media"]
            one_by_one = {m: await consent_gate.verdict_detail(m, client=client) for m in media}
            with counting(client) as seen:
                batched = await consent_gate.verdict_details(media, client=client)
            assert batched == one_by_one
            assert one_by_one[with_subjects["mediaFileId"]]["verdict"] == consent_gate.REFUSED
            assert one_by_one[granted["mediaFileId"]]["verdict"] == consent_gate.ALLOW
            by_link = dict(zip(("a1", "a2", "interview", "product_refused", "product_allowed", "tool_refused", "tool_allowed"), loose))
            assert one_by_one[by_link["product_refused"]]["verdict"] == consent_gate.REFUSED
            assert one_by_one[by_link["tool_refused"]]["verdict"] == consent_gate.REFUSED
            assert one_by_one[by_link["product_allowed"]]["verdict"] == consent_gate.ALLOW
            assert one_by_one[by_link["tool_allowed"]]["verdict"] == consent_gate.ALLOW
            assert seen.count <= 4
        finally:
            await client.disconnect()

    run(go())
