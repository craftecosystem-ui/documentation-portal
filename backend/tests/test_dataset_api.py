import asyncio
from types import SimpleNamespace
from typing import Any

import httpx
import pytest
from fastapi import Depends, FastAPI

from app.api.routes import datasets
from app.core import deps
from app.core.security import create_access_token


def _row(user_id: str, role: str = "ADMIN", **extra: Any) -> SimpleNamespace:
    return SimpleNamespace(
        id=user_id, email=f"{user_id}@example.test", name="Test", role=role, **extra
    )


class _Rows:
    def __init__(self, rows: list[Any]) -> None:
        self.rows = rows
        self.wheres: list[Any] = []

    @staticmethod
    def _after(where: Any) -> str | None:
        if not isinstance(where, dict):
            return None
        gt = (where.get("id") or {}).get("gt") if isinstance(where.get("id"), dict) else None
        if gt:
            return str(gt)
        for clause in where.get("AND") or []:
            found = _Rows._after(clause)
            if found:
                return found
        return None

    async def find_many(
        self, where: Any = None, include: Any = None, take: int | None = None,
        skip: int = 0, order: Any = None, **_: Any
    ) -> list[Any]:
        self.wheres.append(where)
        after = self._after(where)
        rows = [r for r in self.rows if after is None or r.id > after]
        rows = rows[skip:]
        return rows[:take] if take else rows

    async def count(self, where: Any = None, **_: Any) -> int:
        return len(self.rows)

    async def find_unique(self, where: dict, **_: Any) -> Any:
        field, value = next(iter(where.items()))
        return next((r for r in self.rows if getattr(r, field, None) == value), None)


def _app() -> FastAPI:
    application = FastAPI()
    application.include_router(datasets.router, prefix="/api")

    @application.get("/api/session-only")
    async def session_only(user: Any = Depends(deps.get_current_user)):  # pragma: no cover
        return {"id": user.id}

    return application


@pytest.fixture
def api(monkeypatch: pytest.MonkeyPatch):
    class _Stack:
        def __init__(self) -> None:
            self.users: dict[str, Any] = {"admin": _row("admin", "ADMIN")}
            self.tables: dict[str, _Rows] = {}
            self.app = _app()

        def user(self, user_id: str, role: str = "ADMIN", **extra: Any) -> str:
            self.users[user_id] = _row(user_id, role, **extra)
            return user_id

        def table(self, delegate: str, rows: list[Any]) -> _Rows:
            stub = _Rows(rows)
            self.tables[delegate] = stub
            return stub

        def token(self, user_id: str, *, scope: str | None = None, role_claim: str | None = None) -> str:
            claims: dict[str, Any] = {}
            if scope:
                claims["scope"] = scope
            if role_claim:
                claims["role"] = role_claim
            return create_access_token(subject=user_id, extra_claims=claims or None)

        def request(self, method: str, path: str, *, token: str | None = None, **kw: Any):
            async def run():
                transport = httpx.ASGITransport(app=self.app)
                headers = {"Authorization": f"Bearer {token}"} if token else {}
                async with httpx.AsyncClient(
                    transport=transport, base_url="http://datasets.test"
                ) as client:
                    return await client.request(method, path, headers=headers, **kw)

            return asyncio.run(run())

        def get(self, path: str, *, token: str | None = None):
            return self.request("GET", path, token=token)

    stack = _Stack()

    async def resolve(user_id: str) -> Any:
        return stack.users.get(user_id)

    monkeypatch.setattr(deps, "resolve_user", resolve)

    class _Tables:
        def __getattr__(self, name: str) -> Any:
            if name in stack.tables:
                return stack.tables[name]
            raise AssertionError(f"unexpected database read: db.{name}")

    monkeypatch.setattr(datasets, "db", _Tables())

    class _AdmittedRoster:
        async def find_unique(self, where: dict[str, Any], **_: Any) -> Any:
            return SimpleNamespace(email=where.get("email"), status="ACTIVE")

    from app.services import access_roster

    monkeypatch.setattr(access_roster, "db", SimpleNamespace(accessroster=_AdmittedRoster()))
    deps.clear_user_cache()
    yield stack
    deps.clear_user_cache()


def test_a_dataset_token_opens_the_dataset_api(api) -> None:
    api.table("workshop", [])
    for name in datasets.DATASETS:
        api.table(datasets.DATASETS[name].delegate, [])

    response = api.get("/api/datasets", token=api.token("admin", scope=deps.DATASET_READ_SCOPE))

    assert response.status_code == 200
    assert response.json()["authenticatedAs"] == "admin@example.test"


def test_a_dataset_token_is_refused_by_every_other_route(api) -> None:
    response = api.get("/api/session-only", token=api.token("admin", scope=deps.DATASET_READ_SCOPE))

    assert response.status_code == 403
    assert response.json()["detail"] == "This sign-in can't be used here. Please sign in again."


def test_an_unknown_scope_is_refused_rather_than_ignored(api) -> None:
    response = api.get("/api/session-only", token=api.token("admin", scope="something:else"))

    assert response.status_code == 403


def test_a_non_admin_cannot_reach_the_dataset_api(api) -> None:
    api.user("prof", "PROFESSOR")

    response = api.get("/api/datasets", token=api.token("prof"))

    assert response.status_code == 403
    assert "Admin access required" in response.json()["detail"]


def test_admin_rank_comes_from_the_row_not_the_token_claim(api) -> None:
    api.user("demoted", "RESEARCHER")

    response = api.get(
        "/api/datasets",
        token=api.token("demoted", scope=deps.DATASET_READ_SCOPE, role_claim="MASTER_ADMIN"),
    )

    assert response.status_code == 403


def test_a_missing_token_is_401_not_403(api) -> None:
    assert api.get("/api/datasets").status_code == 401


def _hashed(password: str) -> str:
    from app.core.security import hash_password

    return hash_password(password)


def _account(user_id: str, role: str, password: str) -> SimpleNamespace:
    return SimpleNamespace(
        id=user_id,
        email=f"{user_id}@example.com",
        name="Test",
        role=role,
        passwordHash=_hashed(password),
    )


def test_admin_credentials_mint_a_scoped_token_that_works(api) -> None:
    boss = _account("boss", "ADMIN", "correct-horse-battery")
    api.table("user", [boss])
    for name in datasets.DATASETS:
        api.table(datasets.DATASETS[name].delegate, [])
    api.users["boss"] = boss

    minted = api.request(
        "POST",
        "/api/datasets/token",
        json={"email": "boss@example.com", "password": "correct-horse-battery"},
    )

    assert minted.status_code == 200
    body = minted.json()
    assert body["scope"] == deps.DATASET_READ_SCOPE
    assert body["expiresInMinutes"] > 0
    assert body["account"]["email"] == "boss@example.com"
    assert api.get("/api/datasets", token=body["accessToken"]).status_code == 200


def test_a_non_admin_is_refused_at_issue_time_not_at_first_use(api) -> None:
    api.table("user", [_account("prof", "PROFESSOR", "correct-horse-battery")])

    response = api.request(
        "POST",
        "/api/datasets/token",
        json={"email": "prof@example.com", "password": "correct-horse-battery"},
    )

    assert response.status_code == 403
    assert "Admin access required" in response.json()["detail"]


def test_a_wrong_password_and_an_unknown_account_are_indistinguishable(api) -> None:
    api.table("user", [_account("boss", "ADMIN", "correct-horse-battery")])

    wrong = api.request(
        "POST", "/api/datasets/token",
        json={"email": "boss@example.com", "password": "not-the-password"},
    )
    unknown = api.request(
        "POST", "/api/datasets/token",
        json={"email": "ghost@example.com", "password": "not-the-password"},
    )

    assert wrong.status_code == unknown.status_code == 401
    assert wrong.json()["detail"] == unknown.json()["detail"]


def test_extra_claims_cannot_overwrite_the_subject_or_the_expiry(api) -> None:
    for claim in ("sub", "iat", "exp"):
        with pytest.raises(ValueError, match="reserved"):
            create_access_token(subject="u1", extra_claims={claim: "hijacked"})

    assert create_access_token(subject="u1", extra_claims={"scope": deps.DATASET_READ_SCOPE})


def test_a_google_id_token_is_refused_with_a_reason(api) -> None:
    response = api.request("POST", "/api/datasets/token", json={"googleIdToken": "whatever"})

    assert response.status_code == 422
    assert "email and password" in response.json()["detail"]


def _where(name: str, **kw: Any) -> dict[str, Any]:
    defaults: dict[str, Any] = {
        "workshop_ids": None,
        "created_by": None,
        "updated_since": None,
        "created_since": None,
    }
    defaults.update(kw)
    return datasets._build_where(datasets.DATASETS[name], **defaults)


def test_media_is_owned_by_its_uploader_not_its_creator(api) -> None:
    assert _where("media", created_by="u1")["AND"] == [{"removedAt": None}, {"uploadedById": "u1"}]


def _rows(n: int) -> list[SimpleNamespace]:
    return [SimpleNamespace(id=f"id{i:03d}", name=f"row {i}") for i in range(n)]


def test_the_stream_walks_by_keyset_and_never_by_offset(api) -> None:
    table = api.table("craft", _rows(5))

    async def run() -> list[Any]:
        seen: list[Any] = []
        async for batch in datasets._stream_rows(datasets.DATASETS["crafts"], {}):
            seen.extend(batch)
        return seen

    monkey_batch = datasets.STREAM_BATCH
    try:
        datasets.STREAM_BATCH = 2
        collected = asyncio.run(run())
    finally:
        datasets.STREAM_BATCH = monkey_batch

    assert [r.id for r in collected] == [f"id{i:03d}" for i in range(5)]
    assert _Rows._after(table.wheres[0]) is None
    assert [_Rows._after(w) for w in table.wheres[1:]] == ["id001", "id003"]


def test_ndjson_emits_one_complete_record_per_line_and_declares_the_total(api) -> None:
    api.table("craft", _rows(3))

    response = api.get("/api/datasets/crafts.ndjson", token=api.token("admin"))

    lines = [line for line in response.text.splitlines() if line]
    assert response.headers["x-dataset-total"] == "3"
    assert len(lines) == 3
    import json as _json

    assert [_json.loads(line)["id"] for line in lines] == ["id000", "id001", "id002"]


def _workshop_row(row_id: str, title: str) -> SimpleNamespace:
    return SimpleNamespace(
        id=row_id,
        title=title,
        place="Bagru",
        startDate=None,
        date=None,
        endDate=None,
        description="A workshop",
        notes=None,
        status="APPROVED",
        createdBy=SimpleNamespace(name="Asha"),
        createdAt=None,
        media=[],
    )


def test_the_catalogue_advertises_exactly_the_columns_the_csv_emits(api) -> None:
    api.table("workshop", [_workshop_row("id001", "Block printing")])
    for name in datasets.DATASETS:
        api.table(datasets.DATASETS[name].delegate, api.tables.get(datasets.DATASETS[name].delegate).rows
                  if datasets.DATASETS[name].delegate in api.tables else [])
    token = api.token("admin")

    plan = api.get("/api/datasets", token=token).json()
    advertised = {e["name"]: e["columns"] for e in plan["datasets"]}

    header = api.get("/api/datasets/workshops.csv", token=token).text.splitlines()[0]
    assert advertised["workshops"] == header.split(",")
    assert advertised["workshops"][0] == "ID"
    assert advertised["media"] is None


def _artisan_row() -> SimpleNamespace:
    return SimpleNamespace(
        id="a1",
        name="Ramesh",
        aadhaarNumber="123456789012",
        pehchanCardNumber="PC12345678",
        createdById="someone-else",
    )


def test_identity_numbers_are_masked_by_default(api) -> None:
    api.table("artisan", [_artisan_row()])

    payload = api.get("/api/datasets/artisans", token=api.token("admin")).json()

    assert payload["items"][0]["aadhaarNumber"] == "XXXX XXXX 9012"


def test_a_master_admin_can_ask_for_unmasked_numbers(api) -> None:
    api.user("root", "MASTER_ADMIN")
    api.table("artisan", [_artisan_row()])

    payload = api.get(
        "/api/datasets/artisans?includeIdentityNumbers=true", token=api.token("root")
    ).json()

    assert payload["items"][0]["aadhaarNumber"] == "123456789012"


def test_an_ordinary_admin_cannot_ask_for_unmasked_numbers(api) -> None:
    api.table("artisan", [_artisan_row()])

    response = api.get("/api/datasets/artisans?includeIdentityNumbers=true", token=api.token("admin"))

    assert response.status_code == 403
    assert "Master admin" in response.json()["detail"]
