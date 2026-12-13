

from app.services.geography import (
    parse_stated_key,
)


def test_a_capture_key_is_never_mistaken_for_a_stated_one():
    for key in ("capture:0.25:89_-1", "capture:1:26_75"):
        assert parse_stated_key(key) is None
