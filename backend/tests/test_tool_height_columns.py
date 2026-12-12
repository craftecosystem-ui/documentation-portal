from decimal import Decimal

from app.services.record_fields import sheet_columns, sheet_row


class _Tool:
    def __init__(self, **columns):
        self.__dict__.update(columns)

    def __getattr__(self, name):
        return None


def _cell(tool, label: str) -> str:
    columns = sheet_columns("tool")
    return sheet_row("tool", tool)[columns.index(label)]


def test_height_and_height_inches_are_two_separate_cells():
    tool = _Tool(
        toolkitName="Dyeing vat",
        height=Decimal("14"),
        lengthInches=Decimal("10"),
        breadthInches=Decimal("4"),
        heightInches=Decimal("6"),
    )

    assert _cell(tool, "Height (cm)") == "14"
    assert _cell(tool, "Dimensions (LxBxH in)") == "10 x 4 x 6"
