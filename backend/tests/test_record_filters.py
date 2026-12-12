import asyncio





class FakeUser:
    def __init__(self, role: str = "CROWDSOURCE", user_id: str = "u1"):
        self.role = role
        self.id = user_id


ADMIN = FakeUser(role="ADMIN", user_id="admin")
VOLUNTEER = FakeUser()


def test_the_download_predicate_still_narrows_below_professor(monkeypatch):
    from app.services import records
    from app.services.records import owned_or_granted_where

    async def _no_scoped_grants(user_id: str) -> tuple[set[str], dict[str, frozenset[str]]]:
        return set(), {}

    monkeypatch.setattr(records, "granted_scopes", _no_scoped_grants)
    records = asyncio.run(owned_or_granted_where(VOLUNTEER))
    assert records["OR"][0] == {"createdById": "u1"}
    assert records["OR"][1]["createdBy"]["is"]["dataAccessAsOwner"]["some"] == {
        "granteeId": "u1",
        "status": "GRANTED",
        "allData": True,
    }

    media = asyncio.run(owned_or_granted_where(VOLUNTEER, owner_field="uploadedById"))
    assert media["OR"][0] == {"uploadedById": "u1"}
    assert "uploadedBy" in media["OR"][1]

    assert asyncio.run(owned_or_granted_where(ADMIN)) == {}


def test_mine_means_mine_at_every_rank():
    from app.services.records import own_rows_where

    assert asyncio.run(own_rows_where(VOLUNTEER)) == {"createdById": "u1"}
    assert asyncio.run(own_rows_where(ADMIN)) == {"createdById": "admin"}
    assert asyncio.run(own_rows_where(ADMIN, owner_field="uploadedById")) == {"uploadedById": "admin"}
