from __future__ import annotations

import asyncio
import logging
import re
from collections import deque
from collections.abc import Awaitable, Callable, Iterable, Mapping
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from enum import Enum
from typing import Any, overload

from app.core.db import db

logger = logging.getLogger(__name__)


USAGE_USER_ID_KEY = "usage_user_id"

USAGE_CONSENT_KEY = "usage_consent_state"

USAGE_CONSENT_BASIS_KEY = "usage_consent_basis"

CLIENT_APP_HEADER = "x-client-app"

CLIENT_APPS: frozenset[str] = frozenset({"web", "android", "api"})

DEFAULT_CLIENT_APP = "api"

UNMATCHED_ROUTE = "<unmatched>"

UNSAFE_ROUTE = "<unsafe>"

USAGE_READ_TEMPLATES: frozenset[str] = frozenset(
    {
        "/usage/me",
        "/usage/me/trail",
        "/usage/routes",
        "/usage/timeline",
        "/usage/latency",
        "/usage/clients",
        "/usage/screens",
        "/usage/collection",
        "/usage/consent",
        "/usage/consent/notice",
        "/usage/consent/withdraw",
        "/usage/accounts/{user_id}/trail",
        "/usage/screen-events",
        "/usage/screen-events/screens",
        "/usage/screen-events/actions",
        "/usage/screen-events/timeline",
    }
)

UNRECORDED_TEMPLATES: frozenset[str] = (
    frozenset({"/health", "/health/ready"}) | USAGE_READ_TEMPLATES
)


FLUSH_ROWS = 200

FLUSH_INTERVAL_SECONDS = 5.0

FLUSH_POLL_SECONDS = 0.25

BUFFER_CEILING = 5_000

FLUSH_MAX_ATTEMPTS = 2

MAX_TEMPLATE_LENGTH = 255

MAX_DURATION_MS = 2_147_483_647


MIN_IDENTIFIED_USERS_FOR_ROUTE = 5

MAX_RANGE_DAYS = 366

RETENTION = timedelta(days=MAX_RANGE_DAYS)

PURGE_INTERVAL = timedelta(days=1)

MAX_TEMPLATES_PER_QUERY = 50



class UsageRuleViolation(ValueError):
    pass



class UsageConsent(str, Enum):
    NOT_RECORDED = "NOT_RECORDED"
    GRANTED = "GRANTED"
    REFUSED = "REFUSED"


class UnaskedCollection(str, Enum):
    NOTHING = "NOTHING"

    ANONYMOUS = "ANONYMOUS"

    ATTRIBUTED = "ATTRIBUTED"


DEFAULT_UNASKED_COLLECTION = UnaskedCollection.ATTRIBUTED

CONSENT_ATTRIBUTE = "usageConsent"

CONSENT_AT_ATTRIBUTE = "usageConsentAt"
CONSENT_BASIS_ATTRIBUTE = "usageConsentBasis"
CONSENT_VERSION_ATTRIBUTE = "usageConsentVersion"


class UsageConsentBasis(str, Enum):
    REQUIRED_AT_SIGN_IN = "REQUIRED_AT_SIGN_IN"

    OFFERED_IN_SETTINGS = "OFFERED_IN_SETTINGS"

    PRETICKED_UNCHANGED = "PRETICKED_UNCHANGED"

    CHOSEN_AT_SIGN_IN = "CHOSEN_AT_SIGN_IN"

    UNANSWERED_DEFAULT = "UNANSWERED_DEFAULT"


CLIENT_BASES: frozenset[UsageConsentBasis] = frozenset(
    {
        UsageConsentBasis.REQUIRED_AT_SIGN_IN,
        UsageConsentBasis.OFFERED_IN_SETTINGS,
        UsageConsentBasis.PRETICKED_UNCHANGED,
        UsageConsentBasis.CHOSEN_AT_SIGN_IN,
    }
)

GRANT_ONLY_BASES: frozenset[UsageConsentBasis] = frozenset(
    {UsageConsentBasis.REQUIRED_AT_SIGN_IN, UsageConsentBasis.PRETICKED_UNCHANGED}
)

NOTICE_VERSION = "2026-12-22.1"

MAX_DEVICE_CLOCK_SKEW = timedelta(minutes=15)


@dataclass(frozen=True, slots=True)
class CollectionPlan:
    record: bool
    attribute: bool
    consent_state: str | None
    reason: str
    consent_basis: str | None = None


def _stored_consent(user: Any) -> UsageConsent | None:
    raw = getattr(user, CONSENT_ATTRIBUTE, None)
    token = str(getattr(raw, "value", raw) or "")
    if not token:
        return UsageConsent.NOT_RECORDED
    try:
        return UsageConsent(token)
    except ValueError:
        logger.warning(
            "usage: account %s carries the unreadable consent %r; nothing about it is recorded",
            getattr(user, "id", "?"),
            token,
        )
        return None


def resolve_consent(user: Any) -> UsageConsent:
    stored = _stored_consent(user)
    return stored if stored is not None else UsageConsent.NOT_RECORDED


def consent_for_collection(user: Any) -> UsageConsent:
    stored = _stored_consent(user)
    return stored if stored is not None else UsageConsent.REFUSED


def stored_basis(user: Any) -> UsageConsentBasis | None:
    raw = getattr(user, CONSENT_BASIS_ATTRIBUTE, None)
    token = str(getattr(raw, "value", raw) or "")
    if not token:
        return None
    try:
        return UsageConsentBasis(token)
    except ValueError:
        logger.warning(
            "usage: account %s carries the unreadable consent basis %r; its rows carry no basis",
            getattr(user, "id", "?"),
            token,
        )
        return None


def counts_as_granted(state: UsageConsent, *, unasked: UnaskedCollection | None = None) -> bool:
    policy = unasked if unasked is not None else DEFAULT_UNASKED_COLLECTION
    if state is UsageConsent.GRANTED:
        return True
    return state is UsageConsent.NOT_RECORDED and policy is UnaskedCollection.ATTRIBUTED


def effective_consent(user: Any) -> UsageConsent:
    state = consent_for_collection(user)
    return UsageConsent.GRANTED if counts_as_granted(state) else state


def collection_plan(
    consent: UsageConsent | None,
    *,
    basis: UsageConsentBasis | None = None,
    unasked: UnaskedCollection | None = None,
) -> CollectionPlan:
    policy = unasked if unasked is not None else DEFAULT_UNASKED_COLLECTION

    if consent is None:
        return CollectionPlan(
            record=True,
            attribute=False,
            consent_state=None,
            reason=(
                "Requests made without signing in are recorded without a name: which screen, "
                "whether it worked and how long it took."
            ),
        )
    state = consent

    if state is UsageConsent.GRANTED:
        return CollectionPlan(
            record=True,
            attribute=True,
            consent_state=UsageConsent.GRANTED.value,
            reason="This account agreed to have its use of the platform recorded.",
            consent_basis=basis.value if basis is not None else None,
        )
    if state is UsageConsent.REFUSED:
        return CollectionPlan(
            record=False,
            attribute=False,
            consent_state=None,
            reason=(
                "This account declined to have its use of the platform recorded, so nothing about "
                "this request is kept, not even without a name."
            ),
        )
    if policy is UnaskedCollection.NOTHING:
        return CollectionPlan(
            record=False,
            attribute=False,
            consent_state=None,
            reason=(
                "Nothing is recorded from accounts that haven't answered yet."
            ),
        )
    if policy is UnaskedCollection.ATTRIBUTED:
        return CollectionPlan(
            record=True,
            attribute=True,
            consent_state=UsageConsent.GRANTED.value,
            reason=(
                "Accounts that haven't answered yet count as agreeing, so their requests are "
                "recorded with their name and marked as not asked yet."
            ),
            consent_basis=UsageConsentBasis.UNANSWERED_DEFAULT.value,
        )
    return CollectionPlan(
        record=True,
        attribute=False,
        consent_state=None,
        reason=(
            "Requests from accounts that haven't answered yet are recorded without a name: which "
            "screen, whether it worked and how long it took."
        ),
    )


def stamp_request(state: Any, user: Any) -> None:
    setattr(state, USAGE_USER_ID_KEY, getattr(user, "id", None))
    setattr(state, USAGE_CONSENT_KEY, consent_for_collection(user))
    setattr(state, USAGE_CONSENT_BASIS_KEY, stored_basis(user))


NOT_RECORDING_WITHDRAWN = CollectionPlan(
    record=False,
    attribute=False,
    consent_state=None,
    reason="This account withdrew, so nothing about this request is kept.",
)


def plan_for_user(user: Any | None) -> CollectionPlan:
    if user is None:
        return collection_plan(None)
    if is_withdrawn(str(getattr(user, "id", "") or "")):
        return NOT_RECORDING_WITHDRAWN
    return collection_plan(consent_for_collection(user), basis=stored_basis(user))


@dataclass(frozen=True, slots=True)
class Withdrawal:
    buffered_dropped: int
    stored_deleted: int
    stored_delete_ran: bool


WithdrawalHook = Callable[[str], Awaitable[int]]

_WITHDRAWAL_HOOKS: list[WithdrawalHook] = []


def register_withdrawal_hook(hook: WithdrawalHook) -> None:
    if hook not in _WITHDRAWAL_HOOKS:
        _WITHDRAWAL_HOOKS.append(hook)


async def _delete_stored(user_id: str) -> tuple[int, bool]:
    deleted = 0
    ran = True
    try:
        deleted += await db.usageevent.delete_many(where={"userId": user_id})
    except Exception as exc:  # noqa: BLE001 - the answer outranks the cleanup
        ran = False
        logger.warning("usage: could not delete the stored requests of %s (%s)", user_id, exc)
    for hook in _WITHDRAWAL_HOOKS:
        try:
            deleted += int(await hook(user_id))
        except Exception as exc:  # noqa: BLE001 - one failed table must not hide the others
            ran = False
            logger.warning(
                "usage: withdrawal hook %s could not delete the rows of %s (%s)",
                getattr(hook, "__qualname__", hook),
                user_id,
                exc,
            )
    return deleted, ran


_next_purge: datetime | None = None


async def purge_expired(*, now: datetime | None = None) -> int:
    global _next_purge
    moment = now or datetime.now(UTC)
    if _next_purge is not None and moment < _next_purge:
        return 0
    _next_purge = moment + PURGE_INTERVAL
    cutoff = moment - RETENTION
    deleted = 0
    try:
        deleted += int(await db.usageevent.delete_many(where={"createdAt": {"lt": cutoff}}))
    except Exception as exc:  # noqa: BLE001
        logger.warning("usage: could not delete requests recorded before %s (%s)", cutoff, exc)
    try:
        deleted += int(await db.screenevent.delete_many(where={"occurredAt": {"lt": cutoff}}))
    except Exception as exc:  # noqa: BLE001
        logger.warning("usage: could not delete screen events from before %s (%s)", cutoff, exc)
    return deleted


async def withdraw(user_id: str) -> Withdrawal:
    _WITHDRAWN.add(user_id)

    before = len(_BUFFER)
    kept = [row for row in _BUFFER if row.get("userId") != user_id]
    _BUFFER.clear()
    _BUFFER.extend(kept)
    dropped = before - len(kept)

    global _RETRY_BATCH
    if _RETRY_BATCH:
        held = len(_RETRY_BATCH)
        _RETRY_BATCH = [row for row in _RETRY_BATCH if row.get("userId") != user_id]
        dropped += held - len(_RETRY_BATCH)

    deleted, ran = await _delete_stored(user_id)
    if not ran:
        logger.warning(
            "usage: withdrew %s from recording and dropped %s buffered row(s), but not every "
            "stored row was deleted; collection has stopped and re-running withdraw() is safe",
            user_id,
            dropped,
        )
    else:
        logger.info(
            "usage: withdrew %s from recording; dropped %s buffered row(s) and deleted %s stored "
            "row(s)",
            user_id,
            dropped,
            deleted,
        )
    return Withdrawal(buffered_dropped=dropped, stored_deleted=deleted, stored_delete_ran=ran)


def is_withdrawn(user_id: str | None) -> bool:
    return bool(user_id) and user_id in _WITHDRAWN


def resume(user_id: str) -> bool:
    was_withdrawn = user_id in _WITHDRAWN
    _WITHDRAWN.discard(user_id)
    if was_withdrawn:
        logger.info(
            "usage: %s has agreed again; this process will record its requests from now on. The "
            "rows deleted by the earlier withdrawal are gone and are not restored",
            user_id,
        )
    return was_withdrawn



def collects() -> list[str]:
    plan = collection_plan(UsageConsent.NOT_RECORDED)
    if not plan.record:
        return [
            "Nothing until you agree. Once you agree, we record which screen you opened, when, "
            "whether it worked and how long it took, with your name attached.",
        ]

    if plan.attribute:
        account = "Your name. Until you answer, you count as agreeing."
    else:
        account = "Your name, only if you agree."

    return [
        "Which screen you opened, and when.",
        "Whether it worked, and how long it took.",
        account,
    ]


def does_not_collect() -> list[str]:
    return [
        "What you type, search or upload.",
        "Which record you opened — only the screen it was on.",
        "Your IP address, or details of your browser or phone.",
    ]


def readable_by() -> dict[str, str]:
    return {
        READER_YOU: "can see your own record, in Settings.",
        READER_ADMINS: "see totals only, never anyone's name.",
        READER_MASTER_ADMIN: "can see one person's history, unless that person withdrew.",
    }


READER_YOU = "You"
READER_ADMINS = "Admins"
READER_MASTER_ADMIN = "The master admin"

READ_ROUTE_READERS: dict[str, str] = {
    "/usage/me": READER_YOU,
    "/usage/me/trail": READER_YOU,
    "/usage/routes": READER_ADMINS,
    "/usage/timeline": READER_ADMINS,
    "/usage/latency": READER_ADMINS,
    "/usage/clients": READER_ADMINS,
    "/usage/screens": READER_ADMINS,
    "/usage/collection": READER_ADMINS,
    "/usage/accounts/{user_id}/trail": READER_MASTER_ADMIN,
}


def retention_note() -> str:
    return (
        "Kept for one year, then deleted. Withdrawing or deleting your account deletes it sooner."
    )


def consent_notice() -> dict[str, Any]:
    return {
        "version": NOTICE_VERSION,
        "title": "Recording how you use this platform",
        "required": True,
        "requiredSentence": (
            "The box at sign-in starts ticked. Untick it to decline; you can sign in either way. "
            "We note whether you left it as it was or changed it."
        ),
        "collects": collects(),
        "doesNotCollect": does_not_collect(),
        "durationCaveat": (
            "It is not how long you waited: it is measured from when your request reaches us until "
            "we answer, and leaves out your connection and your device."
        ),
        "readableBy": readable_by(),
        "withdrawal": {
            "where": "Withdraw any time in Settings.",
            "costsNothing": "Withdrawing does not sign you out or stop you using anything.",
            "does": [
                "Recording stops straight away.",
                "Everything already recorded about you is deleted.",
            ],
            "doesNot": [
                "Your earlier answers stay listed in Settings, with their dates.",
            ],
        },
        "retention": retention_note(),
        "document": "",
    }



def consent_record(user: Any) -> dict[str, Any]:
    at = getattr(user, CONSENT_AT_ATTRIBUTE, None)
    basis = getattr(user, CONSENT_BASIS_ATTRIBUTE, None)
    version = getattr(user, CONSENT_VERSION_ATTRIBUTE, None)
    return {
        "state": resolve_consent(user).value,
        "at": at.isoformat() if isinstance(at, datetime) else None,
        "basis": str(getattr(basis, "value", basis)) if basis else None,
        "version": str(version) if version else None,
    }


def consent_gate(user: Any) -> dict[str, Any]:
    state = resolve_consent(user)
    stored = consent_record(user)
    agreed_version = stored["version"]

    if state is UsageConsent.GRANTED and agreed_version == NOTICE_VERSION:
        required = False
        reason = "You have agreed to the current recording notice."
    elif state is UsageConsent.GRANTED:
        required = True
        reason = (
            "The recording notice has changed since you agreed"
            + (f" to version {agreed_version}" if agreed_version else "")
            + ". Please read it and answer again. Until you do, your earlier answer still applies."
        )
    elif state is UsageConsent.REFUSED:
        required = False
        reason = (
            "You have declined, so nothing about how you use the platform is recorded. Everything "
            "else works as normal, and you can change your answer in Settings at any time."
        )
    elif counts_as_granted(state):
        required = True
        reason = (
            "You haven't answered yet, so you count as agreeing and your use is recorded with your "
            "name. Withdraw any time in Settings."
        )
    else:
        required = True
        reason = (
            "You haven't answered yet. Until you do, nothing recorded carries your name."
        )

    return {
        "state": state.value,
        "required": required,
        "reason": reason,
        "noticeVersion": NOTICE_VERSION,
        "agreedVersion": agreed_version,
        "agreedAt": stored["at"],
        "basis": stored["basis"],
        "answerAt": "POST /api/usage/consent",
        "noticeAt": "GET /api/usage/consent/notice",
    }


CONSENT_WRITABLE_TABLES: frozenset[str] = frozenset({"User", "UsageConsentDecision"})

OBSERVATION_TABLE = "UsageEvent"


class ConsentOperation(str, Enum):
    CREATE = "CREATE"
    UPDATE = "UPDATE"


@dataclass(frozen=True, slots=True)
class ConsentWritePlan:
    table: str
    operation: ConsentOperation
    data: Mapping[str, Any]
    where: Mapping[str, Any] | None = None

    def __post_init__(self) -> None:
        if self.table not in CONSENT_WRITABLE_TABLES:
            raise UsageRuleViolation(
                f"A usage consent may not be written into {self.table}. It is four columns on the "
                f"account and a row in its decision log, and nowhere else — writing it onto "
                f"{OBSERVATION_TABLE} would make the rows collected BEFORE the answer claim it, "
                f"which is the one distinction consentState exists for. Write it to one of "
                f"{', '.join(sorted(CONSENT_WRITABLE_TABLES))}."
            )
        if self.operation is ConsentOperation.UPDATE and not self.where:
            raise UsageRuleViolation(
                "An update must name the single row it changes. Pass where={'id': user_id}."
            )
        if self.operation is ConsentOperation.CREATE and self.where:
            raise UsageRuleViolation("A create names no existing row. Drop the where clause.")


@dataclass(frozen=True, slots=True)
class ConsentDecisionPlans:
    account: ConsentWritePlan
    decision: ConsentWritePlan

    def __iter__(self):
        yield self.account
        yield self.decision


def consent_decision_plans(
    *,
    user_id: str,
    decision: UsageConsent,
    basis: UsageConsentBasis,
    notice_version: str,
    at: datetime,
    recorded_at: datetime | None = None,
    note: str | None = None,
) -> ConsentDecisionPlans:
    account = str(user_id or "").strip()
    if not account:
        raise UsageRuleViolation(
            "Sign in to give your own answer. Nobody can answer for someone else."
        )
    if decision is UsageConsent.NOT_RECORDED:
        raise UsageRuleViolation(
            "NOT_RECORDED is what an account says before anybody has asked, not an answer somebody "
            "can record. Send GRANTED to agree, or REFUSED to decline — REFUSED is also how an "
            "agreement is withdrawn, and it deletes what has already been collected."
        )
    if basis not in CLIENT_BASES:
        raise UsageRuleViolation(
            f"{basis.value} describes an account that has not answered; it is not a way to answer. "
            f"Send one of: {', '.join(sorted(item.value for item in CLIENT_BASES))}."
        )
    if basis in GRANT_ONLY_BASES and decision is not UsageConsent.GRANTED:
        raise UsageRuleViolation(
            f"{basis.value} records an agreement, so it cannot carry {decision.value}. A box unticked "
            f"at sign-in is {UsageConsentBasis.CHOSEN_AT_SIGN_IN.value}; a withdrawal in Settings is "
            f"{UsageConsentBasis.OFFERED_IN_SETTINGS.value}."
        )
    version = str(notice_version or "").strip()[:64]
    if not version:
        raise UsageRuleViolation(
            "A consent must say which version of the notice was on screen. Send the 'version' the "
            "notice endpoint returned — a record that cannot say what was agreed to is worse than "
            "none, because it invites the one claim it cannot support."
        )

    at = _as_utc_moment(at)
    recorded_at = _as_utc_moment(recorded_at)
    if recorded_at is not None and at is not None and recorded_at > at + MAX_DEVICE_CLOCK_SKEW:
        raise UsageRuleViolation(
            f"Your answer couldn't be saved because your device's clock is set in the future "
            f"({recorded_at.isoformat()}). Set the correct date and time on your device, then try "
            f"again."
        )

    answered_at = recorded_at or at
    return ConsentDecisionPlans(
        account=ConsentWritePlan(
            table="User",
            operation=ConsentOperation.UPDATE,
            where={"id": account},
            data={
                CONSENT_ATTRIBUTE: decision.value,
                CONSENT_AT_ATTRIBUTE: answered_at,
                CONSENT_BASIS_ATTRIBUTE: basis.value,
                CONSENT_VERSION_ATTRIBUTE: version,
            },
        ),
        decision=ConsentWritePlan(
            table="UsageConsentDecision",
            operation=ConsentOperation.CREATE,
            data={
                "userId": account,
                "decision": decision.value,
                "basis": basis.value,
                "noticeVersion": version,
                "note": (note or "").strip()[:500] or None,
                "recordedAt": recorded_at,
            },
        ),
    )


@overload
def _as_utc_moment(moment: datetime) -> datetime: ...
@overload
def _as_utc_moment(moment: None) -> None: ...
def _as_utc_moment(moment: datetime | None) -> datetime | None:
    if moment is None or moment.tzinfo is not None:
        return moment
    return moment.replace(tzinfo=UTC)


def _consent_model(table: str) -> Any:
    if table not in CONSENT_WRITABLE_TABLES:
        raise UsageRuleViolation(
            f"There is no usage-consent writer for {table}. A consent is four columns on the "
            f"account and a row in its decision log: {', '.join(sorted(CONSENT_WRITABLE_TABLES))}."
        )
    return {"User": db.user, "UsageConsentDecision": db.usageconsentdecision}[table]


async def apply_consent_plan(plan: ConsentWritePlan) -> Any:
    model = _consent_model(plan.table)
    if plan.operation is ConsentOperation.CREATE:
        return await model.create(data=dict(plan.data))
    return await model.update(where=dict(plan.where or {}), data=dict(plan.data))


@dataclass(frozen=True, slots=True)
class ConsentOutcome:
    account: Any
    decision: UsageConsent
    withdrawal: Withdrawal | None


async def record_consent(
    *,
    user_id: str,
    decision: UsageConsent,
    basis: UsageConsentBasis,
    notice_version: str,
    at: datetime | None = None,
    recorded_at: datetime | None = None,
    note: str | None = None,
) -> ConsentOutcome:
    plans = consent_decision_plans(
        user_id=user_id,
        decision=decision,
        basis=basis,
        notice_version=notice_version,
        at=at if at is not None else datetime.now(UTC),
        recorded_at=recorded_at,
        note=note,
    )
    account = await apply_consent_plan(plans.account)
    await apply_consent_plan(plans.decision)

    withdrawal: Withdrawal | None = None
    if decision is UsageConsent.REFUSED:
        withdrawal = await withdraw(user_id)
    else:
        resume(user_id)
    return ConsentOutcome(account=account, decision=decision, withdrawal=withdrawal)


async def consent_history(user_id: str, *, limit: int = 50) -> list[Any]:
    if not user_id:
        return []
    return await db.usageconsentdecision.find_many(
        where={"userId": user_id},
        order=[{"createdAt": "desc"}, {"id": "desc"}],
        take=max(1, min(int(limit), 200)),
    )


def consent_decision_payload(row: Any) -> dict[str, Any]:
    return {
        "id": getattr(row, "id", None),
        "decision": _enum_token(getattr(row, "decision", None)),
        "basis": _enum_token(getattr(row, "basis", None)),
        "noticeVersion": getattr(row, "noticeVersion", None),
        "note": getattr(row, "note", None),
        "recordedAt": iso_or_none(getattr(row, "recordedAt", None)),
        "createdAt": iso_or_none(getattr(row, "createdAt", None)),
    }


def _enum_token(value: Any) -> str | None:
    if value is None:
        return None
    return str(getattr(value, "value", value))


def iso_or_none(value: Any) -> str | None:
    return value.isoformat() if isinstance(value, datetime) else None


_PLACEHOLDER = r"\{[A-Za-z_][A-Za-z0-9_]*(?::[A-Za-z_]+)?\}"

_HEAD_LITERAL = r"[A-Za-z][A-Za-z0-9._-]*"

_TAIL_LITERAL = r"[A-Za-z0-9._-]+"

_HEAD_TOKEN_RE = re.compile(f"{_PLACEHOLDER}|{_HEAD_LITERAL}")
_TAIL_TOKEN_RE = re.compile(f"{_PLACEHOLDER}|{_TAIL_LITERAL}")

_CUID_RE = re.compile(r"^c[a-z0-9]{20,}$")
_UUID_RE = re.compile(
    r"^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
)
_LONG_HEX_RE = re.compile(r"^[0-9a-fA-F]{16,}$")

_MAX_LITERAL_RUN = 48

_RESERVED_TEMPLATES: frozenset[str] = frozenset({UNMATCHED_ROUTE, UNSAFE_ROUTE})

_KNOWN_TEMPLATES: frozenset[str] = frozenset()

_WARNED_TEMPLATES: set[str] = set()
_MAX_WARNED_TEMPLATES = 200


def register_known_templates(templates: Iterable[str]) -> int:
    global _KNOWN_TEMPLATES
    accepted: set[str] = set()
    for raw in templates:
        try:
            accepted.add(_shape_checked(raw))
        except UsageRuleViolation as exc:
            logger.warning("usage: refused %r from the route allow-list (%s)", raw, exc)
    _KNOWN_TEMPLATES = frozenset(accepted)
    logger.info("usage: route allow-list installed with %s template(s)", len(accepted))
    return len(accepted)


def known_templates() -> frozenset[str]:
    return _KNOWN_TEMPLATES


def _shape_checked(value: str) -> str:
    if not isinstance(value, str):
        raise UsageRuleViolation("A route template must be a string.")
    template = value.strip()
    if not template:
        raise UsageRuleViolation("A route template cannot be empty.")
    if len(template) > MAX_TEMPLATE_LENGTH:
        raise UsageRuleViolation(
            f"A route template may be at most {MAX_TEMPLATE_LENGTH} characters; this one is "
            f"{len(template)}."
        )
    if not template.startswith("/"):
        raise UsageRuleViolation(f"A route template must start with '/'; {template!r} does not.")
    for banned, what in (("?", "a query string"), ("#", "a fragment"), ("%", "percent-encoding")):
        if banned in template:
            raise UsageRuleViolation(
                f"A route template may not contain {what}; {template!r} does. Pass the matched "
                f"route's path_format, never the request path."
            )
    if template == "/":
        return template

    for segment in template.split("/")[1:]:
        if not segment:
            raise UsageRuleViolation(
                f"{template!r} has an empty path segment; a template has no '//' and no trailing "
                f"slash."
            )
        _check_segment(segment, template)
    return template


def _check_segment(segment: str, template: str) -> None:
    pos = 0
    while pos < len(segment):
        pattern = _HEAD_TOKEN_RE if pos == 0 else _TAIL_TOKEN_RE
        match = pattern.match(segment, pos)
        if match is None:
            raise UsageRuleViolation(
                f"{template!r} is not a route template: the segment {segment!r} is or contains "
                f"something that is not a path word or a {{placeholder}}. Pass the matched route's "
                f"path_format, never the request path."
            )
        token = match.group(0)
        if not token.startswith("{"):
            _check_literal(token, segment, template)
        pos = match.end()


def _check_literal(token: str, segment: str, template: str) -> None:
    if len(token) > _MAX_LITERAL_RUN:
        raise UsageRuleViolation(
            f"{template!r} is not a route template: {token!r} is {len(token)} characters, which is "
            f"an identifier and not a path word."
        )
    if _CUID_RE.match(token) or _UUID_RE.match(token) or _LONG_HEX_RE.match(token):
        raise UsageRuleViolation(
            f"{template!r} is not a route template: the segment {segment!r} contains {token!r}, "
            f"which is a record id. Record ids must never be stored here — a table of raw paths is "
            f"a per-designer reading list of other people's fieldwork."
        )


def ensure_route_template(value: str) -> str:
    if isinstance(value, str) and value.strip() in _RESERVED_TEMPLATES:
        return value.strip()
    template = _shape_checked(value)
    if _KNOWN_TEMPLATES and template not in _KNOWN_TEMPLATES:
        raise UsageRuleViolation(
            f"{template!r} is not one of this application's {len(_KNOWN_TEMPLATES)} routes. Only "
            f"templates from the mounted route table may be recorded."
        )
    return template


def is_route_template(value: str) -> bool:
    try:
        ensure_route_template(value)
    except UsageRuleViolation:
        return False
    return True


def normalise_client_app(raw: str | None) -> str:
    if not raw:
        return DEFAULT_CLIENT_APP
    token = raw.strip().lower()
    return token if token in CLIENT_APPS else DEFAULT_CLIENT_APP


def _normalise_method(raw: str | None) -> str:
    if not raw:
        return "?"
    return raw.strip().upper()[:16] or "?"


_BUFFER: deque[dict[str, Any]] = deque(maxlen=BUFFER_CEILING)

_RETRY_BATCH: list[dict[str, Any]] = []
_RETRY_ATTEMPTS = 0

_WITHDRAWN: set[str] = set()

_FLUSH_IN_FLIGHT = False

_DROPPED_TOTAL = 0
_DROPPED_SINCE_REPORT = 0
_WRITTEN_TOTAL = 0
_FAILED_FLUSHES = 0
_ABANDONED_TOTAL = 0


def record_event(
    *,
    route_template: str,
    method: str,
    status_code: int,
    duration_ms: float,
    client_app: str | None = None,
    user_id: str | None = None,
    consent: UsageConsent | None = None,
    consent_basis: UsageConsentBasis | None = None,
    at: datetime | None = None,
) -> bool:
    global _DROPPED_TOTAL, _DROPPED_SINCE_REPORT

    try:
        if is_withdrawn(user_id):
            return False

        plan = collection_plan(consent, basis=consent_basis)
        if not plan.record:
            return False

        try:
            template = ensure_route_template(route_template)
        except UsageRuleViolation as exc:
            _warn_once(route_template, exc)
            template = UNSAFE_ROUTE

        row: dict[str, Any] = {
            "routeTemplate": template,
            "method": _normalise_method(method),
            "statusCode": int(status_code),
            "durationMs": max(0, min(int(duration_ms), MAX_DURATION_MS)),
            "clientApp": normalise_client_app(client_app),
            "userId": user_id if plan.attribute else None,
            "consentState": plan.consent_state,
            "consentBasis": plan.consent_basis,
            "createdAt": at if at is not None else datetime.now(UTC),
        }

        if len(_BUFFER) == BUFFER_CEILING:
            _DROPPED_TOTAL += 1
            _DROPPED_SINCE_REPORT += 1
            if _DROPPED_SINCE_REPORT == 1:
                logger.warning(
                    "usage: the event buffer is full at %s rows and is now dropping the oldest — "
                    "the database is not accepting writes, or is far behind. Rows lost from here "
                    "on are counted and reported at each flush",
                    BUFFER_CEILING,
                )
        _BUFFER.append(row)
        return True
    except Exception as exc:  # noqa: BLE001 - the response is already on the wire; see the docstring
        logger.warning("usage: could not record a %s on %r (%s)", method, route_template, exc)
        return False


def _warn_once(template: Any, exc: Exception) -> None:
    key = str(template)[:MAX_TEMPLATE_LENGTH]
    if key in _WARNED_TEMPLATES:
        return
    if len(_WARNED_TEMPLATES) < _MAX_WARNED_TEMPLATES:
        _WARNED_TEMPLATES.add(key)
    logger.warning(
        "usage: refused %r as a route template and recorded it as %s instead (%s). The caller "
        "should be passing the matched route's path_format",
        key,
        UNSAFE_ROUTE,
        exc,
    )


def buffer_stats() -> dict[str, Any]:
    return {
        "buffered": len(_BUFFER),
        "ceiling": BUFFER_CEILING,
        "retryPending": len(_RETRY_BATCH),
        "written": _WRITTEN_TOTAL,
        "dropped": _DROPPED_TOTAL,
        "abandoned": _ABANDONED_TOTAL,
        "failedFlushes": _FAILED_FLUSHES,
        "withdrawnAccounts": len(_WITHDRAWN),
    }


def reset_buffer() -> None:
    global _RETRY_BATCH, _RETRY_ATTEMPTS, _DROPPED_TOTAL, _DROPPED_SINCE_REPORT
    global _WRITTEN_TOTAL, _FAILED_FLUSHES, _ABANDONED_TOTAL, _FLUSH_IN_FLIGHT
    _BUFFER.clear()
    _RETRY_BATCH = []
    _RETRY_ATTEMPTS = 0
    _WITHDRAWN.clear()
    _WARNED_TEMPLATES.clear()
    _DROPPED_TOTAL = 0
    _DROPPED_SINCE_REPORT = 0
    _WRITTEN_TOTAL = 0
    _FAILED_FLUSHES = 0
    _ABANDONED_TOTAL = 0
    _FLUSH_IN_FLIGHT = False



async def flush() -> int:
    global _FLUSH_IN_FLIGHT, _RETRY_BATCH, _RETRY_ATTEMPTS
    global _WRITTEN_TOTAL, _FAILED_FLUSHES, _ABANDONED_TOTAL, _DROPPED_SINCE_REPORT

    if _FLUSH_IN_FLIGHT:
        return 0

    if _DROPPED_SINCE_REPORT:
        logger.warning(
            "usage: dropped %s event(s) since the last flush because the buffer was at its %s-row "
            "ceiling (%s dropped in this process so far)",
            _DROPPED_SINCE_REPORT,
            BUFFER_CEILING,
            _DROPPED_TOTAL,
        )
        _DROPPED_SINCE_REPORT = 0

    if _RETRY_BATCH:
        batch = _RETRY_BATCH
        _RETRY_BATCH = []
    else:
        _RETRY_ATTEMPTS = 0
        batch = [_BUFFER.popleft() for _ in range(min(FLUSH_ROWS, len(_BUFFER)))]

    if not batch:
        return 0

    if _WITHDRAWN:
        batch = [row for row in batch if row.get("userId") not in _WITHDRAWN]
        if not batch:
            return 0

    _FLUSH_IN_FLIGHT = True
    try:
        written = await db.usageevent.create_many(data=batch)
        _WRITTEN_TOTAL += written
        _RETRY_ATTEMPTS = 0
        return written
    except Exception as exc:  # noqa: BLE001 - see the docstring: the response is long gone
        _FAILED_FLUSHES += 1
        _RETRY_ATTEMPTS += 1
        if _RETRY_ATTEMPTS >= FLUSH_MAX_ATTEMPTS:
            _ABANDONED_TOTAL += len(batch)
            _RETRY_ATTEMPTS = 0
            logger.warning(
                "usage: could not write %s event(s) after %s attempt(s) (%s); abandoning them so "
                "the buffer keeps draining. %s event(s) abandoned in this process so far",
                len(batch),
                FLUSH_MAX_ATTEMPTS,
                exc,
                _ABANDONED_TOTAL,
            )
        else:
            _RETRY_BATCH = batch
            logger.warning(
                "usage: could not write %s event(s) (%s); holding them for one more attempt",
                len(batch),
                exc,
            )
        return 0
    finally:
        _FLUSH_IN_FLIGHT = False


async def flush_all() -> int:
    remaining = len(_BUFFER) + len(_RETRY_BATCH)
    statements = remaining // FLUSH_ROWS + 2
    written = 0
    for _ in range(statements):
        if not _BUFFER and not _RETRY_BATCH:
            break
        before = len(_BUFFER) + len(_RETRY_BATCH)
        wrote = await flush()
        written += wrote
        if wrote == 0 and len(_BUFFER) + len(_RETRY_BATCH) >= before:
            break
    if written:
        logger.info("usage: flushed %s event(s) on shutdown", written)
    return written


async def run_flush_worker() -> None:
    logger.info(
        "usage: flusher started — up to %s rows per statement, at least every %.1fs, ceiling %s",
        FLUSH_ROWS,
        FLUSH_INTERVAL_SECONDS,
        BUFFER_CEILING,
    )
    elapsed = 0.0
    while True:
        await asyncio.sleep(FLUSH_POLL_SECONDS)
        elapsed += FLUSH_POLL_SECONDS
        due = elapsed >= FLUSH_INTERVAL_SECONDS
        if not due and len(_BUFFER) < FLUSH_ROWS and not _RETRY_BATCH:
            continue
        elapsed = 0.0
        try:
            await flush()
        except Exception:
            logger.exception("Usage event flusher failed")
