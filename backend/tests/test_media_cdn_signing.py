import base64
import json
from types import SimpleNamespace
from urllib.parse import parse_qs, unquote, urlsplit

import pytest
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa

from app.services import media_cdn, s3
from app.services.data_explorer import signing

DOMAIN = "d111111abcdef8.cloudfront.net"
KEY_PAIR_ID = "K2JCJMDEHXQW5F"
OBJECT_KEY = "media/user-the-researcher/0f4c9a/pit loom (1).jpg"
NOW = 1_800_000_000


@pytest.fixture(scope="module")
def key_pair():
    private = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    pem = private.private_bytes(
        serialization.Encoding.PEM,
        serialization.PrivateFormat.PKCS8,
        serialization.NoEncryption(),
    )
    return private.public_key(), base64.b64encode(pem).decode(), pem.decode()


@pytest.fixture
def configure(monkeypatch, key_pair):
    monkeypatch.setattr(media_cdn, "_clock", lambda: NOW)

    def _set(**overrides):
        values = {
            "media_cdn_enabled": True,
            "media_cdn_domain": DOMAIN,
            "media_cdn_key_pair_id": KEY_PAIR_ID,
            "media_cdn_private_key": key_pair[1],
            "aws_s3_bucket": "media-bucket-under-test",
            "aws_s3_endpoint": None,
            "aws_s3_public_base_url": None,
            "aws_region": "ap-south-1",
            "aws_access_key_id": "AKIAIOSFODNN7EXAMPLE",
            "aws_secret_access_key": "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
        }
        values.update(overrides)
        stub = SimpleNamespace(**values)
        monkeypatch.setattr(s3, "get_settings", lambda: stub)
        monkeypatch.setattr(media_cdn, "get_settings", lambda: stub)
        signing.forget()
        return stub

    yield _set
    signing.forget()


def _query(url: str) -> dict[str, str]:
    return {name: values[0] for name, values in parse_qs(urlsplit(url).query).items()}


def _sign(object_key: str = OBJECT_KEY, **kwargs) -> str:
    return s3.presign_get_url(
        object_key,
        filename=kwargs.pop("filename", "pit loom.jpg"),
        mime_type=kwargs.pop("mime_type", "image/jpeg"),
        **kwargs,
    )


def test_a_cdn_url_names_the_object_the_key_and_the_same_expiry(configure):
    configure()
    url = _sign()
    parts = urlsplit(url)
    query = _query(url)

    assert parts.scheme == "https"
    assert parts.netloc == DOMAIN
    assert parts.path == "/media/user-the-researcher/0f4c9a/pit%20loom%20%281%29.jpg"
    assert unquote(parts.path).lstrip("/") == OBJECT_KEY
    assert query["Key-Pair-Id"] == KEY_PAIR_ID
    assert query["Expires"] == str(NOW + 900)
    assert query["response-content-type"] == "image/jpeg"
    assert query["response-content-disposition"].startswith("attachment")
    assert not any(name.startswith("X-Amz-") for name in query)


def test_the_signature_verifies_against_the_canned_policy(configure, key_pair):
    configure()
    url = _sign()
    resource, _, signed = url.partition("&Expires=")
    query = _query(url)
    policy = json.dumps(
        {
            "Statement": [
                {
                    "Resource": resource,
                    "Condition": {"DateLessThan": {"AWS:EpochTime": int(query["Expires"])}},
                }
            ]
        },
        separators=(",", ":"),
    )
    signature = base64.b64decode(
        query["Signature"].replace("-", "+").replace("_", "=").replace("~", "/")
    )

    key_pair[0].verify(signature, policy.encode(), padding.PKCS1v15(), hashes.SHA1())
    assert signed.startswith(query["Expires"])


@pytest.mark.parametrize(
    "object_key", ["backups/documentation-portal/2026-12-12.dump", "tfstate/documentation-portal.tfstate"]
)
def test_backups_and_state_are_never_signed_for_the_cdn(configure, object_key):
    configure()
    assert urlsplit(_sign(object_key)).netloc.endswith(".amazonaws.com")


def test_turning_the_switch_never_serves_a_url_cached_for_the_other_path(configure):
    configure(media_cdn_enabled=False)
    before = _sign()
    configure()
    after = _sign()

    assert urlsplit(before).netloc.endswith(".amazonaws.com")
    assert urlsplit(after).netloc == DOMAIN
