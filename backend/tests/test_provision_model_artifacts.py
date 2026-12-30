import hashlib
from pathlib import Path

import pytest

from app.scripts.provision_model_artifacts import (
    HEADROOM_BYTES,
    PlannedFile,
    ProvisioningRefused,
    install_file,
    planned_files,
    provision,
)
from app.services.model_artifacts import SPEECH_PACK_ARTIFACTS

GOOD = b"learned model bytes" * 64
OTHER = b"runtime binary bytes" * 32


def _planned(artifact_id: str, file_name: str, body: bytes) -> PlannedFile:
    return PlannedFile(artifact_id, file_name, hashlib.sha256(body).hexdigest(), len(body))


PLAN = (_planned("teed-test", "model.fp32.onnx", GOOD), _planned("ort-test", "ort.wasm", OTHER))
BODIES = {PLAN[0].key: GOOD, PLAN[1].key: OTHER}
URLS = {planned.key: f"https://bucket.example/{planned.key}?signed" for planned in PLAN}
PLENTY = 1 << 40


class Store:
    def __init__(self, bodies: dict[str, bytes]):
        self.bodies = bodies
        self.fetched: list[str] = []

    def fetch(self, url: str, destination: Path) -> None:
        key = url.removeprefix("https://bucket.example/").removesuffix("?signed")
        self.fetched.append(key)
        destination.write_bytes(self.bodies[key])


def _provision(root: Path, store: Store, *, free: int = PLENTY) -> list[str]:
    return provision(root, PLAN, URLS, fetch=store.fetch, free_bytes=lambda _: free)


def test_files_are_fetched_verified_and_published_by_rename(tmp_path: Path):
    store = Store(BODIES)
    report = _provision(tmp_path, store)
    assert store.fetched == [PLAN[0].key, PLAN[1].key]
    assert (tmp_path / "teed-test" / "model.fp32.onnx").read_bytes() == GOOD
    assert (tmp_path / "ort-test" / "ort.wasm").read_bytes() == OTHER
    names = sorted(p.name for p in tmp_path.rglob("*"))
    assert names == ["model.fp32.onnx", "ort-test", "ort.wasm", "teed-test"]
    assert all(": installed (" in line for line in report)


@pytest.mark.parametrize(
    "body",
    [bytes([GOOD[0] ^ 0xFF]) + GOOD[1:]],
    ids=["WRONG_DIGEST"],
)
def test_fetched_bytes_that_do_not_match_the_pin_are_refused_and_never_go_live(
    tmp_path: Path, body: bytes
):
    live = tmp_path / "teed-test" / "model.fp32.onnx"
    live.parent.mkdir()
    live.write_bytes(b"what was there before")
    with pytest.raises(ProvisioningRefused, match="the pin is"):
        install_file(tmp_path, PLAN[0], URLS[PLAN[0].key], Store({PLAN[0].key: body}).fetch)
    assert live.read_bytes() == b"what was there before"
    assert [p.name for p in live.parent.iterdir()] == ["model.fp32.onnx"]


def test_the_speech_packs_are_planned_under_the_packed_names_the_phone_asks_for():
    planned = {entry.key for entry in planned_files()}
    for pack in SPEECH_PACK_ARTIFACTS:
        group = pack.artifact_id.removeprefix("tinyasr-").removesuffix("-0b8ad96c")
        folder = f"model-artifacts/{pack.artifact_id}"
        assert {f"{folder}/{group}.tzf.gz", f"{folder}/silero_vad.onnx.gz"} <= planned


def test_a_refused_file_stops_the_run_before_the_next_one(tmp_path: Path):
    store = Store({PLAN[0].key: GOOD[:10], PLAN[1].key: OTHER})
    with pytest.raises(ProvisioningRefused):
        _provision(tmp_path, store)
    assert store.fetched == [PLAN[0].key]
    assert not (tmp_path / "teed-test" / "model.fp32.onnx").exists()


def test_too_little_disk_is_refused_before_anything_is_fetched(tmp_path: Path):
    store = Store(BODIES)
    with pytest.raises(ProvisioningRefused, match="bytes free"):
        _provision(tmp_path, store, free=len(GOOD) + len(OTHER) + HEADROOM_BYTES - 1)
    assert store.fetched == []
