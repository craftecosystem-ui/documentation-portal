from datetime import UTC, datetime


from app.services import naming
from app.services.media_naming import (
    display_filename,
    folder_order,
    unique_display_filename,
    unique_name,
)


class Row:
    def __init__(self, **fields):
        self.id = fields.pop("id", "m1")
        self.originalFilename = fields.pop("originalFilename", "AUD_1_190620261703.m4a")
        self.createdAt = fields.pop("createdAt", datetime(2026, 6, 19, 11, 33, tzinfo=UTC))
        self.recordedAt = fields.pop("recordedAt", None)
        self.recordedTimezone = fields.pop("recordedTimezone", None)
        self.mediaType = fields.pop("mediaType", "AUDIO")
        self.caption = fields.pop("caption", None)
        self.linkedRecordType = fields.pop("linkedRecordType", None)
        self.questionnaireInterviewId = fields.pop("questionnaireInterviewId", None)
        self.extraMetadata = fields.pop("extraMetadata", None)
        for attr in (
            "artisan",
            "craft",
            "workshop",
            "product",
            "tool",
            "questionnaireInterview",
            "location",
        ):
            setattr(self, attr, fields.pop(attr, None))
        assert not fields, f"unknown row fields: {sorted(fields)}"


def take(n, *, minute=33, second=0, **overrides):
    return Row(
        id=f"take{n}",
        originalFilename=f"K_1_ANSWER_00104{n}_1906202611{minute:02d}{second:02d}.m4a",
        createdAt=datetime(2026, 6, 19, 11, minute, second, n, tzinfo=UTC),
        caption="Question audio: K1 What types of waste does the craft produce?",
        linkedRecordType="questionnaire",
        questionnaireInterviewId="iv1",
        **overrides,
    )


def name_folder(rows, **kwargs):
    used: set[str] = set()
    return {
        row.id: unique_display_filename(row, used, position=position, fallback=row.id, **kwargs)
        for position, row in enumerate(folder_order(rows), start=1)
    }


def test_every_name_is_an_ascii_s3_safe_leaf():
    row = Row(originalFilename="गिरीराज.m4a", linkedRecordType="artisan")
    for name in (
        display_filename(row, record_type="Artisan", record_name="गिरीराज प्रसाद छीपा"),
        display_filename(Row(originalFilename="", mediaType="OTHER")),
    ):
        assert name.isascii() and len(name) <= naming.MAX_FILE_NAME, name
        assert " " not in name and "·" not in name


def test_numbering_closes_every_collision_and_ignores_case():
    names = name_folder([take(n) for n in range(1, 7)], record_type="Artisan", record_name="Om")
    assert len({n.lower() for n in names.values()}) == 6
    used: set[str] = set()
    first = unique_name("A_Rekha_Photo_01", ".jpg", used)
    second = unique_name("a_rekha_photo_01", ".jpg", used)
    assert first != second and second.endswith("_2.jpg")


def test_a_long_name_keeps_its_tail_and_its_number():
    long = "गिरीराज प्रसाद छीपा " * 12
    names = name_folder([take(n) for n in range(1, 4)], record_type="Artisan", record_name=long)
    for name in names.values():
        assert len(name) <= naming.MAX_FILE_NAME
        assert "_Recording_K-Q01" in name
    assert names["take2"].endswith("_2.m4a") and names["take3"].endswith("_3.m4a")
