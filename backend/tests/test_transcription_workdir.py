from __future__ import annotations

import os
import threading
import time
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest

from app.services import s3
from app.transcription import workdir


@pytest.fixture
def work(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> Path:
    where = tmp_path / "work"
    monkeypatch.setenv(workdir.ENV_DIR, str(where))
    monkeypatch.delenv(workdir.ENV_MAX_MB, raising=False)
    monkeypatch.delenv(workdir.ENV_STALE_MINUTES, raising=False)
    monkeypatch.setattr(s3, "get_settings", lambda: SimpleNamespace(aws_s3_bucket="bucket"))
    return where


def _files(where: Path) -> list[str]:
    return sorted(p.name for p in where.iterdir()) if where.exists() else []


class _Client:
    def __init__(self, chunks: list[bytes], then: BaseException | None = None, gate: threading.Event | None = None) -> None:
        self.chunks = chunks
        self.then = then
        self.gate = gate

    def download_fileobj(self, bucket: str, key: str, target: Any) -> None:
        for chunk in self.chunks:
            target.write(chunk)
        if self.gate is not None:
            self.gate.wait(5)
        if self.then is not None:
            raise self.then


def _use(monkeypatch: pytest.MonkeyPatch, client: _Client, head_size: int | None = None) -> None:
    monkeypatch.setattr(s3, "_client", lambda: client)
    monkeypatch.setattr(
        s3, "head_object", lambda key: None if head_size is None else SimpleNamespace(size_bytes=head_size)
    )


def test_a_sweep_removes_only_our_stale_entries(work: Path) -> None:
    where = workdir.path()
    old = time.time() - 4 * 3600
    for name in ("s3obj-old", "transcription_source_old", "someone-elses.txt"):
        (where / name).write_bytes(b"x")
        os.utime(where / name, (old, old))
    (where / "transcription_parts_old").mkdir()
    (where / "transcription_parts_old" / "part.wav").write_bytes(b"x")
    os.utime(where / "transcription_parts_old", (old, old))
    (where / "s3obj-fresh").write_bytes(b"x")
    assert workdir.sweep() == 3
    assert _files(where) == ["s3obj-fresh", "someone-elses.txt"]


def test_a_full_directory_sweeps_then_refuses(work: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv(workdir.ENV_MAX_MB, "1")
    where = workdir.path()
    (where / "s3obj-busy").write_bytes(b"x" * (1024 * 1024))
    with pytest.raises(workdir.WorkDirFull):
        workdir.named_file(prefix="s3obj-")
    assert _files(where) == ["s3obj-busy"], "a file still in use is not swept"
    old = time.time() - 4 * 3600
    os.utime(where / "s3obj-busy", (old, old))
    handle = workdir.named_file(prefix="s3obj-")
    handle.close()
    assert _files(where) == [Path(handle.name).name], "the stale file made room"


def test_only_our_prefixes_are_handed_out(work: Path) -> None:
    with pytest.raises(ValueError):
        workdir.named_file(prefix="other-")
    with pytest.raises(ValueError):
        workdir.make_dir(prefix="other-")


def test_a_full_working_directory_refuses_before_a_byte_moves(work: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv(workdir.ENV_MAX_MB, "1")
    (workdir.path() / "s3obj-busy").write_bytes(b"x" * (1024 * 1024))
    client = _Client([b"never"])
    _use(monkeypatch, client)
    with pytest.raises(workdir.WorkDirFull):
        s3.download_to_temp("k")
    assert _files(work) == ["s3obj-busy"]
