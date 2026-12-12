import asyncio
from types import SimpleNamespace

import pytest

from app.services import app_settings, managed_secrets

ELEVENLABS = "ELEVENLABS_API_KEY"
A_KEY = "sk_eleven_9f3c1d77b2a84e6091cc55de10a7f4b8"
ANOTHER_KEY = "sk_eleven_00000000000000000000000000000000"


class _Table:
    def __init__(self, pk: str = "key") -> None:
        self.pk = pk
        self.rows: dict[str, SimpleNamespace] = {}
        self.writes = 0

    async def find_many(self, **_):
        return list(self.rows.values())

    async def find_unique(self, where: dict, **_):
        return self.rows.get(where[self.pk])

    async def upsert(self, where: dict, data: dict):
        self.writes += 1
        key = where[self.pk]
        if key in self.rows:
            for field, value in data["update"].items():
                setattr(self.rows[key], field, value)
        else:
            self.rows[key] = SimpleNamespace(**data["create"])
        return self.rows[key]

    async def update(self, where: dict, data: dict):
        self.writes += 1
        row = self.rows[where[self.pk]]
        for field, value in data.items():
            setattr(row, field, value)
        return row

    async def delete_many(self, where: dict):
        self.writes += 1
        self.rows.pop(where[self.pk], None)


class _Stack:
    def __init__(self, secrets: _Table, verdicts: _Table, knobs: SimpleNamespace) -> None:
        self.secrets = secrets
        self.verdicts = verdicts
        self.knobs = knobs

    def rotate_environment_key(self, value: str | None) -> None:
        self.knobs.elevenlabs_api_key = value


@pytest.fixture
def stack(monkeypatch: pytest.MonkeyPatch):
    def build(*, env_key: str | None = A_KEY, probe: tuple[bool, str | None] = (True, None)) -> _Stack:
        secrets, verdicts = _Table(), _Table()
        knobs = SimpleNamespace(
            elevenlabs_api_key=env_key,
            openai_api_key=None,
            deepgram_api_key=None,
            gemini_api_key=None,
            gemini_api_keys_raw="",
            maptiler_api_key=None,
            google_client_id=None,
            secrets_encryption_key=None,
            jwt_secret="a-local-test-signing-secret-0123456789",
        )
        monkeypatch.setattr(
            managed_secrets, "db", SimpleNamespace(managedsecret=secrets, secrettestresult=verdicts)
        )
        monkeypatch.setattr(managed_secrets, "get_settings", lambda: knobs)
        monkeypatch.setattr(managed_secrets, "_safe_probe", lambda spec, value: probe)
        managed_secrets.invalidate()
        return _Stack(secrets, verdicts, knobs)

    managed_secrets._fernet.cache_clear()
    managed_secrets._fingerprint_pepper.cache_clear()
    app_settings.forget_key_verdicts()
    yield build
    managed_secrets._fernet.cache_clear()
    managed_secrets._fingerprint_pepper.cache_clear()
    managed_secrets.invalidate()
    app_settings.forget_key_verdicts()


def test_a_stored_verdict_contains_no_trace_of_the_key(stack) -> None:
    s = stack()

    asyncio.run(managed_secrets.test_secret(ELEVENLABS))

    row = s.verdicts.rows[ELEVENLABS]
    stored = " ".join(str(value) for value in vars(row).values())
    assert A_KEY not in stored
    for length in (8, 12, 16):
        assert A_KEY[:length] not in stored
        assert A_KEY[-length:] not in stored
    assert set(vars(row)) == {"key", "status", "checkedAt", "error", "fingerprint"}


def test_the_fingerprint_is_peppered_so_a_guessed_key_cannot_be_confirmed_from_a_dump(stack) -> None:
    import hashlib

    s = stack()
    digest = managed_secrets.fingerprint(A_KEY)

    assert digest != hashlib.sha256(A_KEY.encode()).hexdigest()
    assert digest != hashlib.sha256(A_KEY.encode()).hexdigest().upper()
    s.knobs.jwt_secret = "a-completely-different-signing-secret-9876"
    managed_secrets._fingerprint_pepper.cache_clear()
    assert managed_secrets.fingerprint(A_KEY) != digest


def test_testing_an_environment_key_never_creates_a_managed_secret_override(stack) -> None:
    s = stack()

    described = asyncio.run(managed_secrets.test_secret(ELEVENLABS))

    assert s.secrets.rows == {}
    assert s.secrets.writes == 0
    assert described["source"] == managed_secrets.SOURCE_ENVIRONMENT


def test_rotating_the_environment_key_invalidates_its_verdict(stack) -> None:
    s = stack()
    asyncio.run(managed_secrets.test_secret(ELEVENLABS))
    assert asyncio.run(managed_secrets.describe_secret(ELEVENLABS))["lastStatus"] == "OK"

    s.rotate_environment_key(ANOTHER_KEY)

    described = asyncio.run(managed_secrets.describe_secret(ELEVENLABS))
    assert described["lastStatus"] == "UNKNOWN"
    assert described["lastCheckedAt"] is None
    assert asyncio.run(managed_secrets.environment_verdicts()) == {}


def test_a_verdict_written_under_a_different_pepper_is_ignored_not_trusted(stack) -> None:
    s = stack()
    asyncio.run(managed_secrets.test_secret(ELEVENLABS))

    s.knobs.jwt_secret = "the-operator-rotated-the-signing-secret-1234"
    managed_secrets._fingerprint_pepper.cache_clear()

    assert asyncio.run(managed_secrets.environment_verdict(ELEVENLABS)) is None
