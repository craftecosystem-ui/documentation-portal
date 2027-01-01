from __future__ import annotations

import asyncio
import json
import logging
from datetime import UTC, datetime
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest

from app.transcription.contract import ApiKey
from app.transcription.providers import elevenlabs
from app.transcription.transcript import citations, gemini, insight, translate
from app.transcription.transcript.turns import (
    turns_from_scribe,
)

FIXTURES = Path(__file__).resolve().parent / "fixtures" / "transcript"
KEYS = [ApiKey("GEMINI_API_KEY#1", "k1"), ApiKey("GEMINI_API_KEY#2", "k2")]


def fixture(name: str) -> dict[str, Any]:
    return json.loads((FIXTURES / f"{name}.json").read_text(encoding="utf-8"))


class FakeResponse:
    def __init__(self, status: int, payload: Any = None) -> None:
        self.status_code = status
        self._payload = payload
        self.headers: dict[str, str] = {}
        self.text = ""

    def json(self) -> Any:
        if isinstance(self._payload, Exception):
            raise self._payload
        return self._payload


class FakePost:
    def __init__(self, *answers: tuple[int, Any]) -> None:
        self.answers = list(answers)
        self.calls: list[dict[str, Any]] = []

    def __call__(self, url: str, **kwargs: Any) -> FakeResponse:
        self.calls.append({"url": url, "key": kwargs["headers"]["x-goog-api-key"], "body": kwargs["json"]})
        status, payload = self.answers.pop(0) if self.answers else (500, None)
        return FakeResponse(status, payload)

    def sent_user(self, index: int = 0) -> dict[str, Any]:
        return json.loads(self.calls[index]["body"]["contents"][0]["parts"][0]["text"])


def test_a_throttled_key_moves_to_the_next_key_and_a_missing_model_to_the_fallback() -> None:
    post = FakePost((429, None), (404, None), (200, fixture("gemini_ask")))
    reply = gemini.generate_json(system="s", user="u", keys=KEYS, post=post)
    assert reply.model == gemini.FALLBACK_MODEL and reply.key_ref == "GEMINI_API_KEY#1"
    assert [c["key"] for c in post.calls] == ["k1", "k2", "k1"]
    assert "gemini-3.8-flash" in post.calls[0]["url"] and "gemini-3.7-flash" in post.calls[2]["url"]
    assert reply.cost_usd == gemini.cost_usd(gemini.FALLBACK_MODEL, 700, 80) > 0
    body = post.calls[0]["body"]
    assert body["generationConfig"]["responseMimeType"] == "application/json"


def test_every_key_refused_is_final_and_a_busy_provider_is_retryable() -> None:
    with pytest.raises(gemini.GeminiError) as refused:
        gemini.generate_json(system="s", user="u", keys=KEYS, post=FakePost((401, None), (403, None)))
    assert refused.value.kind == gemini.KEY and refused.value.retry is False
    with pytest.raises(gemini.GeminiError) as busy:
        gemini.generate_json(system="s", user="u", keys=KEYS, post=FakePost(*[(429, None)] * 4))
    assert busy.value.kind == gemini.THROTTLED and busy.value.retry is True
    with pytest.raises(gemini.GeminiError) as blocked:
        gemini.generate_json(system="s", user="u", keys=KEYS[:1], post=FakePost((200, fixture("gemini_blocked")), (200, fixture("gemini_blocked"))))
    assert blocked.value.kind == gemini.DECLINED
    with pytest.raises(gemini.GeminiError) as none:
        gemini.generate_json(system="s", user="u", keys=[], post=FakePost())
    assert none.value.kind == gemini.UNAVAILABLE


def test_nothing_the_model_was_sent_reaches_a_log_line(caplog: pytest.LogCaptureFixture) -> None:
    caplog.set_level(logging.DEBUG)
    turns = [translate.TurnIn("A", "Speaker 1", "hi", "गुप्त बात जो लॉग में नहीं जानी चाहिए")]
    with pytest.raises(gemini.GeminiError):
        translate.run_pass(turns, keys=KEYS, post=FakePost((500, None), (500, None), (500, None), (500, None)))
    joined = "\n".join(record.getMessage() for record in caplog.records)
    assert "गुप्त" not in joined and "k1" not in joined and "k2" not in joined


def _turns_in() -> list[translate.TurnIn]:
    turns = turns_from_scribe(fixture("scribe_v2"))
    return [translate.TurnIn(chr(65 + t.index), f"Speaker {t.index % 2 + 1}", t.language, t.text) for t in turns]


def test_a_turn_still_missing_after_the_second_ask_is_failed_never_guessed() -> None:
    post = FakePost((200, fixture("gemini_translate_missing")), (500, None), (500, None), (500, None), (500, None))
    result = translate.run_pass(_turns_in(), keys=KEYS, post=post)
    assert result.translations["D"].status == translate.FAILED and result.translations["D"].english is None
    assert result.failed_ids == ["D"]


def test_a_summary_or_a_dropped_number_is_not_a_translation() -> None:
    long = "हम " * 60
    assert translate.suspicious(long, "We do.") is True
    assert translate.suspicious("२ दिन", "Two days") is True, "an Indic digit read as 2 must survive"
    assert translate.suspicious("२ दिन", "2 days") is False
    assert translate.suspicious("२ दिन", "Two days", numbers=False) is False
    assert translate.suspicious("", "") is False


def _cite_turns() -> list[citations.CiteTurn]:
    turns = turns_from_scribe(fixture("scribe_v2"))
    english = {0: "How do you make these colours?", 1: "We mix clay and gum for dabu.", 2: None, 3: "Two days, 2 days in the sun."}
    return [citations.CiteTurn(f"turn_{t.index}", t.start_ms, "S", t.text, english[t.index]) for t in turns]


def test_ask_keeps_only_citations_of_real_turns_whose_quote_is_in_that_turn() -> None:
    post = FakePost((200, fixture("gemini_ask")))
    turns = _cite_turns()
    result = citations.ask("How does he make the paste?", turns, keys=KEYS, post=post)
    assert result.covered is True
    assert [(c.turn_id, c.quote) for c in result.citations] == [("turn_1", "मिट्टी और गोंद"), ("turn_3", "2 days in the sun")]
    by_id = {t.id: t for t in turns}
    for c in result.citations:
        turn = by_id[c.turn_id]
        assert c.start_ms == turn.start_ms
        assert translate.normalise(c.quote) in translate.normalise(turn.text) or translate.normalise(c.quote) in translate.normalise(turn.english or "")
    assert post.sent_user()["turns"][1] == {"id": "t2", "time": "00:00:09", "speaker": "S", "original": turns[1].text, "english": turns[1].english}


def test_auto_draft_keeps_only_cited_answers_to_questions_it_was_asked() -> None:
    drafts, reply = citations.draft([(1, "How is the paste made?"), (2, "How long does it dry?"), (3, "Which dye?")],
                                    _cite_turns(), keys=KEYS, post=FakePost((200, fixture("gemini_autodraft"))))
    assert [d.n for d in drafts] == [1, 2], "an answer citing a quote not in its turn, and question 7, are dropped"
    assert drafts[0].english == "They mix clay and gum." and drafts[1].citations[0].quote is None
    assert reply is not None and reply.model == gemini.MODEL


def test_the_budget_alerts_at_eighty_and_pauses_at_one_hundred_once_a_month() -> None:
    meter = insight.Meter("2026-10", 100.0, 70.0, 11.5)
    assert meter.state == insight.ALERT and meter.as_json(paused_by_budget=False)["percent"] == 81.5
    assert insight.budget_actions(meter, alerted_month=None, paused_month=None) == insight.BudgetActions(True, False)
    assert insight.budget_actions(meter, alerted_month="2026-10", paused_month=None) == insight.BudgetActions(False, False)
    full = insight.Meter("2026-10", 100.0, 90.0, 10.0)
    assert full.state == insight.PAUSED
    assert insight.budget_actions(full, alerted_month="2026-10", paused_month=None).pause is True
    assert insight.budget_actions(full, alerted_month="2026-10", paused_month="2026-10").pause is False
    assert insight.Meter("2026-10", None, 5.0, 0.0).state == insight.UNSET
    assert insight.month_key(datetime(2026, 10, 31, 19, 0, tzinfo=UTC)) == "2026-11", "India time"


def test_every_on_demand_send_re_reads_consent_and_the_budget(monkeypatch: pytest.MonkeyPatch) -> None:
    from app.services import transcript_pipeline as pipeline, transcript_portal

    async def refused(_media: Any) -> tuple[bool, str | None]:
        return False, "Consent was refused, so this recording stays on this server."

    async def allowed(_media: Any) -> tuple[bool, str | None]:
        return True, None

    async def row() -> Any:
        return {"transcriptionPaused": False, "transcriptMonthlyBudgetUsd": 100.0}

    async def spent() -> tuple[float, float]:
        return 99.0, 2.0

    async def keys() -> list[ApiKey]:
        return KEYS

    monkeypatch.setattr(pipeline, "enabled", lambda: True)
    monkeypatch.setattr(pipeline, "_settings_row", row)
    monkeypatch.setattr(pipeline, "gemini_keys", keys)
    monkeypatch.setattr(pipeline.transcript_store, "month_spend", spent)
    monkeypatch.setattr(transcript_portal, "may_send", refused)
    with pytest.raises(pipeline.PipelineRefused) as consent:
        asyncio.run(pipeline._send_gate({"id": "m1"}))
    assert consent.value.code == "CONSENT_REFUSED"
    monkeypatch.setattr(transcript_portal, "may_send", allowed)
    with pytest.raises(pipeline.PipelineRefused) as budget:
        asyncio.run(pipeline._send_gate({"id": "m1"}))
    assert budget.value.code == "BUDGET_PAUSED"

    async def cheap() -> tuple[float, float]:
        return 1.0, 0.5

    monkeypatch.setattr(pipeline.transcript_store, "month_spend", cheap)
    assert asyncio.run(pipeline._send_gate({"id": "m1"})) == KEYS
    monkeypatch.setattr(pipeline, "enabled", lambda: False)
    with pytest.raises(pipeline.PipelineRefused) as off:
        asyncio.run(pipeline._send_gate({"id": "m1"}))
    assert off.value.code == "NOT_FOUND"


def test_translation_waits_while_the_budget_paused_transcription_this_month() -> None:
    from app.services import transcript_pipeline as pipeline

    month = insight.month_key()
    assert pipeline.holds_translation({"transcriptionPaused": True, "transcriptBudgetPausedMonth": month})
    assert not pipeline.holds_translation({"transcriptionPaused": False, "transcriptBudgetPausedMonth": month})
    assert not pipeline.holds_translation({"transcriptionPaused": True, "transcriptBudgetPausedMonth": "2020-01"})


def test_a_completed_result_becomes_turns_whichever_shape_it_arrived_in() -> None:
    from app.services import transcript_pipeline as pipeline

    scribe = fixture("scribe_v2")
    words = elevenlabs.parse_words(scribe)
    assert len(pipeline.turns_from_result({"words": words, "languageCode": "hin"})) == 4
    assert len(pipeline.turns_from_result({"segments": [{"startMs": 0, "endMs": 5, "text": "hi there"}]})) == 1
    assert len(pipeline.turns_from_result({"text": "a\n\nb"})) == 2

    def strict(content, filename, mime_type, settings, *, user_id=None):  # noqa: ANN001
        return None

    def wide(content, filename, mime_type, settings, **kwargs):  # noqa: ANN001
        return None

    assert pipeline.accepts_keyterms(strict) is False, "an old fake is never handed a new argument"
    assert pipeline.accepts_keyterms(wide) is True


def test_queueing_a_translation_reads_consent_and_never_raises(monkeypatch: pytest.MonkeyPatch) -> None:
    from types import SimpleNamespace

    from app.services import transcript_pipeline as pipeline, transcript_portal

    asked: list[str] = []

    async def enqueue(media_id: str) -> str:
        asked.append(media_id)
        return "job"

    async def refused(_media: Any) -> tuple[bool, str | None]:
        return False, "Consent was refused."

    async def allowed(_media: Any) -> tuple[bool, str | None]:
        return True, None

    async def broken(_media: Any) -> tuple[bool, str | None]:
        raise RuntimeError("consent store down")

    media = SimpleNamespace(id="m1")
    monkeypatch.setattr(pipeline.transcript_insights, "enqueue_after_transcript", enqueue)
    monkeypatch.setattr(pipeline, "enabled", lambda: False)
    monkeypatch.setattr(transcript_portal, "may_send", allowed)
    assert asyncio.run(pipeline.queue_translation(media)) is None and asked == [], "the switch is off"
    monkeypatch.setattr(pipeline, "enabled", lambda: True)
    monkeypatch.setattr(transcript_portal, "may_send", refused)
    assert asyncio.run(pipeline.queue_translation(media)) is None and asked == [], "a refusal queues nothing"
    monkeypatch.setattr(transcript_portal, "may_send", broken)
    assert asyncio.run(pipeline.queue_translation(media)) is None and asked == [], "a failure never reaches the view"
    monkeypatch.setattr(transcript_portal, "may_send", allowed)
    assert asyncio.run(pipeline.queue_translation(media)) == "job" and asked == ["m1"]


def test_trying_again_says_so_when_the_file_is_no_recording(monkeypatch: pytest.MonkeyPatch) -> None:
    from fastapi import HTTPException

    from app.api.routes import transcripts as routes

    async def media(_id: str, _user: Any) -> Any:
        return SimpleNamespace(id="m1", mediaType="DOCUMENT")

    async def allowed(_user: Any, _media: Any) -> None:
        return None

    monkeypatch.setattr(routes, "_media", media)
    monkeypatch.setattr(routes.transcript_portal, "guard_write", allowed)
    with pytest.raises(HTTPException) as refused:
        asyncio.run(routes.retry("m1", SimpleNamespace(id="u1")))
    assert refused.value.status_code == 422
    assert refused.value.detail["message"] == routes.NOT_A_RECORDING
