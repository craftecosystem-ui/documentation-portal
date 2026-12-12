import re

from app.services.datareport import i18n

FORBIDDEN = set("[]:*?/\\")
PLACEHOLDER = re.compile(r"\{[a-zA-Z_]+(?::[^}]*)?\}")
WRITER_SHEET_TEXT = {"sheet.banner_download", "sheet.empty", "sheet.back"}

def test_hindi_has_every_english_key():
    assert i18n.missing_keys("hi") == []
    assert i18n.extra_keys("hi") == []


def test_placeholders_match():
    en, hi = i18n.strings("en"), i18n.strings("hi")
    bad = [
        k for k in en if sorted(PLACEHOLDER.findall(en[k])) != sorted(PLACEHOLDER.findall(hi[k]))
    ]
    assert bad == []
    excel_codes = [k for k in en if k.startswith("print.") and en[k].count("&") != hi[k].count("&")]
    assert excel_codes == []


def test_sheet_names_are_valid_excel_names():
    for locale in i18n.LOCALES:
        table = i18n.strings(locale)
        names = {
            k: v for k, v in table.items() if k.startswith("sheet.") and k not in WRITER_SHEET_TEXT
        }
        for key, name in names.items():
            assert 0 < len(name) <= 31, (locale, key, name)
            assert not FORBIDDEN & set(name), (locale, key, name)
            assert not name.startswith("'") and not name.endswith("'"), (locale, key)
            assert name.lower() != "history", (locale, key)
    en, hi = i18n.strings("en"), i18n.strings("hi")
    by_hindi: dict[str, set[str]] = {}
    for key in en:
        if key.startswith("sheet.") and key not in WRITER_SHEET_TEXT:
            by_hindi.setdefault(hi[key].casefold(), set()).add(en[key].casefold())
    assert {h: e for h, e in by_hindi.items() if len(e) > 1} == {}
