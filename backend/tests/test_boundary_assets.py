import pathlib
import struct

import pytest

ROOT = pathlib.Path(__file__).resolve().parents[2]
WEB = ROOT / "frontend" / "public" / "boundaries"
ANDROID = ROOT / "android" / "app" / "src" / "main" / "res" / "raw"

ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
VALUES = {ch: i for i, ch in enumerate(ALPHABET)}
SCALE = 1000
OUTLINE_MAGIC = 0x494E4431

def outline_bounds() -> tuple[float, float, float, float]:
    blob = require(ANDROID / "india_outline.bin").read_bytes()
    magic, min_lon, max_lon, min_lat, max_lat = struct.unpack_from(">idddd", blob, 0)
    assert magic == OUTLINE_MAGIC
    return min_lon, max_lon, min_lat, max_lat


LEVELS = ("state", "district")


def require(path: pathlib.Path) -> pathlib.Path:
    if not path.exists():
        pytest.skip(f"{path.name} not built; run scripts/build_boundaries.py")
    return path


def decode_web(payload: str) -> list[list[tuple[float, float]]]:
    lines: list[list[tuple[float, float]]] = []
    index = x = y = 0

    def read_int() -> int:
        nonlocal index
        shift = result = 0
        while True:
            value = VALUES.get(payload[index], 0)
            index += 1
            result |= (value & 0x1F) << shift
            shift += 5
            if value < 0x20:
                break
        return ~(result >> 1) if result & 1 else result >> 1

    while index < len(payload):
        count = read_int()
        assert count > 0, "a non-positive point count means the payload is corrupt"
        line = []
        for _ in range(count):
            x += read_int()
            y += read_int()
            line.append((x / SCALE, y / SCALE))
        lines.append(line)
    return lines


def decode_android(blob: bytes) -> list[list[tuple[float, float]]]:
    magic, min_lon, max_lon, min_lat, max_lat, count = struct.unpack_from(">idddd i", blob, 0)
    assert magic == OUTLINE_MAGIC
    offset = struct.calcsize(">idddd i")
    lon_step = (max_lon - min_lon) / 65535
    lat_step = (max_lat - min_lat) / 65535
    lines = []
    for _ in range(count):
        (n,) = struct.unpack_from(">i", blob, offset)
        offset += 4
        line = []
        for _ in range(n):
            qx, qy = struct.unpack_from(">HH", blob, offset)
            offset += 4
            line.append((min_lon + qx * lon_step, min_lat + qy * lat_step))
        lines.append(line)
    assert offset == len(blob), "trailing bytes: the binary is longer than its own record count"
    return lines


@pytest.mark.parametrize("level", LEVELS)
def test_the_two_encodings_describe_the_same_geometry(level):
    web = decode_web(require(WEB / f"{level}-borders.txt").read_text(encoding="utf-8"))
    android = decode_android(require(ANDROID / f"{level}_borders.bin").read_bytes())
    assert len(web) == len(android)
    lo_lon, hi_lon, lo_lat, hi_lat = outline_bounds()
    tolerance = max((hi_lon - lo_lon) / 65535, (hi_lat - lo_lat) / 65535, 1 / SCALE) * 2
    for a, b in zip(web, android):
        assert len(a) == len(b)
        for (ax, ay), (bx, by) in zip(a, b):
            assert abs(ax - bx) <= tolerance, f"{level}: longitude {ax} vs {bx}"
            assert abs(ay - by) <= tolerance, f"{level}: latitude {ay} vs {by}"
