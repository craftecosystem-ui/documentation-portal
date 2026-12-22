SECRET_USER_FIELDS: tuple[str, ...] = (
    "passwordHash",
    "twoFactorSecret",
    "twoFactorPendingSecret",
    "twoFactorPendingAt",
    "twoFactorRecoveryCodes",
    "twoFactorLastStep",
    "twoFactorFailedAttempts",
    "twoFactorFailureWindowStartedAt",
    "twoFactorLockedUntil",
    "twoFactorLockouts",
    "twoFactorRecoveryFailedAttempts",
    "twoFactorRecoveryWindowStartedAt",
    "twoFactorRecoveryLockedUntil",
    "twoFactorRecoveryLockouts",
    "firstPasswordCodeAttempts",
    "firstPasswordCodeWindowStartedAt",
)

USAGE_CONSENT_FIELDS: tuple[str, ...] = (
    "usageConsent",
    "usageConsentAt",
    "usageConsentBasis",
    "usageConsentVersion",
    "usageConsentDecisions",
)

EMBEDDED_USER_FIELDS: frozenset[str] = frozenset({"id", "name", "email", "role"})

EMBEDDED_USER_MARKER = "authProvider"

HAS_PASSWORD_KEY = "hasPassword"


def public_user(payload: dict, user: object) -> dict:
    for field in SECRET_USER_FIELDS:
        payload.pop(field, None)
    payload[HAS_PASSWORD_KEY] = bool(getattr(user, "passwordHash", None))
    return payload
