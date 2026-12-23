from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path
from typing import Self

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import gate as gate_module
from gate import Gate, WriteRefused, allowed


class FakeResponse:
    def __init__(self, status: int, body: bytes) -> None:
        self.status = status
        self._body = body

    def read(self) -> bytes:
        return self._body

    def __enter__(self) -> Self:
        return self

    def __exit__(self, *_: object) -> None:
        return None


class Recorder:
    def __init__(self, answers: dict[str, tuple[int, bytes]]) -> None:
        self.answers = answers
        self.seen: list[tuple[str, str, dict[str, str]]] = []

    def __call__(self, request, timeout: int) -> FakeResponse:
        path = request.full_url.split("https://api.invalid", 1)[1]
        self.seen.append((request.get_method(), path, dict(request.header_items())))
        status, body = self.answers.get(f"{request.get_method()} {path}", (404, b"{}"))
        return FakeResponse(status, body)


class GateTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = Path(tempfile.mkdtemp())

    def make(self, answers: dict[str, tuple[int, bytes]]) -> tuple[Gate, Recorder]:
        recorder = Recorder(answers)
        gate = Gate(
            "probe",
            out=self.tmp,
            api="https://api.invalid/",
            email="a@b.c",
            password="pw",
            opener=recorder,
        )
        return gate, recorder

    def test_only_reads_and_listed_posts_are_allowed(self) -> None:
        self.assertTrue(allowed("get", "/api/anything"))
        self.assertTrue(allowed("POST", "/api/auth/login?x=1"))
        for method in ("POST", "PUT", "PATCH", "DELETE"):
            self.assertFalse(allowed(method, "/api/records/1"))
        self.assertEqual(gate_module.read_only_posts(), frozenset({"/api/auth/login", "/api/usage/consent"}))

    def test_a_write_is_refused_before_it_is_sent(self) -> None:
        gate, recorder = self.make({})
        with self.assertRaises(WriteRefused):
            gate.request("DELETE", "/api/records/1")
        self.assertEqual(recorder.seen, [])
        self.assertEqual(gate.blocked, ["DELETE /api/records/1"])
        self.assertFalse(gate.finish())

if __name__ == "__main__":
    unittest.main()
