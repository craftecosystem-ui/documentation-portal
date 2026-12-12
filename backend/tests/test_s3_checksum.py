from __future__ import annotations

import base64
import hashlib
from urllib.parse import parse_qs, urlsplit

import pytest


def _settings(monkeypatch: pytest.MonkeyPatch) -> None:
    from app.core.config import get_settings

    s = get_settings()
    for key, value in (("aws_s3_bucket", "qv2-test"), ("aws_region", "us-east-1"), ("aws_s3_endpoint", None),
                       ("aws_access_key_id", "test"), ("aws_secret_access_key", "test")):
        monkeypatch.setattr(s, key, value, raising=False)


def test_the_checksum_is_signed_into_the_url(monkeypatch: pytest.MonkeyPatch) -> None:
    from app.services import s3

    _settings(monkeypatch)
    digest = base64.b64encode(hashlib.sha256(b"take one").digest()).decode()
    url = s3.presign_put_url_checksum("media/u/0123/FieldRepository_Interview_Recording.m4a", "audio/mp4", digest)
    query = parse_qs(urlsplit(url).query)
    signed = query.get("X-Amz-SignedHeaders", [""])[0]
    assert "x-amz-checksum-sha256" in signed or query.get("x-amz-checksum-sha256") == [digest]
