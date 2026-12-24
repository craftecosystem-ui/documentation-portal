from __future__ import annotations

import hashlib
import json
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SYNCED_FROM_DESIGNER_PORTAL = (
    "edit designer-portal's copy, run python scripts/sync_questionnaire.py --to ../documentation-portal there, "
    "then run python scripts/generate_shared.py here"
)
UPDATE_PROCEDURE = {
    "questionnaire-form-contract.json": "it is this portal's own file: edit it here, then run python scripts/generate_shared.py",
    "session-title.json": (
        "edit it in both portals (backend/tests/test_naming.py holds the two copies equal), "
        "then run python scripts/generate_shared.py here"
    ),
}


def test_shared_files_match_the_manifest() -> None:
    manifest = json.loads((ROOT / "shared" / "manifest.json").read_text(encoding="utf-8"))["sha256"]
    for name, digest in manifest.items():
        actual = hashlib.sha256((ROOT / "shared" / name).read_bytes().replace(b"\r\n", b"\n")).hexdigest()
        procedure = UPDATE_PROCEDURE.get(name, SYNCED_FROM_DESIGNER_PORTAL)
        assert actual == digest, f"shared/{name} differs from shared/manifest.json: {procedure}"


def test_generated_outputs_and_prisma_enums_are_current() -> None:
    result = subprocess.run(
        [sys.executable, str(ROOT / "scripts" / "generate_shared.py"), "--check"],
        capture_output=True, text=True, encoding="utf-8", check=False,
    )
    assert result.returncode == 0, result.stdout + result.stderr


def test_backend_vocabulary_is_the_shared_one() -> None:
    from app import shared_vocab

    enums = json.loads((ROOT / "shared" / "enums.json").read_text(encoding="utf-8"))["enums"]
    for name, values in enums.items():
        assert getattr(shared_vocab, name) == tuple(values)
    languages = json.loads((ROOT / "shared" / "languages.json").read_text(encoding="utf-8"))
    assert shared_vocab.LANGUAGE_LABELS["bn"] == "Bengali"
    assert set(shared_vocab.LANGUAGE_LABELS) == {lang["code"] for lang in languages["languages"]}
