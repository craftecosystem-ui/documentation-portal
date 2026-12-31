from __future__ import annotations

import hashlib
import re
from pathlib import Path

from gate import Gate

SOURCES = Path(__file__).resolve().parents[3] / "android" / "app" / "src" / "main" / "java"


def pinned_files() -> dict[str, str]:
    kotlin = next(SOURCES.glob("**/speech/SpeechPacks.kt")).read_text(encoding="utf-8")
    revision = re.search(r'MODEL_REVISION = "(\w+)"', kotlin)[1]
    detector = re.search(r'name = "([\w.]+)",[^)]*?packedSha256 = "(\w+)"', kotlin)
    files = {}
    for group, sha256 in re.findall(
        r'group = "([^"]+)",[^)]*?packedSha256 = "(\w+)"', kotlin
    ):
        folder = f"/api/model-artifacts/tinyasr-{group}-{revision}/files"
        files[f"{folder}/{group}.tzf.gz"] = sha256
        files[f"{folder}/{detector[1]}.gz"] = detector[2]
    return files


def run(gate: Gate) -> None:
    gate.sign_in()
    files = pinned_files()
    gate.expect("files the app pins", 10, len(files))
    for path, sha256 in files.items():
        status, body = gate.request("GET", path)
        gate.expect(f"GET {path}", 200, status)
        if status == 200:
            gate.expect(f"SHA-256 of {path}", sha256, hashlib.sha256(body).hexdigest())
