import asyncio
from typing import Any

import pytest
from access_roster_fakes import FakeDb, install
from oidc_fake_idp import FakeIdP, login_body
from pydantic import ValidationError
from test_account_passwords import (  # noqa: F401
    NEW_PASSWORD,
    _account,
    _admitted,
    _call,
    _fake,
    _google_proof,
    _row,
    _session,
    environment,
)

from app.api.routes import auth as auth_routes
from app.core.config import Settings, get_settings
from app.core.deps import clear_user_cache
from app.core.two_factor_keys import generate_key
from app.services import two_factor
from app.services.two_factor import FIRST_PASSWORD_CODE_ATTEMPTS

KEY_A = generate_key("kA")
KEY_B = generate_key("kB")
T0 = 1_800_000_000.0


def _keys(monkeypatch: pytest.MonkeyPatch, current: str | None, previous: str | None = None) -> None:
    settings = get_settings()
    monkeypatch.setattr(settings, "two_factor_encryption_key", current)
    monkeypatch.setattr(settings, "two_factor_encryption_previous_keys", previous)


def test_the_api_refuses_to_start_on_a_malformed_key_and_never_prints_it() -> None:
    with pytest.raises(ValidationError) as caught:
        Settings(TWO_FACTOR_ENCRYPTION_KEY="kA:not-a-real-key-at-all")
    assert "TWO_FACTOR_ENCRYPTION_KEY" in str(caught.value)
    assert "not-a-real-key-at-all" not in str(caught.value)
    assert "input_value" not in str(caught.value)
    with pytest.raises(ValidationError) as other:
        Settings(TWO_FACTOR_ENCRYPTION_KEY=KEY_A, JWT_ALGORITHM="none")
    assert KEY_A.split(":", 1)[1] not in str(other.value)


def test_with_a_key_secrets_are_sealed_under_its_id(monkeypatch) -> None:
    _keys(monkeypatch, KEY_A)
    sealed = two_factor.encrypt_secret("JBSWY3DPEHPK3PXP")
    assert sealed.startswith("v2.kA.") and len(sealed.split(".")) == 5
    assert two_factor.decrypt_secret(sealed) == "JBSWY3DPEHPK3PXP"
    assert not two_factor.needs_reencryption(sealed)
    _keys(monkeypatch, KEY_B, KEY_A)
    parts = sealed.split(".")
    assert two_factor.decrypt_secret(".".join(["v2", "kB", *parts[2:]])) is None
    assert two_factor.decrypt_secret(sealed) == "JBSWY3DPEHPK3PXP"
    assert two_factor.needs_reencryption(sealed)
    _keys(monkeypatch, KEY_B)
    assert two_factor.decrypt_secret(sealed) is None


def _enrolled(monkeypatch: pytest.MonkeyPatch, email: str = "t@example.org", **extra: Any) -> tuple[FakeDb, str]:
    secret = two_factor.generate_totp_secret()
    fake = install(
        monkeypatch,
        FakeDb(
            users=[
                _account(
                    email,
                    twoFactorEnabled=True,
                    twoFactorSecret=two_factor.encrypt_secret(secret),
                    twoFactorRecoveryCodes=[],
                    **extra,
                )
            ],
            roster=_admitted(email),
        ),
    )
    return fake, secret


def test_a_secret_is_re_encrypted_the_first_time_it_is_used(monkeypatch) -> None:
    monkeypatch.setattr(two_factor, "_clock", lambda: T0)
    _keys(monkeypatch, None)
    fake, secret = _enrolled(monkeypatch)
    before = _row(fake, "t@example.org").twoFactorSecret
    assert before.startswith("v1.")

    _keys(monkeypatch, KEY_A)
    user = _row(fake, "t@example.org")
    assert asyncio.run(two_factor.consume_totp(user, two_factor.current_totp(secret, T0)))
    after = _row(fake, "t@example.org").twoFactorSecret
    assert after.startswith("v2.kA.") and two_factor.decrypt_secret(after) == secret

    _keys(monkeypatch, KEY_B, KEY_A)
    assert not asyncio.run(two_factor.consume_totp(_row(fake, "t@example.org"), "000000"))
    assert _row(fake, "t@example.org").twoFactorSecret == after
    assert not asyncio.run(two_factor.reencrypt_if_stale("id-t@example.org", "twoFactorSecret", "v2.kA.stale.x.y"))


def _google_only(monkeypatch: pytest.MonkeyPatch, email: str = "g@example.org", **extra: Any) -> FakeDb:
    return _fake(monkeypatch, [_account(email, passwordHash=None, authProvider="GOOGLE", **extra)], _admitted(email))


@pytest.mark.parametrize(
    ("label", "proof_kwargs"),
    [
        ("six minutes old", {"seconds_ago": 360}),
        ("from the future", {"seconds_ago": -600}),
        ("another address", {"email": "someone-else@example.org"}),
        ("address not verified", {"verified": False}),
        ("no subject", {"sub": None}),
    ],
)
def test_a_provider_sign_in_that_is_stale_or_not_this_account_is_refused(monkeypatch, label, proof_kwargs) -> None:
    fake = _google_only(monkeypatch)
    email = proof_kwargs.pop("email", "g@example.org")
    proof = _google_proof(monkeypatch, email, **proof_kwargs)
    answer = _call("POST", "/api/auth/change-password", {"newPassword": NEW_PASSWORD, **proof}, _session("id-g@example.org"))
    assert answer.status_code == 400, label
    assert answer.headers["x-confirm-sign-in"] == "GOOGLE"
    assert "g@example.org" in answer.json()["detail"]
    assert _row(fake, "g@example.org").passwordHash is None


@pytest.mark.parametrize("provider", ["MICROSOFT", "YAHOO"])
def test_a_microsoft_or_yahoo_sign_in_run_again_sets_the_first_password(monkeypatch, provider) -> None:
    email = "meera@outlook.com"
    fake = _fake(monkeypatch, [_account(email, passwordHash=None, authProvider=provider)], _admitted(email))
    idp = FakeIdP().install(monkeypatch)
    claims = idp.microsoft_claims(email) if provider == "MICROSOFT" else idp.yahoo_claims(email)
    idp.issue(idp.sign(claims) if provider == "MICROSOFT" else idp.sign(claims, alg="ES256"))
    answer = _call("POST", "/api/auth/change-password", {"newPassword": NEW_PASSWORD, **login_body(provider)}, _session(f"id-{email}"))
    assert answer.status_code == 200, answer.text
    assert _row(fake, email).passwordHash is not None


def test_the_first_password_code_check_has_its_own_five_per_quarter_hour_budget(monkeypatch) -> None:
    monkeypatch.setattr(two_factor, "_clock", lambda: T0)
    secret = two_factor.generate_totp_secret()
    fake = _google_only(
        monkeypatch,
        twoFactorEnabled=True,
        twoFactorSecret=two_factor.encrypt_secret(secret),
        twoFactorRecoveryCodes=[],
    )
    proof = _google_proof(monkeypatch, "g@example.org")
    body = {"newPassword": NEW_PASSWORD, **proof}
    for _ in range(FIRST_PASSWORD_CODE_ATTEMPTS):
        wrong = _call("POST", "/api/auth/change-password", {**body, "twoFactorCode": "000000"}, _session("id-g@example.org"))
        assert wrong.status_code == 400 and wrong.headers["x-two-factor-required"] == "1"
    sixth = _call(
        "POST", "/api/auth/change-password", {**body, "twoFactorCode": two_factor.current_totp(secret, T0)}, _session("id-g@example.org")
    )
    assert sixth.status_code == 429
    row = _row(fake, "g@example.org")
    assert row.passwordHash is None
    assert not getattr(row, "twoFactorFailedAttempts", 0)
    assert not two_factor.is_locked(row)


def test_a_right_code_costs_nothing_and_a_locked_second_factor_stays_locked(monkeypatch) -> None:
    from datetime import UTC, datetime, timedelta

    clock = {"now": T0}
    monkeypatch.setattr(two_factor, "_clock", lambda: clock["now"])
    secret = two_factor.generate_totp_secret()
    fake = _google_only(
        monkeypatch,
        twoFactorEnabled=True,
        twoFactorSecret=two_factor.encrypt_secret(secret),
        twoFactorRecoveryCodes=[],
        twoFactorLockedUntil=datetime.now(UTC) + timedelta(minutes=10),
    )
    proof = _google_proof(monkeypatch, "g@example.org")
    body = {"newPassword": NEW_PASSWORD, **proof, "twoFactorCode": two_factor.current_totp(secret, T0)}
    assert _call("POST", "/api/auth/change-password", body, _session("id-g@example.org")).status_code == 429

    _row(fake, "g@example.org").twoFactorLockedUntil = None
    clear_user_cache()
    for _ in range(FIRST_PASSWORD_CODE_ATTEMPTS - 1):
        _call("POST", "/api/auth/change-password", {**body, "twoFactorCode": "000000"}, _session("id-g@example.org"))
    right = _call("POST", "/api/auth/change-password", body, _session("id-g@example.org"))
    assert right.status_code == 200, right.text
    assert _row(fake, "g@example.org").passwordHash is not None


def test_what_stands_in_for_a_sign_in_is_no_session_and_no_other_account_s(monkeypatch) -> None:
    import time

    email = "meera@outlook.com"
    _fake(
        monkeypatch,
        [_account(email, passwordHash=None, authProvider="MICROSOFT"), _account("other@example.org", passwordHash=None)],
        _admitted(email, "other@example.org"),
    )
    carried = auth_routes._mint_sign_in_proof(f"id-{email}", "MICROSOFT", time.time() + 120)
    assert _call("GET", "/api/auth/me", None, carried).status_code == 401
    other = _call("POST", "/api/auth/change-password", {"newPassword": NEW_PASSWORD, "providerProof": carried}, _session("id-other@example.org"))
    assert other.status_code == 400 and "x-confirm-sign-in" in other.headers
    stale = auth_routes._mint_sign_in_proof(f"id-{email}", "MICROSOFT", time.time() - 1)
    expired = _call("POST", "/api/auth/change-password", {"newPassword": NEW_PASSWORD, "providerProof": stale}, _session(f"id-{email}"))
    assert expired.status_code == 400 and expired.headers["x-confirm-sign-in"] == "MICROSOFT"


def test_the_first_password_code_budget_is_kept_on_the_account(monkeypatch) -> None:
    fake = _google_only(
        monkeypatch,
        twoFactorEnabled=True,
        twoFactorSecret=two_factor.encrypt_secret(two_factor.generate_totp_secret()),
        twoFactorRecoveryCodes=[],
    )
    proof = _google_proof(monkeypatch, "g@example.org")
    for _ in range(2):
        _call("POST", "/api/auth/change-password", {"newPassword": NEW_PASSWORD, **proof, "twoFactorCode": "000000"}, _session("id-g@example.org"))
    assert _row(fake, "g@example.org").firstPasswordCodeAttempts == 2
    _google_proof(monkeypatch, "g@example.org", seconds_ago=900)
    _call("POST", "/api/auth/change-password", {"newPassword": NEW_PASSWORD, **proof, "twoFactorCode": "000000"}, _session("id-g@example.org"))
    assert _row(fake, "g@example.org").firstPasswordCodeAttempts == 2
