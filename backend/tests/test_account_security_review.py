from typing import Any

import pytest
from test_account_passwords import (  # noqa: F401
    NEW_PASSWORD,
    PASSWORD,
    _account,
    _admitted,
    _call,
    _fake,
    _google_proof,
    _params,
    _row,
    _session,
    environment,
)

from app.core.config import get_settings
from app.core.deps import clear_user_cache
from app.scale import rate_limit
from app.scale.rate_limit import (
    FORGOT_PASSWORD_GLOBAL_REQUESTS,
)
from app.services import mailer, two_factor

T0 = 1_800_000_000.0


def _mail_on(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(get_settings(), "mail_from_address", "no-reply@example.org")


def test_wrong_current_passwords_spend_the_account_budget_and_a_right_one_is_free(monkeypatch) -> None:
    fake = _fake(monkeypatch, [_account("r@example.org")], _admitted("r@example.org"))
    user = _row(fake, "r@example.org")
    token = _session(user.id, user=user)
    body = {"currentPassword": "not-the-password", "newPassword": NEW_PASSWORD}
    for _ in range(9):
        assert _call("POST", "/api/auth/change-password", body, token).status_code == 400
    changed = _call("POST", "/api/auth/change-password", {"currentPassword": PASSWORD, "newPassword": NEW_PASSWORD}, token)
    assert changed.status_code == 200, changed.text
    fresh = changed.headers["x-session-token"]
    assert _call("POST", "/api/auth/change-password", {"currentPassword": "wrong-again-1", "newPassword": PASSWORD}, fresh).status_code == 400
    refused = _call("POST", "/api/auth/change-password", {"currentPassword": "wrong-again-2", "newPassword": PASSWORD}, fresh)
    assert refused.status_code == 429


def test_the_sign_in_and_the_change_screen_share_one_budget(monkeypatch) -> None:
    fake = _fake(monkeypatch, [_account("r@example.org")], _admitted("r@example.org"))
    user = _row(fake, "r@example.org")
    for _ in range(10):
        assert _call("POST", "/api/auth/login", {"email": "r@example.org", "password": "guess-guess-guess"}).status_code == 401
    refused = _call(
        "POST", "/api/auth/change-password", {"currentPassword": "guess-again-x", "newPassword": NEW_PASSWORD}, _session(user.id, user=user)
    )
    assert refused.status_code == 429
    assert _call("POST", "/api/auth/login", {"email": "r@example.org", "password": PASSWORD}).status_code == 429


def test_a_password_change_ends_a_token_too_old_to_carry_a_fingerprint(monkeypatch) -> None:
    fake = _fake(monkeypatch, [_account("r@example.org")], _admitted("r@example.org"))
    user = _row(fake, "r@example.org")
    legacy = _session(user.id, minutes_ago=1)
    assert _call("GET", "/api/auth/me", token=legacy).status_code == 200
    changed = _call(
        "POST", "/api/auth/change-password", {"currentPassword": PASSWORD, "newPassword": NEW_PASSWORD}, _session(user.id, user=user)
    )
    assert changed.status_code == 200
    stamp = _row(fake, "r@example.org").sessionsValidFrom
    assert stamp is not None and stamp.microsecond == 0
    clear_user_cache()
    assert _call("GET", "/api/auth/me", token=legacy).status_code == 401
    assert _call("GET", "/api/auth/me", token=changed.headers["x-session-token"]).status_code == 200


def test_a_first_password_ends_every_older_session_too(monkeypatch) -> None:
    fake = _fake(monkeypatch, [_account("g@example.org", passwordHash=None, authProvider="GOOGLE")], _admitted("g@example.org"))
    older = _session("id-g@example.org", minutes_ago=2)
    proof = _google_proof(monkeypatch, "g@example.org")
    set_first = _call("POST", "/api/auth/change-password", {"newPassword": NEW_PASSWORD, **proof}, _session("id-g@example.org"))
    assert set_first.status_code == 200, set_first.text
    assert _row(fake, "g@example.org").sessionsValidFrom is not None
    clear_user_cache()
    assert _call("GET", "/api/auth/me", token=older).status_code == 401
    assert _call("GET", "/api/auth/me", token=set_first.headers["x-session-token"]).status_code == 200


def test_the_whole_door_is_capped_whatever_the_addresses(monkeypatch) -> None:
    _fake(monkeypatch, [], [])
    for n in range(FORGOT_PASSWORD_GLOBAL_REQUESTS):
        headers = {"X-Forwarded-For": f"198.51.100.{n}"}
        assert _call("POST", "/api/auth/forgot-password", {"email": "x@example.org"}, headers=headers).status_code == 200
    refused = _call("POST", "/api/auth/forgot-password", {"email": "x@example.org"}, headers={"X-Forwarded-For": "198.51.100.250"})
    assert refused.status_code == 429 and int(refused.headers["retry-after"]) > 0
    rate_limit.reset_forgot_password_budget()


def test_every_password_write_tells_the_owner_and_carries_no_secret(monkeypatch) -> None:
    _mail_on(monkeypatch)
    fake = _fake(
        monkeypatch,
        [
            _account("admin@example.org", "ADMIN"),
            _account("r@example.org"),
            _account("t@example.org"),
            _account("g@example.org", passwordHash=None, authProvider="GOOGLE"),
        ],
        _admitted("admin@example.org", "r@example.org", "t@example.org", "g@example.org"),
    )
    r = _row(fake, "r@example.org")
    assert _call("POST", "/api/auth/change-password", {"currentPassword": PASSWORD, "newPassword": NEW_PASSWORD}, _session(r.id, user=r)).status_code == 200
    proof = _google_proof(monkeypatch, "g@example.org")
    assert _call("POST", "/api/auth/change-password", {"newPassword": NEW_PASSWORD, **proof}, _session("id-g@example.org")).status_code == 200
    assert _call("PATCH", "/api/users/id-t@example.org", {"password": "temporary-pass-1"}, _session("id-admin@example.org")).status_code == 200

    sent = {(row.toAddress, row.kind) for row in fake.emailmessage.rows}
    assert ("r@example.org", mailer.PASSWORD_CHANGED) in sent
    assert ("g@example.org", mailer.PASSWORD_ADDED) in sent
    assert ("t@example.org", mailer.PASSWORD_CHANGED) in sent
    for row in fake.emailmessage.rows:
        assert row.sealed is None
        assert set(_params(row)) == {"recipientName", "changedAt"}
        rendered = mailer.render(row.kind, _params(row))
        assert "temporary-pass-1" not in rendered.text and NEW_PASSWORD not in rendered.text
        assert "sign you out everywhere" in rendered.text


def test_a_first_password_asks_for_the_second_factor_when_it_is_on(monkeypatch) -> None:
    clock = {"now": T0}
    monkeypatch.setattr(two_factor, "_clock", lambda: clock["now"])
    fake = _fake(monkeypatch, [_account("g@example.org", passwordHash=None, authProvider="GOOGLE")], _admitted("g@example.org"))
    token = _session("id-g@example.org")
    secret = _call("POST", "/api/auth/two-factor/setup", token=token).json()["secret"]
    assert _call("POST", "/api/auth/two-factor/enable", {"code": two_factor.current_totp(secret)}, token).status_code == 200
    clock["now"] += two_factor.PERIOD_SECONDS
    clear_user_cache()
    proof = _google_proof(monkeypatch, "g@example.org")

    missing = _call("POST", "/api/auth/change-password", {"newPassword": NEW_PASSWORD, **proof}, _session("id-g@example.org"))
    assert missing.status_code == 400 and missing.headers["x-two-factor-required"] == "1"
    wrong = _call("POST", "/api/auth/change-password", {"newPassword": NEW_PASSWORD, "twoFactorCode": "000000", **proof}, _session("id-g@example.org"))
    assert wrong.status_code == 400 and wrong.headers["x-two-factor-required"] == "1"
    assert wrong.json()["detail"] == two_factor.WRONG_CODE_DETAIL
    assert _row(fake, "g@example.org").passwordHash is None

    right = _call(
        "POST",
        "/api/auth/change-password",
        {"newPassword": NEW_PASSWORD, "twoFactorCode": two_factor.current_totp(secret), **proof},
        _session("id-g@example.org"),
    )
    assert right.status_code == 200, right.text
    assert _row(fake, "g@example.org").passwordHash is not None


def test_your_own_email_address_is_changed_by_another_administrator(monkeypatch) -> None:
    fake = _fake(monkeypatch, [_account("admin@example.org", "ADMIN"), _account("other@example.org", "ADMIN")], _admitted("admin@example.org", "other@example.org"))
    own = _session("id-admin@example.org")
    refused = _call("PATCH", "/api/users/id-admin@example.org", {"email": "mine@example.org"}, own)
    assert refused.status_code == 403
    assert _row(fake, "admin@example.org").email == "admin@example.org"
    renamed = _call("PATCH", "/api/users/id-admin@example.org", {"name": "A New Name", "email": "ADMIN@example.org"}, own)
    assert renamed.status_code == 200 and renamed.json()["name"] == "A New Name"


def test_a_master_admin_cannot_reset_another_master_admin(monkeypatch) -> None:
    fake = _fake(
        monkeypatch,
        [_account("master@example.org", "MASTER_ADMIN"), _account("deputy@example.org", "MASTER_ADMIN", twoFactorEnabled=True), _account("admin@example.org", "ADMIN")],
        _admitted("master@example.org", "deputy@example.org", "admin@example.org"),
    )
    master = _session("id-master@example.org")
    assert _call("POST", "/api/auth/password-links", {"userId": "id-deputy@example.org"}, master).status_code == 403
    assert _call("PATCH", "/api/users/id-deputy@example.org", {"password": "temporary-pass-2"}, master).status_code == 403
    assert _call("PATCH", "/api/users/id-deputy@example.org", {"mustChangePassword": True}, master).status_code == 403
    assert _call("POST", "/api/users/id-deputy@example.org/sign-out-everywhere", token=master).status_code == 403
    assert _call("DELETE", "/api/users/id-deputy@example.org/two-factor", token=master).status_code == 403
    assert _row(fake, "deputy@example.org").sessionsValidFrom is None
    assert _call("POST", "/api/auth/password-links", {"userId": "id-admin@example.org"}, master).status_code == 201
    assert _call("POST", "/api/users/id-admin@example.org/sign-out-everywhere", token=master).status_code == 200
    assert _call("PATCH", "/api/users/id-deputy@example.org", {"role": "ADMIN"}, master).status_code == 403
    assert _call("PATCH", "/api/users/id-deputy@example.org", {"name": "Renamed"}, master).status_code == 403
    assert _call("DELETE", "/api/users/id-deputy@example.org", token=master).status_code == 403
    deputy = _row(fake, "deputy@example.org")
    assert str(getattr(deputy.role, "value", deputy.role)) == "MASTER_ADMIN" and deputy.name == "Somebody"
    assert _call("PATCH", "/api/users/id-admin@example.org", {"role": "RESEARCHER"}, master).status_code == 200


def _sequence(path: str, email: str, attempts: int = 11) -> list[tuple[int, Any]]:
    return [
        (r.status_code, r.json())
        for r in (_call("POST", path, {"email": email, "password": f"wrong-guess-{n}"}) for n in range(attempts))
    ]


@pytest.mark.parametrize("path", ["/api/auth/login", "/api/datasets/token"])
def test_an_unknown_address_answers_exactly_as_a_real_one_does(monkeypatch, path) -> None:
    _fake(monkeypatch, [_account("real@example.org", "ADMIN")], _admitted("real@example.org"))
    known = _sequence(path, "real@example.org")
    unknown = _sequence(path, "nobody@example.org")
    assert known == unknown
    assert [status for status, _ in known] == [401] * 10 + [429]
    assert _call("POST", path, {"email": "  NoBody@Example.org ", "password": "another-guess"}).status_code == 429


def test_an_unknown_address_spends_a_bcrypt_check_like_a_real_one(monkeypatch) -> None:
    from app.core import security

    checks: list[bytes] = []
    real = security.bcrypt.checkpw
    monkeypatch.setattr(security.bcrypt, "checkpw", lambda pw, hashed: checks.append(hashed) or real(pw, hashed))
    _fake(monkeypatch, [_account("real@example.org")], _admitted("real@example.org"))
    assert _call("POST", "/api/auth/login", {"email": "nobody@example.org", "password": "a-wrong-guess"}).status_code == 401
    assert checks == [security._TIMING_DECOY_HASH.encode()]


def test_a_password_set_with_a_new_address_tells_the_old_address_too(monkeypatch) -> None:
    _mail_on(monkeypatch)
    fake = _fake(
        monkeypatch,
        [_account("admin@example.org", "ADMIN"), _account("t@example.org")],
        _admitted("admin@example.org", "t@example.org"),
    )
    changed = _call(
        "PATCH", "/api/users/id-t@example.org", {"email": "t.new@example.org", "password": "temporary-pass-3"}, _session("id-admin@example.org")
    )
    assert changed.status_code == 200, changed.text
    notices = sorted(row.toAddress for row in fake.emailmessage.rows if row.kind == mailer.PASSWORD_CHANGED)
    assert notices == ["t.new@example.org", "t@example.org"]
    fake.emailmessage.rows.clear()
    assert _call("PATCH", "/api/users/id-t@example.org", {"password": "temporary-pass-4"}, _session("id-admin@example.org")).status_code == 200
    assert [row.toAddress for row in fake.emailmessage.rows] == ["t.new@example.org"]
