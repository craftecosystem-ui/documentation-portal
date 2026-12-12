from __future__ import annotations

import asyncio
from types import SimpleNamespace
from typing import Any

import pytest
import requests

from app.services.ai_providers import (
    ModelDeclined,
    gemini_reply_text,
    openai_message_text,
)


class _Response:
    def __init__(self, status: int, payload: Any = None) -> None:
        self.status_code = status
        self._payload = payload
        self.text = ""

    def json(self) -> Any:
        return self._payload

    def raise_for_status(self) -> None:
        if self.status_code >= 400:
            raise requests.HTTPError(f"HTTP {self.status_code}", response=self)


def test_an_openai_refusal_is_a_decline_and_a_null_reply_is_empty_not_none() -> None:
    with pytest.raises(ModelDeclined):
        openai_message_text({"choices": [{"message": {"content": None, "refusal": "I can't help with that."}}]})
    assert openai_message_text({"choices": [{"message": {"content": None}}]}) == ""
    assert openai_message_text({"choices": [{"message": {"content": " Done. "}}]}) == "Done."


def test_a_gemini_block_is_a_decline_and_thoughts_are_not_the_answer() -> None:
    with pytest.raises(ModelDeclined):
        gemini_reply_text({"promptFeedback": {"blockReason": "PROHIBITED_CONTENT"}})
    with pytest.raises(ModelDeclined):
        gemini_reply_text({"candidates": [{"finishReason": "SAFETY", "content": {"parts": []}}]})
    reply = {"candidates": [{"content": {"parts": [{"text": "plan", "thought": True}, {"text": "Answer"}]}}]}
    assert gemini_reply_text(reply) == "Answer"


def test_a_text_verb_moves_to_the_fallback_gemini_model_on_404() -> None:
    from app.services.ai_providers import gemini_models, post_gemini

    assert gemini_models(None) == ("gemini-3.8-flash", "gemini-3.7-flash")
    assert gemini_models("gemini-3.7-flash") == ("gemini-3.7-flash",)
    seen: list[str] = []
    answers = [_Response(404), _Response(200, {"candidates": []})]

    def post(url: str, **_kwargs: Any) -> _Response:
        seen.append(url)
        return answers.pop(0)

    model, response = post_gemini(post, "gemini-3.8-flash", json={}, timeout=1)
    assert model == "gemini-3.7-flash" and response.status_code == 200
    assert "gemini-3.8-flash" in seen[0] and "gemini-3.7-flash" in seen[1]


@pytest.mark.parametrize(("role", "sees"), [("ADMIN", True), ("MASTER_ADMIN", True), ("MINISTRY_ADMIN", True), ("RESEARCHER", False)])
def test_version_cost_and_badges_follow_one_admin_rule(monkeypatch, role, sees) -> None:
    from app.api.routes import transcripts
    from app.services import transcript_store

    version = SimpleNamespace(version=1, createdAt=None, supersededAt=None, turnCount=2, durationMs=10, sttCostUsd=0.1, translationCostUsd=0.02)

    async def media(_media_id: str, _user: Any) -> Any:
        return SimpleNamespace(id="m1")

    async def versions(_media_id: str) -> list[Any]:
        return [version]

    monkeypatch.setattr(transcripts, "_media", media)
    monkeypatch.setattr(transcript_store, "versions", versions)
    monkeypatch.setattr(transcripts.pipeline, "_badges", lambda _v: ["Scribe v3"])
    item = asyncio.run(transcripts.list_versions("m1", SimpleNamespace(role=role)))["items"][0]
    assert (item["costUsd"] == 0.12) is sees and (item["badges"] == ["Scribe v3"]) is sees
    assert sees or (item["costUsd"] is None and item["badges"] == [])
