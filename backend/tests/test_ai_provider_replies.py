from __future__ import annotations

import asyncio
from types import SimpleNamespace
from typing import Any

import pytest

from app.services.ai_providers import (
    ModelDeclined,
    gemini_reply_text,
    openai_message_text,
)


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


@pytest.mark.parametrize(("role", "sees"), [("MINISTRY_ADMIN", True), ("RESEARCHER", False)])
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
