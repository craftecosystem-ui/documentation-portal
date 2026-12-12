from __future__ import annotations

import os
import tempfile
from datetime import UTC, datetime, timedelta

import pytest
import requests

from app.transcription import audio as audio_mod, chain, merge, schedule, service
from app.transcription.audio import PartPlan
from app.transcription.contract import (
    ApiKey,
    AudioInput,
    KeyRejected,
    ProviderFailed,
    Segment,
    SttOptions,
    SttResult,
    Throttled,
    TooLarge,
)
from app.transcription.providers import ADAPTERS


class _Response:
    def __init__(
        self,
        status_code: int = 200,
        payload: dict | None = None,
        headers: dict | None = None,
        text: str = "",
    ):
        self.status_code = status_code
        self.headers = headers or {}
        self.text = text
        self._payload = payload or {}

    def json(self) -> dict:
        return self._payload


class _Recorder:
    def __init__(self, responses: list) -> None:
        self._responses = list(responses)
        self.calls: list[dict] = []

    def __call__(self, url: str, **kwargs):
        self.calls.append({"url": url, **kwargs})
        nxt = self._responses.pop(0) if len(self._responses) > 1 else self._responses[0]
        if isinstance(nxt, Exception):
            raise nxt
        return nxt


@pytest.fixture
def post(monkeypatch: pytest.MonkeyPatch):
    def install(*responses) -> _Recorder:
        recorder = _Recorder(list(responses))
        monkeypatch.setattr(requests, "post", recorder)
        return recorder

    return install


KEY = ApiKey("TEST_KEY", "secret-value")
CLIP = AudioInput(b"audio", None, "clip.wav", "audio/wav", 30_000)
MUSE_FIXTURE = {
    "transcript": "Aap kitne saal se dabu kar rahe hain? Bees saal se.",
    "audioDurationMs": 30_000,
    "turns": [
        {
            "turnId": 1,
            "startMs": 0,
            "endMs": 4_000,
            "transcript": "Aap kitne saal se dabu kar rahe hain?",
            "speaker": "A",
        },
        {
            "turnId": 2,
            "startMs": 4_200,
            "endMs": 6_000,
            "transcript": "Bees saal se.",
            "speaker": "B",
        },
    ],
}


def test_muse_never_uploads_anything_but_normalised_wav(post) -> None:
    recorder = post(_Response(payload=MUSE_FIXTURE))
    with pytest.raises(TooLarge):
        ADAPTERS["muse"].transcribe(
            AudioInput(b"x", None, "a.m4a", "audio/mp4", 1000), SttOptions(), KEY
        )
    with pytest.raises(TooLarge):
        ADAPTERS["muse"].transcribe(
            AudioInput(b"x", None, "a.wav", "audio/wav", 11 * 60_000), SttOptions(), KEY
        )
    assert recorder.calls == []


class _Fake:
    def __init__(
        self, provider: str, script: list, *, max_bytes=None, needs_wav=False, chunkable=False
    ) -> None:
        self.id = provider
        self.display_name = provider
        self.price_per_hour_usd = 0.36
        self.max_bytes = max_bytes
        self.max_duration_ms = None
        self.needs_wav = needs_wav
        self.chunkable = chunkable
        self.script = list(script)
        self.calls: list[AudioInput] = []

    def transcribe(self, audio, opts, key):
        self.calls.append(audio)
        step = self.script.pop(0) if len(self.script) > 1 else self.script[0]
        if isinstance(step, Exception):
            raise step
        return step


def _ok(provider: str, text: str = "sanganeri chhapai") -> SttResult:
    return SttResult("COMPLETED", text, provider, "m")


def _slots(*fakes: _Fake) -> list[chain.Slot]:
    return [chain.Slot(f.id, f, ApiKey(f"{f.id.upper()}_KEY", "k")) for f in fakes]


class _Hooks(chain.NullHooks):
    def __init__(self) -> None:
        self.events: list = []
        self.throttles: list = []
        self.parts: list = []
        self.successes: list = []

    def usage(self, event):
        self.events.append(event)

    def throttled(self, provider, key_ref, retry_after):
        self.throttles.append((provider, key_ref, retry_after))
        return

    def succeeded(self, provider, key_ref):
        self.successes.append(provider)

    def part_done(self, provider, plan, result):
        self.parts.append((provider, plan.index))


def test_a_throttled_provider_hands_over_to_the_next_and_starts_its_own_cooldown() -> None:
    a = _Fake("elevenlabs", [Throttled("elevenlabs", 429, retry_after=45)])
    b = _Fake("deepgram", [_ok("deepgram")])
    hooks = _Hooks()

    outcome = chain.run_chain(CLIP, _slots(a, b), SttOptions(), hooks=hooks)

    assert outcome.status == "COMPLETED"
    assert outcome.result.provider == "deepgram"
    assert hooks.throttles == [("elevenlabs", "ELEVENLABS_KEY", 45)]
    assert hooks.successes == ["deepgram"]
    assert [e.outcome for e in hooks.events] == ["throttled", "COMPLETED"]


def test_every_provider_throttled_or_cooling_defers_without_failing() -> None:
    now = datetime(2026, 10, 18, 3, 0, tzinfo=UTC)
    a = _Fake("elevenlabs", [Throttled("elevenlabs", 429, retry_after=45)])
    b = _Fake("deepgram", [_ok("deepgram")])
    state = chain.ChainState(cooldowns={("deepgram", "DEEPGRAM_KEY"): now + timedelta(seconds=90)})

    outcome = chain.run_chain(CLIP, _slots(a, b), SttOptions(), state, now=now)

    assert outcome.status == "RATE_LIMITED"
    assert outcome.retry_after == 45


def test_a_rejected_key_is_a_hard_failure_when_nothing_else_answers() -> None:
    a = _Fake("elevenlabs", [KeyRejected("elevenlabs", 401)])
    b = _Fake("deepgram", [Throttled("deepgram", 429)])
    outcome = chain.run_chain(CLIP, _slots(a, b), SttOptions())
    assert outcome.status == "FAILED"
    assert [f.kind for f in outcome.failures] == ["key", "throttled"]


def test_budget_exhausted_moves_on_and_all_budgets_exhausted_defers() -> None:
    a = _Fake("elevenlabs", [_ok("elevenlabs")])
    b = _Fake("deepgram", [_ok("deepgram")])
    state = chain.ChainState(budget_minutes_left={"elevenlabs": 0.1})

    assert chain.run_chain(CLIP, _slots(a, b), SttOptions(), state).result.provider == "deepgram"
    assert a.calls == []

    state = chain.ChainState(budget_minutes_left={"elevenlabs": 0.1, "deepgram": 0.0})
    outcome = chain.run_chain(CLIP, _slots(a, b), SttOptions(), state)
    assert outcome.status == "BUDGET"
    assert service.outcome_dict(outcome, _messages())["status"] == "RATE_LIMITED"
    assert service.outcome_dict(outcome, _messages())["reason"] == "budget"


def test_disabled_skipped_and_unkeyed_providers_are_never_called() -> None:
    a = _Fake("muse", [_ok("muse")])
    b = _Fake("deepgram", [_ok("deepgram")])
    c = _Fake("whisper", [_ok("whisper")])
    slots = _slots(a, b, c)
    slots[2].key = None
    state = chain.ChainState(disabled={"muse"}, skip={"deepgram"})
    outcome = chain.run_chain(CLIP, slots, SttOptions(), state)
    assert outcome.status == "UNAVAILABLE"
    assert a.calls == b.calls == c.calls == []


def test_an_adapter_bug_falls_through_instead_of_crashing_the_job() -> None:
    a = _Fake("elevenlabs", [KeyError("words")])
    b = _Fake("deepgram", [_ok("deepgram")])
    assert chain.run_chain(CLIP, _slots(a, b), SttOptions()).result.provider == "deepgram"


class _FakeCutter(audio_mod.PartCutter):
    def __init__(self, plans: list[PartPlan]) -> None:
        super().__init__(runner=lambda args: None)
        self._plans = plans
        self._tmp = tempfile.mkdtemp()

    def prepare(self, source_path):
        return self._plans

    def cut(self, part):
        path = os.path.join(self._tmp, part.file_name)
        with open(path, "wb") as handle:
            handle.write(b"RIFF")
        return path

    def close(self):
        pass


def _three_parts() -> list[PartPlan]:
    return audio_mod.plan_parts(1_500_000, [])


def test_a_failed_part_is_the_only_part_sent_again() -> None:
    plans = _three_parts()
    seg = [Segment(0, 1000, "A", "x")]
    fake = _Fake(
        "muse",
        [
            SttResult("COMPLETED", "one", "muse", "m", segments=list(seg)),
            SttResult("COMPLETED", "two", "muse", "m", segments=list(seg)),
            ProviderFailed("muse", 502),
        ],
        needs_wav=True,
    )
    hooks = _Hooks()
    first = chain.run_chain(
        CLIP, _slots(fake), SttOptions(), hooks=hooks, cutter_factory=lambda: _FakeCutter(plans)
    )
    assert first.status == "FAILED"
    assert hooks.parts == [("muse", 0), ("muse", 1)]

    state = chain.ChainState(
        done_parts={
            ("muse", 0): SttResult("COMPLETED", "one", "muse", "m", segments=list(seg)),
            ("muse", 1): SttResult("COMPLETED", "two", "muse", "m", segments=list(seg)),
        }
    )
    fake.calls.clear()
    fake.script = [SttResult("COMPLETED", "three", "muse", "m", segments=list(seg))]
    second = chain.run_chain(
        CLIP,
        _slots(fake),
        SttOptions(session_id="media1"),
        state,
        cutter_factory=lambda: _FakeCutter(plans),
    )
    assert second.status == "COMPLETED"
    assert [c.filename for c in fake.calls] == ["chunk_003_of_003.wav"]
    assert second.result.text == "one\n\ntwo\n\nthree"
    assert second.result.chunks == 3


def test_stitching_offsets_segments_drops_the_overlap_and_numbers_speakers_per_part() -> None:
    plans = audio_mod.plan_parts(1_200_000, [])
    a = SttResult(
        "COMPLETED",
        "**Speaker 1:** a\n\n**Speaker 2:** b",
        "muse",
        "m",
        speakers=2,
        segments=[Segment(0, 1000, "X", "a"), Segment(1000, 2000, "Y", "b")],
    )
    b = SttResult(
        "COMPLETED",
        "c",
        "muse",
        "m",
        speakers=1,
        segments=[Segment(0, 500, "Q", "overlap"), Segment(2000, 3000, "Q", "c")],
    )
    stitched = merge.stitch([(plans[1], b), (plans[0], a)])
    assert [s.speaker for s in stitched.segments] == ["1.1", "1.2", "2.1"]
    assert stitched.segments[-1].start_ms == plans[1].start_ms + 2000
    assert stitched.note == merge.PER_PART_NOTE


def test_the_pause_holds_everything_and_a_missing_row_reads_as_paused() -> None:
    assert schedule.queue_gate(None) == schedule.QueueGate(False, "paused")
    assert schedule.queue_gate({"transcriptionPaused": True}).reason == "paused"
    assert schedule.queue_gate({"transcriptionPaused": False}).may_run


def _messages() -> service.Messages:
    return service.Messages(
        key_rejected=lambda n: f"{n} key",
        failed=lambda n, s: f"{n} failed",
        unreachable=lambda n: f"{n} unreachable",
        too_large=lambda n: f"{n} too large",
        busy=lambda n: f"{n} busy",
        rate_limited=lambda n: "busy, will retry",
        over_budget=lambda n: f"{n} over budget",
        all_failed="; ".join,
        unavailable="unavailable",
        budget_deferred="budget used up",
    )
