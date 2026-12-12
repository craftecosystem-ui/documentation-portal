

from app.core.roles import CONTENT_ADMIN_ROLES, is_admin, is_content_admin

EXPECTED = frozenset({"ADMIN", "MASTER_ADMIN", "MINISTRY_ADMIN"})


def test_the_server_set_is_the_three_admin_tiers_and_is_admin_is_not_widened() -> None:
    assert EXPECTED == CONTENT_ADMIN_ROLES
    assert is_content_admin({"role": "MINISTRY_ADMIN"})
    assert not is_admin({"role": "MINISTRY_ADMIN"})
    for role in ("CROWDSOURCE_VOLUNTEER", "FIELD_CONTRIBUTOR", "RESEARCHER", "PROFESSOR"):
        assert not is_content_admin({"role": role}), role
