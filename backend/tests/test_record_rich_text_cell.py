from app.services.record_fields import cell


def test_plain_text_and_brace_led_prose_are_left_alone() -> None:
    assert cell("  plain answer ") == "plain answer"
    assert cell('{"note": "not a document"}') == '{"note": "not a document"}'
    assert cell('{"blocks": broken') == '{"blocks": broken'
    assert cell("{ just a brace") == "{ just a brace"
    assert cell(None) == ""
    assert cell(3) == "3"
