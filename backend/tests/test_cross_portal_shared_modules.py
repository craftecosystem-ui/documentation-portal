from __future__ import annotations

import os
from pathlib import Path

import pytest

SHARED = (
    "cross_portal.py",
    "cross_portal_client.py",
    "cross_portal_peer.py",
    "craft_feed.py",
    "media_derivation.py",
    "search_embeddings.py",
)
HERE = Path(__file__).resolve().parents[1] / "app" / "services"


def _normalised(path: Path) -> bytes:
    return path.read_bytes().replace(b"\r\n", b"\n")


@pytest.mark.parametrize("name", SHARED)
def test_the_shared_module_matches_the_other_portal(name):
    other = os.environ.get("CROSS_PORTAL_PEER_REPO", "").strip()
    if not other:
        pytest.skip("CROSS_PORTAL_PEER_REPO is not set")
    theirs = Path(other) / "backend" / "app" / "services" / name
    assert theirs.is_file(), theirs
    assert _normalised(HERE / name) == _normalised(theirs), f"{name} differs between the portals"
