from __future__ import annotations

import os
import shutil
import subprocess
from pathlib import Path

import pytest

REPO = Path(__file__).resolve().parents[2]
WORKFLOWS = REPO / ".github" / "workflows"
PIN_SCRIPT = REPO / "scripts" / "ci" / "pin_ssh_host.sh"
def test_no_workflow_trusts_an_unpinned_ssh_host_key() -> None:
    for path in sorted(WORKFLOWS.glob("*.yml")):
        text = path.read_text(encoding="utf-8")
        assert "ssh-keyscan" not in text, path.name
        assert "StrictHostKeyChecking=no" not in text, path.name
        assert "StrictHostKeyChecking no" not in text, path.name


def _pin(tmp_path: Path, keys: str) -> subprocess.CompletedProcess:
    if not PIN_SCRIPT.exists():
        pytest.fail("scripts/ci/pin_ssh_host.sh is missing")
    bash = shutil.which("bash")
    if not bash:
        pytest.skip("bash is not available")
    env = {
        "PATH": os.environ.get("PATH", ""),
        "HOME": str(tmp_path),
        "HOST": "198.51.100.7",
        "HOST_KEYS": keys,
        "SSH_DIR": str(tmp_path / "ssh"),
    }
    return subprocess.run([bash, str(PIN_SCRIPT)], env=env, capture_output=True, text=True, check=False)


def test_pin_script_refuses_without_a_pinned_key(tmp_path: Path) -> None:
    result = _pin(tmp_path, "")
    assert result.returncode != 0
    result = _pin(tmp_path, "not a key at all")
    assert result.returncode != 0


def test_pin_script_writes_a_strict_alias_bound_known_hosts(tmp_path: Path) -> None:
    keys = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIDummyDummyDummyDummyDummyDummyDummyDummy root@box\r\n"
    result = _pin(tmp_path, keys)
    assert result.returncode == 0, result.stdout + result.stderr
    config = (tmp_path / "ssh" / "config").read_text(encoding="utf-8")
    assert config.startswith("Host 198.51.100.7\n")
    assert "StrictHostKeyChecking yes" in config
    assert "HostKeyAlias deploy-target" in config
    known = (tmp_path / "ssh" / "known_hosts_pinned").read_text(encoding="utf-8")
    assert known.strip() == "deploy-target ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIDummyDummyDummyDummyDummyDummyDummyDummy"
