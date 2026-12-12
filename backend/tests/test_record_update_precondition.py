import ast
import inspect
import textwrap
from datetime import UTC, datetime

import pytest
from fastapi import HTTPException


def _record(updated_at: datetime | None):
    class _Row:
        def __init__(self):
            self.updatedAt = updated_at

    return _Row()


def test_a_stale_precondition_is_a_409_carrying_one_quotable_sentence_and_both_times():
    from app.services.records import assert_expected_updated_at

    stored = datetime(2026, 9, 13, 12, 0, 0, tzinfo=UTC)
    expected = datetime(2026, 9, 13, 10, 0, 0, tzinfo=UTC)

    with pytest.raises(HTTPException) as conflict:
        assert_expected_updated_at(_record(stored), expected)

    assert conflict.value.status_code == 409
    detail = conflict.value.detail
    assert detail["code"] == "record_changed"
    assert detail["message"] == "Someone else changed this record after this edit was composed."
    assert detail["expectedUpdatedAt"] == expected.isoformat()
    assert detail["currentUpdatedAt"] == stored.isoformat()


def _route_functions():
    from app.api.routes import artisans, processes, products, tools, workshops

    return (
        ("artisans", artisans.update_artisan),
        ("products", products.update_product),
        ("tools", tools.update_tool),
        ("processes", processes.update_process),
        ("workshops", workshops.update_workshop),
    )


def _call_line_numbers(route, name: str) -> list[int]:
    tree = ast.parse(textwrap.dedent(inspect.getsource(route)))
    return [
        node.lineno
        for node in ast.walk(tree)
        if isinstance(node, ast.Call)
        and getattr(node.func, "attr", getattr(node.func, "id", None)) == name
    ]


@pytest.mark.parametrize(("module", "route"), _route_functions())
def test_every_update_route_takes_the_key_out_of_the_body(module, route):
    assert len(_call_line_numbers(route, "take_expected_updated_at")) == 1, (
        f"{module}.{route.__name__} does not pop the precondition exactly once"
    )
    assert len(_call_line_numbers(route, "assert_expected_updated_at")) == 1


@pytest.mark.parametrize(("module", "route"), _route_functions())
def test_every_update_route_asks_before_it_writes_the_audit_row(module, route):
    asked = _call_line_numbers(route, "assert_expected_updated_at")[0]
    writes = _call_line_numbers(route, "guard_record_edit") + _call_line_numbers(
        route, "record_revision"
    )
    assert writes, f"{module}.{route.__name__} writes no audit row at all — has it been rewritten?"
    assert asked < min(writes), (
        f"{module}.{route.__name__} asks the precondition AFTER an audit row is committed. A refused "
        "edit would leave a permanent RecordRevision claiming a change that never happened."
    )
