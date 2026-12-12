from __future__ import annotations



from app.api.routes import export

SCHEME = "হ্যালো সরি বাংলা মনোজ কুমার মন্ডল আমি আজকে কলকাতা থেকে এসেছি ।"


def test_a_csv_export_carries_a_byte_order_mark_so_spreadsheets_read_bengali():
    body = f"ID,Scheme\nw1,{SCHEME}\n"
    response = export.csv_response("Workshop_Export.csv", body)
    raw = bytes(response.body)
    assert raw.startswith(b"\xef\xbb\xbf")
    assert raw.decode("utf-8-sig") == body
    assert "charset=utf-8" in response.headers["content-type"]
    assert SCHEME.encode("utf-8") in raw
    again = export.csv_response("Workshop_Export.csv", raw.decode("utf-8"))
    assert bytes(again.body).count(b"\xef\xbb\xbf") == 1
