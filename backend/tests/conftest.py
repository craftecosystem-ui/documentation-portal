import os
import sys
from ipaddress import ip_address
from pathlib import Path
from urllib.parse import urlsplit

BACKEND_ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BACKEND_ROOT))

TEST_AADHAAR_FINGERPRINT_KEY = "test-only-aadhaar-fingerprint-key-not-a-secret-0123"
if not os.environ.get("AADHAAR_FINGERPRINT_KEY"):
    os.environ["AADHAAR_FINGERPRINT_KEY"] = TEST_AADHAAR_FINGERPRINT_KEY


import pytest  # noqa: E402

os.environ.setdefault("QUESTIONNAIRE_V2", "false")
os.environ.setdefault("DATA_EXPLORER_WALK_CACHE", "0")


def _dotenv_database_url() -> str:
    dotenv = BACKEND_ROOT / ".env"
    try:
        lines = dotenv.read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError:
        return ""
    found = ""
    for raw in lines:
        line = raw.strip()
        if line.startswith("DATABASE_URL="):
            found = line.split("=", 1)[1].strip().strip("'\"")
    return found


DATABASE_URL = os.environ.get("DATABASE_URL", "") or _dotenv_database_url()


def is_local_dsn(url: str) -> bool:
    try:
        host = (urlsplit(url).hostname or "").strip().strip("[]").lower()
    except ValueError:
        return False
    if not host:
        return False
    if host == "localhost" or host.endswith(".localhost"):
        return True
    try:
        return ip_address(host).is_loopback
    except ValueError:
        return False


HAS_LOCAL_DATABASE = is_local_dsn(DATABASE_URL)


class RemoteDatabaseRefused(BaseException):
    pass


def _refused_host() -> str:
    try:
        return urlsplit(DATABASE_URL).hostname or "(no host)"
    except ValueError:
        return "(unparseable)"


def _refuse_remote_database_connection(*_args: object, **_kwargs: object) -> None:
    raise RemoteDatabaseRefused(
        "refusing to open a database connection: DATABASE_URL resolves to host "
        f"{_refused_host()!r}, which is not a database on this machine, and these tests create and "
        "delete rows. If this test was meant to skip, its own skip predicate disagrees with "
        "conftest.is_local_dsn."
    )


def _arm_remote_database_refusal() -> bool:
    prisma_module = sys.modules.get("prisma")
    client_class = getattr(prisma_module, "Prisma", None)
    if client_class is None:
        return False
    if getattr(client_class.connect, "__name__", "") != "_refuse_remote_database_connection":
        client_class.connect = _refuse_remote_database_connection
    return True


def pytest_collection_finish(session: pytest.Session) -> None:
    if HAS_LOCAL_DATABASE:
        return
    _arm_remote_database_refusal()


@pytest.fixture(autouse=True)
def _remote_database_refusal_stays_armed() -> None:
    if not HAS_LOCAL_DATABASE:
        _arm_remote_database_refusal()


@pytest.fixture(autouse=True, scope="session")
def _cheap_password_hashes():
    from app.core import security

    security.BCRYPT_ROUNDS = 4


@pytest.fixture(autouse=True)
def _fresh_account_credential_budget():
    from app.scale.rate_limit import reset_account_credential_budget

    reset_account_credential_budget()
    yield


@pytest.fixture(autouse=True)
def _no_report_survives_a_test():
    import sys

    def forget() -> None:
        cached = sys.modules.get("app.services.data_explorer.report_cache")
        if cached is not None:
            cached.CACHE.clear()

    forget()
    yield
    forget()


@pytest.fixture(autouse=True)
def _fresh_aadhaar_legacy_answer():
    from app.services.aadhaar_fingerprint import reset_legacy_pending

    reset_legacy_pending()
    yield


@pytest.fixture(autouse=True)
def _questionnaire_v2_off_unless_a_test_turns_it_on(monkeypatch: pytest.MonkeyPatch):
    try:
        from app.core.config import get_settings

        settings = get_settings()
    except Exception:  # noqa: BLE001
        yield
        return
    monkeypatch.setattr(settings, "questionnaire_v2", False)
    yield


@pytest.fixture(autouse=True)
def _uploads_reach_storage_unless_a_test_says_otherwise(monkeypatch: pytest.MonkeyPatch):
    try:
        from app.api.routes import media
    except Exception:  # noqa: BLE001
        yield
        return
    monkeypatch.setattr(media, "object_exists", lambda _key: True, raising=False)
    yield
