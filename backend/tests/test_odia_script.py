from __future__ import annotations

import pytest

from app.core.odia_script import apply_to_result, has_devanagari, to_odia

SCRIBE_TURN = (
    "अ, तो madam, अ, आपणां केबे "
    "कामु पाइन केबे "
    "बाहरकु माने "
    "स्थानान्तरित "
    "होईछन्ति craft पाइन?"
)
ODIA_TURN = (
    "ଅ, ତୋ madam, ଅ, ଆପଣାଂ କେବେ "
    "କାମୁ ପାଇନ କେବେ "
    "ବାହରକୁ ମାନେ "
    "ସ୍ଥାନାନ୍ତରିତ "
    "ହୋଈଛନ୍ତି craft ପାଇନ?"
)


def test_the_production_turn_becomes_odia_script() -> None:
    assert SCRIBE_TURN.startswith("अ, तो madam")
    out = to_odia(SCRIBE_TURN)
    assert out == ODIA_TURN
    assert out.startswith("ଅ, ତୋ madam, ଅ, ଆପଣାଂ")
    assert not has_devanagari(out)
    assert any(0x0B00 <= ord(c) <= 0x0B7F for c in out)
    assert "madam" in out and "craft" in out and out.endswith("?")


@pytest.mark.parametrize(
    ("source", "expected"),
    [
        ("ड़", "ଡ଼"),
        ("ढ़", "ଢ଼"),
        ("ड़", "ଡ଼"),
        ("ढ़", "ଢ଼"),
        ("य़", "ୟ"),
        ("य़", "ୟ"),
        ("क़ख़ग़ज़फ़", "କଖଗଜଫ"),
        ("ज़", "ଜ"),
        ("ॐ", "ଓଁ"),
        ("। ॥", "। ॥"),
        ("०१२३४५६७८९", "୦୧୨୩୪୫୬୭୮୯"),
        ("कॅ", "କେ"),
        ("डॉक्टर", "ଡକ୍ଟର"),
        ("ऑफिस", "ଅଫିସ"),
        ("ऍ", "ଏ"),
        ("क्‍ष", "କ୍‍ଷ"),
        ("क्‌ष", "କ୍‌ଷ"),
        ("व", "ବ"),
        ("य", "ୟ"),
        ("ऱऴऩ", "ରଳନ"),
        ("ॕॖॗ", "େୁୂ"),
        ("॰ॱॲ", ".ଅ"),
        ("ॳॴॵॶॷ", "ଏଏଔଉଊ"),
        ("॒॑॓॔ॽ", ""),
    ],
)
def test_the_exceptions(source: str, expected: str) -> None:
    assert to_odia(source) == expected


def test_it_is_idempotent() -> None:
    once = to_odia(SCRIBE_TURN + " ॐ ड़ डॉ")
    assert to_odia(once) == once


def _result(language: str | None, **extra: object) -> dict[str, object]:
    return {
        "status": "COMPLETED",
        "text": SCRIBE_TURN,
        "formattedTranscript": "Transcript\n\n" + SCRIBE_TURN,
        "languageCode": language,
        "segments": [{"text": SCRIBE_TURN, "startMs": 0, "endMs": 1}],
        "words": [{"text": "तो", "start": 0.0, "end": 0.1}],
        **extra,
    }


def test_results_convert_only_for_odia() -> None:
    odia = _result("or")
    assert apply_to_result(odia)
    assert odia["text"] == ODIA_TURN
    assert odia["formattedTranscript"] == "Transcript\n\n" + ODIA_TURN
    assert odia["segments"][0]["text"] == ODIA_TURN
    assert odia["words"][0]["text"] == "ତୋ"
    assert not apply_to_result(odia)

    hinted = _result(None)
    assert apply_to_result(hinted, "or") and hinted["text"] == ODIA_TURN
    spoken = _result("hi", spokenLanguage="ori")
    assert apply_to_result(spoken) and spoken["text"] == ODIA_TURN

    for hindi in (_result("hi"), _result(None), _result("hi", spokenLanguage="hi"), _result("mr")):
        assert not apply_to_result(hindi, "hi")
        assert hindi["text"] == SCRIBE_TURN and hindi["words"][0]["text"] == "तो"
