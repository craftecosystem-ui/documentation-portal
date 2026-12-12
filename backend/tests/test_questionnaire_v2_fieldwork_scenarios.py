from __future__ import annotations

import csv
import io
import json
import uuid
from datetime import UTC, datetime
from typing import Any

import httpx
import pytest
from qv2_fixtures import connect, needs_db, no_outside_calls, patch_db, run, seed, settings_v2, user

pytestmark = needs_db

SIX = {"A": 2, "B": 2, "C": 2, "D": 2, "E": 2, "F": 2}
DAY1, DAY2, DAY3, DAY4 = "2026-06-20", "2026-06-21", "2026-06-22", "2026-06-23"
_CURRENT: dict[str, Any] = {}


def _app() -> Any:
    from fastapi import FastAPI

    from app.api import router as api_router_module
    from app.core import deps

    app = FastAPI()
    app.include_router(api_router_module.api_router)
    app.dependency_overrides[deps.get_current_user] = lambda: _CURRENT["user"]
    return app


class Api:
    def __init__(self, http: httpx.AsyncClient) -> None:
        self.http = http

    async def call(self, who: Any, method: str, path: str, **kw: Any) -> httpx.Response:
        _CURRENT["user"] = who
        return await self.http.request(method, path, **kw)

    async def ok(self, who: Any, method: str, path: str, *, expect: tuple[int, ...] = (200, 201), **kw: Any) -> Any:
        response = await self.call(who, method, path, **kw)
        assert response.status_code in expect, (method, path, response.status_code, response.text)
        return response.json() if response.content else None


def _scenario(monkeypatch: pytest.MonkeyPatch, body: Any, **seed_kw: Any) -> None:
    async def main() -> None:
        client = await connect()
        try:
            patch_db(monkeypatch, client)
            no_outside_calls(monkeypatch)
            settings_v2(monkeypatch, True)
            ids = await seed(client, **seed_kw)
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=_app()), base_url="http://fieldwork.test") as http:
                await body(Api(http), client, ids)
        finally:
            await client.execute_raw(
                'UPDATE "AppSetting" SET "transcriptionPaused" = true WHERE "id" = \'singleton\''
            )
            await client.disconnect()

    run(main())


async def _researcher(client: Any, ids: Any, key: str = "third", name: str = "Nandini") -> Any:
    uid = f"u{key}{ids.tag}"
    await client.execute_raw(
        'INSERT INTO "User" ("id", "email", "name", "role", "updatedAt") VALUES ($1, $2, $3, \'RESEARCHER\'::"UserRole", now())',
        uid, f"{uid}@example.test", name,
    )
    return user("RESEARCHER", uid, name)


def _sec(ids: Any, code: str) -> dict[str, str]:
    return {"sectionId": ids.sections[code]}


def _q(ids: Any, code: str) -> dict[str, str]:
    return {"questionLineageId": ids.questions[code]}


def _at(day: str, hour: int, minute: int = 0) -> datetime:
    y, m, d = (int(x) for x in day.split("-"))
    return datetime(y, m, d, hour, minute, tzinfo=UTC)


def _answered(*artisans: str, reason: str | None = None) -> list[dict[str, Any]]:
    return [{"artisanId": a, "role": "ANSWERED", **({"repeatReason": reason} if reason else {})} for a in artisans]


async def _start(api: Api, who: Any, ids: Any, artisans: list[str], *, day: str, purpose: str = "FIRST_SITTING") -> dict[str, Any]:
    body = {
        "clientKey": f"c-{uuid.uuid4().hex[:12]}", "questionnaireId": ids.q, "workshopId": ids.workshop, "sessionDate": day,
        "startedAt": f"{day}T05:00:00Z", "purpose": purpose, "participants": [{"artisanId": a} for a in artisans],
    }
    return await api.ok(who, "POST", "/api/questionnaire/sessions", json=body, expect=(201,))


async def _take(api: Api, who: Any, session_id: str, *, targets: list[dict], at: datetime, subjects: list[dict] | None = None,
                acked: list[str] | tuple[str, ...] = (), **recording: Any) -> dict[str, Any]:
    clip = f"k-{uuid.uuid4().hex[:12]}"
    signed = await api.ok(who, "POST", "/api/media/presign", json={
        "linkedRecordType": "questionnaire_session", "sessionId": session_id, "clientClipKey": clip, "sizeBytes": 3_400_000,
        "contentType": "audio/mp4", "extension": "m4a", "targets": targets,
        "subjectArtisanIds": [s["artisanId"] for s in (subjects or []) if s.get("artisanId") and s.get("role", "ANSWERED") == "ANSWERED"],
        "deviceCapturedAt": at.isoformat(), "clockOffsetMs": 0,
    })
    assert signed["closed"] is False and signed["url"]
    return await api.ok(who, "POST", "/api/media/complete", expect=(201,), json={
        "objectKey": signed["objectKey"], "clientClipKey": clip, "linkedRecordType": "questionnaire_session",
        "linkedRecordId": session_id,
        "recording": {
            "targets": targets, "subjects": subjects or [], "deviceCapturedAt": at.isoformat(), "clockOffsetMs": 0,
            "capturedAtSource": "DEVICE", "durationMs": 600_000, "ackedRecordingIds": list(acked), **recording,
        },
    })


async def _record(api: Api, who: Any, ids: Any, artisan: str) -> dict[str, Any]:
    out = await api.ok(who, "GET", f"/api/artisans/{artisan}/record", params={"questionnaireId": ids.q})
    assert out["artisanId"] == artisan and len(out["instruments"]) == 1, out
    return out["instruments"][0]


def _covered(inst: dict[str, Any]) -> tuple[int, int, list[str]]:
    s = inst["summary"]
    return s["sectionsCovered"], s["sectionsTotal"], s["open"]


def _doc_entry(inst: dict[str, Any], ids: Any, code: str) -> dict[str, Any]:
    display = ids.codes[ids.questions[code]]
    for section in inst["document"]:
        for q in section["questions"]:
            if q["displayCode"] == display:
                return q
    raise AssertionError(f"{code} ({display}) is not in the by-question document")


async def _grid(api: Api, who: Any, ids: Any, **params: Any) -> dict[str, dict[str, dict[str, Any]]]:
    out = await api.ok(who, "GET", "/api/questionnaire/coverage", params={"questionnaireId": ids.q, **params})
    return {s["code"]: {c["artisanId"]: c for c in s["cells"]} for s in out["sections"]}


def _position(recording: dict[str, Any], artisan: str) -> int | None:
    return next(s["position"] for s in recording["subjects"] if s["artisanId"] == artisan)


def _subject(recording: dict[str, Any], artisan: str) -> dict[str, Any]:
    return next(s for s in recording["subjects"] if s["artisanId"] == artisan)


def _change(item: dict[str, Any]) -> dict[str, Any]:
    change = item.get("change") or {}
    return json.loads(change) if isinstance(change, str) else change


def test_three_researchers_share_one_group_session_and_each_records_different_sections(monkeypatch) -> None:
    async def go(api: Api, client: Any, ids: Any) -> None:
        third = await _researcher(client, ids)
        five = ids.artisans[:5]
        s = await _start(api, ids.lead, ids, five, day=DAY1)
        offered = await api.ok(ids.other, "GET", "/api/questionnaire/sessions/open-match", params={
            "questionnaireId": ids.q, "workshopId": ids.workshop, "artisanIds": ",".join(five[1:3]), "date": DAY1,
        })
        assert [m["id"] for m in offered["items"]] == [s["id"]]
        assert offered["items"][0]["researcher"]["id"] == ids.lead.id
        assert (await api.ok(ids.other, "POST", "/api/questionnaire/sessions/join", json={"joinCode": s["joinCode"]}))["id"] == s["id"]
        joined = await api.ok(third, "POST", "/api/questionnaire/sessions/join-by-key", json={"clientKey": s["clientKey"]})
        assert joined["id"] == s["id"]
        assert {r["userId"]: r["role"] for r in joined["researchers"]} == {
            ids.lead.id: "LEAD", ids.other.id: "CONTRIBUTOR", third.id: "CONTRIBUTOR"}

        a = await _take(api, ids.lead, s["id"], targets=[_sec(ids, "A")], at=_at(DAY1, 10, 0))
        b = await _take(api, ids.other, s["id"], targets=[_sec(ids, "B")], at=_at(DAY1, 10, 30))
        c = await _take(api, third, s["id"], targets=[_sec(ids, "C")], at=_at(DAY1, 11, 0),
                        subjects=_answered(*five[:4]) + [{"artisanId": five[4], "role": "PRESENT"}])
        for take in (a, b):
            assert take["filing"] == "FILED" and take["rosterCount"] == 5
            assert sorted(x["artisanId"] for x in take["subjects"] if x["role"] == "ANSWERED") == sorted(five)
        for take in (a, b, c):
            assert all(x["flag"] is None and x["repeatReason"] is None for x in take["subjects"]), take["subjects"]
        assert c["filing"] == "FILED" and _subject(c, five[4])["role"] == "PRESENT"
        assert _position(c, five[4]) is None, "PRESENT gains no take"

        for i, artisan in enumerate(five):
            inst = await _record(api, ids.lead, ids, artisan)
            answered_c = i < 4
            assert _covered(inst) == ((3, 6, ["D", "E", "F"]) if answered_c else (2, 6, ["C", "D", "E", "F"])), artisan
            assert inst["summary"]["sessions"] == 1 and inst["summary"]["repeats"] == 0
            [entry] = inst["sessions"]
            sitting = entry["session"]
            assert sitting["id"] == s["id"] and sitting["mode"] == "GROUP" and sitting["participantCount"] == 5
            assert sorted(r["name"] for r in sitting["researchers"]) == ["Lead", "Nandini", "Other"]
            assert [r["id"] for r in entry["recordings"]] == [a["id"], b["id"], c["id"]] and entry["uncertain"] == []
            assert [r["recordedBy"]["name"] for r in entry["recordings"]] == ["Lead", "Other", "Nandini"]
            assert [r["targets"][0]["label"] for r in entry["recordings"]] == ["Section A", "Section B", "Section C"]
            assert _subject(entry["recordings"][2], artisan)["role"] == ("ANSWERED" if answered_c else "PRESENT")

        grid = await _grid(api, ids.lead, ids, workshopId=ids.workshop)
        assert all(set(cells) == set(five) for cells in grid.values())
        for code in "AB":
            assert all(cell["state"] == "RECORDED" and cell["takes"] == 1 for cell in grid[code].values()), code
        assert [grid["C"][x]["state"] for x in five] == ["RECORDED"] * 4 + ["NOT_RECORDED"]
        for code in "DEF":
            assert all(cell["state"] == "NOT_RECORDED" for cell in grid[code].values()), code
        session = await api.ok(ids.lead, "GET", f"/api/questionnaire/sessions/{s['id']}")
        assert session["counts"] == {"sections": 3, "takes": 3, "needsDecision": 0, "answeredQuestions": 6, "totalQuestions": 12}

        exported = await api.call(ids.admin, "GET", f"/api/artisans/{five[4]}/record.csv", params={"questionnaireId": ids.q})
        assert exported.status_code == 200 and ".csv" in exported.headers["content-disposition"]
        rows = list(csv.reader(io.StringIO(exported.text)))
        assert rows[0][:3] == ["Questionnaire", "Section", "Question"] and len(rows) == 1 + 12

    _scenario(monkeypatch, go, sections=SIX, artisans=5)


def test_three_researchers_each_start_their_own_session_the_same_day_and_nothing_is_counted_twice(monkeypatch) -> None:
    async def go(api: Api, client: Any, ids: Any) -> None:
        third = await _researcher(client, ids)
        five = ids.artisans[:5]
        s1 = await _start(api, ids.lead, ids, five, day=DAY1)
        params = {"questionnaireId": ids.q, "workshopId": ids.workshop, "artisanIds": ",".join(five), "date": DAY1}
        offered = await api.ok(ids.other, "GET", "/api/questionnaire/sessions/open-match", params=params)
        assert [m["id"] for m in offered["items"]] == [s1["id"]]
        s2 = await _start(api, ids.other, ids, five, day=DAY1)
        offered = await api.ok(third, "GET", "/api/questionnaire/sessions/open-match", params=params)
        assert {m["id"] for m in offered["items"]} == {s1["id"], s2["id"]}
        s3 = await _start(api, third, ids, five, day=DAY1)
        assert len({s1["id"], s2["id"], s3["id"]}) == 3

        a = await _take(api, ids.lead, s1["id"], targets=[_sec(ids, "A")], at=_at(DAY1, 10, 0))
        b = await _take(api, ids.other, s2["id"], targets=[_sec(ids, "B")], at=_at(DAY1, 10, 20))
        c = await _take(api, third, s3["id"], targets=[_sec(ids, "C")], at=_at(DAY1, 10, 40))
        for take in (a, b, c):
            assert take["filing"] == "FILED" and take["decisionKind"] is None
            assert all(x["flag"] is None and x["repeatReason"] is None and x["position"] == 1 for x in take["subjects"])

        for artisan in five:
            inst = await _record(api, ids.lead, ids, artisan)
            assert _covered(inst) == (3, 6, ["D", "E", "F"])
            assert inst["summary"]["sessions"] == 3 and inst["summary"]["repeats"] == 0
            assert [e["session"]["id"] for e in inst["sessions"]] == [s3["id"], s2["id"], s1["id"]]
            assert [[r["id"] for r in e["recordings"]] for e in inst["sessions"]] == [[c["id"]], [b["id"]], [a["id"]]]
            assert [[r["name"] for r in e["session"]["researchers"]] for e in inst["sessions"]] == [["Nandini"], ["Other"], ["Lead"]]

        grid = await _grid(api, ids.lead, ids, workshopId=ids.workshop)
        for code in "ABC":
            assert all(cell["state"] == "RECORDED" and cell["takes"] == 1 for cell in grid[code].values()), code
        listed = await api.ok(ids.lead, "GET", "/api/questionnaire/sessions", params={"workshopId": ids.workshop})
        assert {s["id"] for s in listed["items"]} == {s1["id"], s2["id"], s3["id"]}
        assert all(s["counts"] == {"sections": 1, "takes": 1, "needsDecision": 0, "answeredQuestions": 2, "totalQuestions": 12}
                   for s in listed["items"])

    _scenario(monkeypatch, go, sections=SIX, artisans=5)


def test_two_researchers_recording_the_same_section_at_once_wait_for_a_decision(monkeypatch) -> None:
    async def go(api: Api, client: Any, ids: Any) -> None:
        a0, a1, a2 = ids.artisans[:3]
        s = await _start(api, ids.lead, ids, [a0, a1, a2], day=DAY1)
        await api.ok(ids.other, "POST", "/api/questionnaire/sessions/join", json={"joinCode": s["joinCode"]})

        async def pair(code: str, hour: int) -> tuple[dict, dict]:
            first = await _take(api, ids.lead, s["id"], targets=[_sec(ids, code)], at=_at(DAY1, hour, 0))
            second = await _take(api, ids.other, s["id"], targets=[_sec(ids, code)], at=_at(DAY1, hour, 20))
            assert first["filing"] == "FILED"
            assert second["filing"] == "NEEDS_DECISION" and second["decisionKind"] == "CONCURRENT"
            assert {x["flag"] for x in second["subjects"]} == {"CONCURRENT"}
            return first, second

        d_lead, d_other = await pair("D", 9)
        e_lead, e_other = await pair("E", 11)
        f_lead, f_other = await pair("F", 13)

        for who in (ids.other, ids.lead):
            rows = {r["recordingId"]: r for r in (await api.ok(who, "GET", "/api/questionnaire/inbox"))["needsDecision"]}
            for mine, theirs in ((d_other, d_lead), (e_other, e_lead), (f_other, f_lead)):
                assert rows[mine["id"]]["decisionKind"] == "CONCURRENT"
                assert rows[mine["id"]]["otherRecordingId"] == theirs["id"]
        grid = await _grid(api, ids.lead, ids, artisanIds=",".join([a0, a1, a2]))
        assert grid["D"][a0]["state"] == "RECORDED" and grid["D"][a0]["needsDecision"] is True and grid["D"][a0]["takes"] == 1
        assert (await api.ok(ids.lead, "GET", f"/api/questionnaire/sessions/{s['id']}"))["counts"]["needsDecision"] == 3

        kept = await api.ok(ids.other, "POST", f"/api/questionnaire/recordings/{d_other['id']}/decide",
                            json={"action": "KEEP_BOTH", "otherRecordingId": d_lead["id"]})
        assert kept["filing"] == "FILED" and kept["decisionKind"] is None and _position(kept, a0) == 2

        for who in (ids.other, ids.lead):
            refused = await api.call(who, "POST", f"/api/questionnaire/recordings/{e_other['id']}/decide",
                                     json={"action": "KEEP_THIS", "otherRecordingId": e_lead["id"]})
            assert refused.status_code == 403, refused.text
        one = await api.ok(ids.admin, "POST", f"/api/questionnaire/recordings/{e_other['id']}/decide",
                           json={"action": "KEEP_THIS", "otherRecordingId": e_lead["id"]})
        assert one["filing"] == "FILED" and _position(one, a0) == 1
        removed = await api.ok(ids.lead, "GET", "/api/questionnaire/recordings/removed", params={"sessionId": s["id"]})
        assert [r["id"] for r in removed["items"]] == [e_lead["id"]]

        part2 = await api.ok(ids.other, "POST", f"/api/questionnaire/recordings/{f_other['id']}/decide",
                             json={"action": "CONTINUATION", "otherRecordingId": f_lead["id"]})
        assert part2["filing"] == "FILED" and part2["continuationOfId"] == f_lead["id"] and _position(part2, a0) == 1

        grid = await _grid(api, ids.lead, ids, artisanIds=",".join([a0, a1, a2]))
        assert [(grid[c][a0]["takes"], grid[c][a0]["needsDecision"]) for c in "DEF"] == [(2, False), (1, False), (2, False)]
        assert (await api.ok(ids.other, "GET", "/api/questionnaire/inbox"))["needsDecision"] == []
        inst = await _record(api, ids.lead, ids, a0)
        assert inst["summary"]["repeats"] == 1, "D's second take only: Keep one removed one, Part 2 is no repeat"

        mine = await _start(api, ids.lead, ids, [a0, a1], day=DAY2)
        theirs = await _start(api, ids.other, ids, [a1, a2], day=DAY2)
        b_lead = await _take(api, ids.lead, mine["id"], targets=[_sec(ids, "B")], at=_at(DAY2, 9))
        b_other = await _take(api, ids.other, theirs["id"], targets=[_sec(ids, "B")], at=_at(DAY2, 9, 30))
        assert b_other["filing"] == "NEEDS_DECISION" and b_other["decisionKind"] == "CONCURRENT"
        assert _subject(b_other, a1)["flag"] == "CONCURRENT" and _subject(b_other, a2)["flag"] is None
        rows = {r["recordingId"]: r for r in (await api.ok(ids.other, "GET", "/api/questionnaire/inbox"))["needsDecision"]}
        assert rows[b_other["id"]]["otherRecordingId"] == b_lead["id"], "Keep one needs to know which take it is choosing against"
        decided = await api.ok(ids.prof, "POST", f"/api/questionnaire/recordings/{b_other['id']}/decide",
                               json={"action": "KEEP_BOTH", "otherRecordingId": b_lead["id"]})
        assert decided["filing"] == "FILED"
        assert [_position(b_lead, a1), _position(decided, a1)] == [1, 2]

    _scenario(monkeypatch, go, sections={"B": 2, "D": 2, "E": 2, "F": 2}, artisans=3)


def test_an_offline_take_that_arrives_days_late_is_placed_by_its_capture_time(monkeypatch) -> None:
    async def go(api: Api, client: Any, ids: Any) -> None:
        a0, a1 = ids.artisans[:2]
        early = await _start(api, ids.lead, ids, [a0], day=DAY1)
        later = await _start(api, ids.other, ids, [a0], day=DAY3)
        o1 = await _take(api, ids.other, later["id"], targets=[_q(ids, "D1")], at=_at(DAY3, 10))
        assert _doc_entry(await _record(api, ids.lead, ids, a0), ids, "D1")["primaryRecordingId"] == o1["id"]

        late = await _take(api, ids.lead, early["id"], targets=[_q(ids, "D1")], at=_at(DAY1, 10))
        assert late["filing"] == "FILED" and late["decisionKind"] is None
        assert _subject(late, a0)["flag"] == "LATE_ARRIVAL"
        assert late["capturedAt"].startswith(DAY1) and late["capturedAtSource"] == "DEVICE"

        inst = await _record(api, ids.lead, ids, a0)
        assert [e["session"]["id"] for e in inst["sessions"]] == [later["id"], early["id"]]
        positions = {r["id"]: _position(r, a0) for e in inst["sessions"] for r in e["recordings"]}
        assert positions == {late["id"]: 1, o1["id"]: 2}
        entry = _doc_entry(inst, ids, "D1")
        assert entry["primaryRecordingId"] == late["id"] and entry["otherRecordingIds"] == [o1["id"]]

        for who in (ids.lead, ids.other):
            inbox = await api.ok(who, "GET", "/api/questionnaire/inbox")
            assert all(r["recordingId"] != late["id"] for r in inbox["needsDecision"])
            notes = [_change(i) for i in inbox["primaryChanged"] if _change(i).get("artisanId") == a0]
            assert [(n["from"], n["to"]) for n in notes] == [(o1["id"], late["id"])], (who.id, inbox["primaryChanged"])

        first = await _start(api, ids.lead, ids, [a1], day=DAY1)
        kept = await _take(api, ids.lead, first["id"], targets=[_q(ids, "D1")], at=_at(DAY1, 11))
        second = await _start(api, ids.other, ids, [a1], day=DAY3)
        trailing = await _take(api, ids.other, second["id"], targets=[_q(ids, "D1")], at=_at(DAY3, 11))
        assert trailing["filing"] == "FILED" and _subject(trailing, a1)["flag"] == "LATE_ARRIVAL"
        assert _doc_entry(await _record(api, ids.lead, ids, a1), ids, "D1")["primaryRecordingId"] == kept["id"]
        for who in (ids.lead, ids.other):
            inbox = await api.ok(who, "GET", "/api/questionnaire/inbox")
            assert not [i for i in inbox["primaryChanged"] if _change(i).get("artisanId") == a1]

    _scenario(monkeypatch, go, sections={"D": 2}, artisans=2)


def test_a_guest_respondent_answers_in_a_group_and_their_history_moves_when_they_are_registered(monkeypatch) -> None:
    async def go(api: Api, client: Any, ids: Any) -> None:
        a0, a1, newcomer = ids.artisans[:3]
        body = {
            "clientKey": f"c-{uuid.uuid4().hex[:12]}", "questionnaireId": ids.q, "workshopId": ids.workshop, "sessionDate": DAY1,
            "purpose": "FIRST_SITTING", "participants": [{"artisanId": a0}, {"artisanId": a1}],
            "respondents": [{"name": "Lakshmi Devi", "kind": "GUEST"}],
        }
        s = await api.ok(ids.lead, "POST", "/api/questionnaire/sessions", json=body, expect=(201,))
        [guest] = s["respondents"]
        take = await _take(api, ids.lead, s["id"], targets=[_sec(ids, "D")], at=_at(DAY1, 9),
                           subjects=_answered(a0, a1) + [{"respondentId": guest["id"], "role": "ANSWERED"}])
        session = await api.ok(ids.lead, "GET", f"/api/questionnaire/sessions/{s['id']}")
        assert any(f"R:{guest['id']}" in json.dumps(section) for section in session["grid"]["sections"])
        await api.ok(ids.lead, "POST", f"/api/questionnaire/respondents/{guest['id']}/register", json={"artisanId": newcomer})
        inst = await _record(api, ids.lead, ids, newcomer)
        assert [r["id"] for e in inst["sessions"] for r in e["recordings"]] == [take["id"]]

    _scenario(monkeypatch, go, sections={"D": 2}, artisans=3)


def test_an_answer_with_text_is_locked_to_its_author_the_session_lead_and_admins(monkeypatch) -> None:
    async def go(api: Api, client: Any, ids: Any) -> None:
        a0, a1, a2 = ids.artisans[:3]
        s = await _start(api, ids.lead, ids, [a0, a1, a2], day=DAY1)
        await api.ok(ids.other, "POST", "/api/questionnaire/sessions/join", json={"joinCode": s["joinCode"]})
        d1 = ids.questions["D1"]

        async def put(who: Any, *items: dict[str, Any]) -> list[dict[str, Any]]:
            out = await api.ok(who, "PUT", "/api/questionnaire/answers", json={"items": [
                {"questionLineageId": d1, "origin": "TYPED", "attribution": "INDIVIDUAL", "sessionId": s["id"], **i} for i in items
            ]})
            return out["results"]

        [mine] = await put(ids.lead, {"artisanId": a0, "text": "Teak"})
        assert mine["status"] == "SAVED"
        locked, fresh = await put(ids.other, {"artisanId": a0, "text": "Sal", "baseVersion": 1}, {"artisanId": a1, "text": "Neem"})
        assert locked["status"] == "FORBIDDEN" and locked.get("code") == "ANSWER_LOCKED", locked
        assert locked["current"]["text"] == "Teak" and locked["answer"] is None
        assert fresh["status"] == "SAVED", "one locked item never fails the batch"
        [same] = await put(ids.other, {"artisanId": a0, "text": "Teak", "baseVersion": 1})
        assert same["status"] == "UNCHANGED"

        [own] = await put(ids.other, {"artisanId": a1, "text": "Neem wood", "baseVersion": 1})
        assert own["status"] == "SAVED", "the author edits their own answer"
        [by_lead] = await put(ids.lead, {"artisanId": a1, "text": "Neem, seasoned", "baseVersion": 2})
        assert by_lead["status"] == "SAVED", "the session lead edits anyone's answer"
        [back] = await put(ids.other, {"artisanId": a1, "text": "Neem wood", "baseVersion": 3})
        assert back["status"] == "FORBIDDEN" and back.get("code") == "ANSWER_LOCKED", "now the lead's text"
        [by_admin] = await put(ids.admin, {"artisanId": a0, "text": "Teak, oiled", "baseVersion": 1})
        assert by_admin["status"] == "SAVED", "an admin edits anyone's answer"
        [lead_again] = await put(ids.lead, {"artisanId": a0, "text": "Teak", "baseVersion": 2})
        assert lead_again["status"] == "SAVED"

        texts = {a: _doc_entry(await _record(api, ids.lead, ids, a), ids, "D1")["answer"]["text"] for a in (a0, a1)}
        assert texts == {a0: "Teak", a1: "Neem, seasoned"}

    _scenario(monkeypatch, go, sections={"D": 2}, artisans=3)


def test_an_artisan_who_refused_consent_is_recorded_and_filed_but_never_sent_out(monkeypatch) -> None:
    async def go(api: Api, client: Any, ids: Any) -> None:
        from app.services import consent_gate

        a0, a1, a2 = ids.artisans[:3]
        refused = await api.ok(ids.admin, "POST", f"/api/artisans/{a2}/consent", json={"state": "REFUSED"}, expect=(201,))
        assert refused["state"] == "REFUSED"
        s = await _start(api, ids.lead, ids, [a0, a1, a2], day=DAY1)
        assert {p["artisanId"]: p["consent"]["state"] for p in s["participants"]} == {
            a0: "NOT_RECORDED", a1: "NOT_RECORDED", a2: "REFUSED"}

        with_them = await _take(api, ids.lead, s["id"], targets=[_sec(ids, "A")], at=_at(DAY1, 9))
        assert with_them["filing"] == "FILED" and {x["artisanId"] for x in with_them["subjects"]} == {a0, a1, a2}
        assert with_them["consent"]["verdict"] == consent_gate.REFUSED
        assert with_them["transcript"]["status"] == "REFUSED_CONSENT"

        await api.ok(ids.lead, "PATCH", f"/api/questionnaire/sessions/{s['id']}/participants/{a2}",
                     json={"leftAt": f"{DAY1}T09:30:00Z"})
        without = await _take(api, ids.lead, s["id"], targets=[_sec(ids, "B")], at=_at(DAY1, 10))
        assert {x["artisanId"] for x in without["subjects"]} == {a0, a1}
        assert without["consent"]["verdict"] == consent_gate.ALLOW
        assert without["transcript"] == {"status": "QUEUED", "paused": False, "text": None, "language": None, "preview": None}
        solo = await _take(api, ids.lead, s["id"], targets=[_sec(ids, "C")], at=_at(DAY1, 10, 30), subjects=_answered(a0))
        assert solo["consent"]["verdict"] == consent_gate.ALLOW and solo["transcript"]["status"] == "QUEUED"

        jobs = await client.query_raw(
            "SELECT \"mediaFileId\", \"status\"::text AS status FROM \"MediaProcessingJob\" "
            "WHERE \"jobType\" = 'TRANSCRIPTION' AND \"mediaFileId\" = ANY($1::text[])",
            [with_them["mediaFileId"], without["mediaFileId"], solo["mediaFileId"]],
        )
        assert sorted((j["mediaFileId"], j["status"]) for j in jobs) == sorted(
            [(without["mediaFileId"], "QUEUED"), (solo["mediaFileId"], "QUEUED")]), "nothing queued to go out for the refused take"
        retry = await api.ok(ids.lead, "POST", f"/api/questionnaire/recordings/{with_them['id']}/transcribe", expect=(202,))
        assert retry["status"] == "REFUSED_CONSENT"
        assert not await client.query_raw(
            "SELECT 1 FROM \"MediaProcessingJob\" WHERE \"jobType\" = 'TRANSCRIPTION' AND \"mediaFileId\" = $1", with_them["mediaFileId"]
        )

        refuser = await _record(api, ids.lead, ids, a2)
        [entry] = refuser["sessions"]
        assert [r["id"] for r in entry["recordings"]] == [with_them["id"]], "filed and shown"
        assert entry["recordings"][0]["consent"]["verdict"] == consent_gate.REFUSED
        assert _covered(refuser)[0] == 1
        others = await _record(api, ids.lead, ids, a0)
        assert [r["id"] for r in others["sessions"][0]["recordings"]] == [with_them["id"], without["id"], solo["id"]]
        assert _covered(others)[0] == 3

    _scenario(monkeypatch, go, sections={"A": 2, "B": 2, "C": 2}, artisans=3, paused=False)


def test_amendment_2_rule_1_an_admin_section_override_has_three_states(monkeypatch) -> None:
    async def go(api: Api, client: Any, ids: Any) -> None:
        a0 = ids.artisans[0]
        await _start(api, ids.lead, ids, [a0], day=DAY1)
        cell = {"artisanId": a0, "sectionId": ids.sections["D"]}
        refused = await api.call(ids.lead, "PUT", "/api/questionnaire/completion", json={**cell, "status": "COMPLETED"})
        assert refused.status_code == 403
        for state in ("COMPLETED", "NEEDS_REVIEW", "NEEDS_REDO"):
            await api.ok(ids.admin, "PUT", "/api/questionnaire/completion", json={**cell, "status": state})
            assert (await _grid(api, ids.lead, ids, artisanIds=a0))["D"][a0]["override"] == state

    _scenario(monkeypatch, go, sections={"D": 2}, artisans=1)


def test_amendment_2_rule_2_a_workshop_without_a_binding_gets_its_types_default_form(monkeypatch) -> None:
    async def go(api: Api, client: Any, ids: Any) -> None:
        await client.execute_raw('UPDATE "Workshop" SET "workshopType" = \'DESIGN_PROTOTYPE\', "questionnaireId" = NULL WHERE "id" = $1',
                                 ids.workshop)
        columns = {r["column_name"] for r in await client.query_raw(
            "SELECT column_name FROM information_schema.columns WHERE table_name = 'QuestionnaireTypeDefault'")}
        assert columns, "QuestionnaireTypeDefault does not exist"
        await client.execute_raw('DELETE FROM "QuestionnaireTypeDefault" WHERE "workshopType" = \'DESIGN_PROTOTYPE\'')
        values = {"id": uuid.uuid4().hex, "questionnaireId": ids.q, "workshopType": "DESIGN_PROTOTYPE", "setById": ids.admin.id}
        names = [c for c in values if c in columns]
        quoted = ", ".join(f'"{c}"' for c in names)
        slots = ", ".join(f'${i + 1}::"WorkshopType"' if c == "workshopType" else f"${i + 1}" for i, c in enumerate(names))
        await client.execute_raw(f'INSERT INTO "QuestionnaireTypeDefault" ({quoted}) VALUES ({slots})', *[values[c] for c in names])
        chosen = await api.ok(ids.lead, "GET", "/api/questionnaire/form-for", params={"workshopId": ids.workshop})
        assert (chosen["questionnaireId"], chosen["reason"]) == (ids.q, "TYPE_DEFAULT")

    _scenario(monkeypatch, go, sections={"D": 2}, artisans=1)
