from decimal import Decimal

import pytest
from pydantic import ValidationError

from app.schemas.records import ProductCreate, ProductUpdate, ToolUpdate


def _bounded_measures(schema) -> list[str]:
    found = []
    for name, field in schema.model_fields.items():
        if "Decimal" not in str(field.annotation):
            continue
        if any(getattr(meta, "ge", None) is not None for meta in field.metadata):
            found.append(name)
    return found


PRODUCT_MEASURES = _bounded_measures(ProductCreate)
_PRODUCT_BODY = {
    "craftName": "Bandhani",
    "place": "Bhuj",
    "artisanName": "A. Khatri",
    "productName": "Odhani",
    "location": {"latitude": 23.24, "longitude": 69.66, "state": "Gujarat", "district": "Kachchh"},
}
@pytest.mark.parametrize("column", PRODUCT_MEASURES)
def test_a_negative_product_measurement_is_refused_by_name(column):
    with pytest.raises(ValidationError) as refusal:
        ProductCreate(**{**_PRODUCT_BODY, column: Decimal("-1")})

    assert column in {str(error["loc"][0]) for error in refusal.value.errors()}


def test_the_bound_is_on_update_too_and_that_is_a_behaviour_change():
    with pytest.raises(ValidationError):
        ToolUpdate(heightInches=Decimal("-0.5"))
    with pytest.raises(ValidationError):
        ProductUpdate(sellingPrice=Decimal("-1"))
    assert ToolUpdate(remarks="Rehandled in 2019").remarks == "Rehandled in 2019"
