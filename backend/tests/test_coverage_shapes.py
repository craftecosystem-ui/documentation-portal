from __future__ import annotations

import importlib.util
import json
import pathlib

import pytest

from app.services import coverage

ROOT = pathlib.Path(__file__).resolve().parents[2]
SHAPES = ROOT / "frontend" / "public" / "boundaries" / "district-shapes.json"
MANIFEST = ROOT / "frontend" / "public" / "boundaries" / "manifest.json"


def _script():
    spec = importlib.util.spec_from_file_location("build_boundaries", ROOT / "scripts" / "build_boundaries.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")
def built():
    return _script(), json.loads(SHAPES.read_text(encoding="utf-8"))


def test_the_server_centroids_and_versions_match_the_shapes(built):
    _, document = built
    centres = coverage.centroids()
    assert centres == {row["lgd"]: tuple(row["centroid"]) for row in document["districts"]}
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
    assert manifest["shapesVersion"] == coverage.shapes_version() == document["version"]
    assert len(manifest["shapesSourceSha256"]) == 64
