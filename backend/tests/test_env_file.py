from __future__ import annotations

from app.core import env_file


def test_the_first_env_file_holding_a_wanted_key_wins_and_the_environment_overrides_it(tmp_path, monkeypatch):
    cwd = tmp_path / "cwd"
    cwd.mkdir()
    package = tmp_path / "package"
    package.mkdir()
    (cwd / ".env").write_text('# a note\nAI_ONE="from cwd"\nOTHER=ignored\nAI_ONE=second\n', encoding="utf-8")
    (package / ".env").write_text("AI_TWO=from package\n", encoding="utf-8")
    monkeypatch.chdir(cwd)
    monkeypatch.setattr(env_file, "PACKAGE_ROOT", package)
    monkeypatch.delenv("AI_ONE", raising=False)
    monkeypatch.setenv("AI_TWO", "from environment")

    assert env_file.read_env_file(["AI_ONE", "AI_TWO"]) == {"AI_ONE": "from cwd"}
    assert env_file.merged_environment(["AI_ONE", "AI_TWO"]) == {
        "AI_ONE": "from cwd",
        "AI_TWO": "from environment",
    }


def test_the_package_env_file_is_read_when_the_working_directory_has_none(tmp_path, monkeypatch):
    package = tmp_path / "package"
    package.mkdir()
    (package / ".env").write_text("AI_TWO='quoted'\nAI_THREE=\n", encoding="utf-8")
    monkeypatch.chdir(tmp_path)
    monkeypatch.setattr(env_file, "PACKAGE_ROOT", package)
    monkeypatch.delenv("AI_TWO", raising=False)
    monkeypatch.delenv("AI_THREE", raising=False)

    assert env_file.merged_environment(["AI_TWO", "AI_THREE"]) == {"AI_TWO": "quoted", "AI_THREE": ""}
