from __future__ import annotations

import json
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
CONTRACT = json.loads((REPO / "shared" / "transcript-contract.json").read_text(encoding="utf-8"))
STRINGS = json.loads((REPO / "shared" / "strings" / "transcript.json").read_text(encoding="utf-8"))
def test_every_pipeline_status_is_in_the_contract_and_no_speech_offers_nothing() -> None:
    from app.transcription.transcript import insight

    rows = {s["value"]: s for s in CONTRACT["enums"]["pipelineStatus"]}
    assert set(rows) == set(insight.STATUSES)
    assert rows["NO_SPEECH"]["action"] is None and rows["NEEDS_ATTENTION"]["action"] == "RETRY"
    assert STRINGS["strings"]["noSpeechFound"] == insight.NO_SPEECH_MESSAGE
    assert CONTRACT["contractVersion"] >= 6


def test_every_contract_route_is_served_with_its_method() -> None:
    from app.api.routes.transcripts import router

    served = {(method, f"/api{route.path}") for route in router.routes for method in getattr(route, "methods", ())}
    missing = [(r["method"], r["path"]) for r in CONTRACT["routes"] if (r["method"], r["path"].replace("{mediaId}", "{media_id}").replace("{turnId}", "{turn_id}")) not in served]
    assert missing == [], f"routes in the contract that the server does not serve: {missing}"


def test_static_paths_are_declared_before_the_media_id_path() -> None:
    from app.api.routes.transcripts import router

    paths = [route.path for route in router.routes]
    first_dynamic = paths.index("/transcripts/{media_id}")
    for static in ("/transcripts/batch", "/transcripts/glossary", "/transcripts/budget"):
        assert paths.index(static) < first_dynamic, f"{static} would be matched as a media id"
