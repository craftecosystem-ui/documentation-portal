import struct
import zlib
from pathlib import Path

import pytest

from app.ai_features import (
    Capability,
    ImageTooLarge,
)
from app.ai_features.imaging import load_source
from app.ai_features.probe import format_probe, probe
from app.ai_features.runtime import reset_warn_once_cache
from app.ai_features.settings import AiFeatureSettings, build_settings


def _png(width: int = 8, height: int = 6) -> bytes:
    raw = b"".join(b"\x00" + b"\x7f\x40\x20" * width for _ in range(height))

    def chunk(tag: bytes, payload: bytes) -> bytes:
        return (
            struct.pack(">I", len(payload))
            + tag
            + payload
            + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)
        )

    header = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", header)
        + chunk(b"IDAT", zlib.compress(raw, 6))
        + chunk(b"IEND", b"")
    )


ALL_OFF = build_settings({})


def _settings(**overrides: str) -> AiFeatureSettings:
    return build_settings(overrides)


@pytest.fixture(autouse=True)
def _isolate_process_state() -> None:
    reset_warn_once_cache()


def test_empty_environment_disables_everything() -> None:
    assert ALL_OFF.enabled is False
    for capability in Capability:
        assert ALL_OFF.capability_enabled(capability) is False


def test_both_switches_are_needed() -> None:
    settings = _settings(AI_FEATURES_ENABLED="1", AI_BACKGROUND_REMOVAL_ENABLED="yes")
    assert settings.capability_enabled(Capability.BACKGROUND_REMOVAL) is True
    assert settings.capability_enabled(Capability.VECTORISATION) is False


def test_load_source_enforces_the_byte_and_pixel_ceilings(tmp_path: Path) -> None:
    tiny = _settings(AI_FEATURES_MAX_IMAGE_BYTES="1024")
    with pytest.raises(ImageTooLarge):
        load_source(_png(400, 400), tiny)

    few_pixels = _settings(AI_FEATURES_MAX_IMAGE_PIXELS="1024")
    with pytest.raises(ImageTooLarge):
        load_source(_png(64, 64), few_pixels)

    big = tmp_path / "big.png"
    big.write_bytes(_png(400, 400))
    with pytest.raises(ImageTooLarge):
        load_source(big, tiny)


def test_probe_never_leaks_a_secret() -> None:
    settings = _settings(
        AI_FEATURES_ENABLED="true",
        AI_BACKGROUND_REMOVAL_ENABLED="true",
        REMOVE_BG_API_KEY="sk-do-not-print-me",
    )
    serialised = repr(probe(settings)) + format_probe(settings)
    assert "sk-do-not-print-me" not in serialised
