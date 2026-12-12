from app.services.place_atlas import Precision, resolve_place


def test_what_cannot_be_resolved_says_so():
    assert resolve_place("�").place is None
    assert resolve_place("").place is None
    assert resolve_place(None).place is None
    assert resolve_place("   ").place is None
    assert resolve_place("Somewhere Nobody Listed").place is None


def test_precision_is_never_overstated():
    for text in ("Kappladoddi", "Kutch, Gujrat"):
        resolved = resolve_place(text)
        assert resolved.place is not None
        assert resolved.place.precision is Precision.DISTRICT
