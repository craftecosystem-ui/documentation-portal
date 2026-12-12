from __future__ import annotations


from app.services import search_query


def test_parse_sort_allows_only_the_listed_keys_and_directions():
    assert search_query.parse_sort(None) == ("relevance", "desc")
    assert search_query.parse_sort("relevance:desc") == ("relevance", "desc")
    assert search_query.parse_sort("name:desc") == ("name", "desc")
    assert search_query.parse_sort("recorded:asc") == ("recorded", "asc")
    for bad in ("relevance:asc", "size:desc", "added:desc", "name", "name:", ":asc", "name:up", "", 3):
        try:
            search_query.parse_sort(bad)
        except ValueError:
            continue
        raise AssertionError(bad)


def test_an_unlisted_order_never_reaches_sql():
    for bad in (("size", "asc"), ("relevance", "desc"), ("name", "sideways")):
        try:
            search_query.order_by(bad)
        except ValueError:
            continue
        raise AssertionError(bad)
