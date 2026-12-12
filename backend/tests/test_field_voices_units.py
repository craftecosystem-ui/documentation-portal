from __future__ import annotations

import asyncio
import hashlib
import hmac
import io
import json
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import pytest

from app.services import cross_portal
from app.services.field_voices import (
    contract,
    images,
    items,
    ledger,
    pages,
    people,
    scrub,
    transcripts,
)
from app.services.field_voices.sources import Sources
from app.services.field_voices.stages import StagePlacement

REPO = Path(__file__).resolve().parents[2]
VECTORS = json.loads((REPO / "shared" / "field-voices-scrub-vectors.json").read_text(encoding="utf-8"))
TOKEN = "t" * 40


def _held(spec: dict[str, Any]) -> scrub.HeldBack:
    return scrub.held_back(numbers=spec.get("numbers", []), emails=spec.get("emails", []))


@pytest.mark.parametrize("case", VECTORS["scrub"], ids=lambda c: c["name"])
def test_transcript_text_is_scrubbed_as_the_vectors_say(case: dict[str, Any]) -> None:
    result = scrub.scrub(case["text"], _held(case["held"]))
    assert result.text == case["expected"]
    assert result.counts == case["counts"]


@pytest.mark.parametrize("case", VECTORS["screen"], ids=lambda c: c["name"])
def test_labels_are_scrubbed_like_text_and_nulled_only_when_nothing_is_left(case: dict[str, Any]) -> None:
    assert scrub.label(case["label"], _held(case["held"])) == case["expected"]


@pytest.mark.parametrize("case", VECTORS["identityImage"], ids=lambda c: c["name"])
def test_the_legal_floor_image_pattern_holds_the_vectors(case: dict[str, Any]) -> None:
    assert scrub.identity_image(case["text"]) is case["identity"]


@pytest.mark.parametrize(
    ("caption", "filename", "identity"),
    [
        ("Aadhar card front", None, True),
        (None, "IMG_voter_id.jpg", True),
        ("Signature of the artisan", None, True),
        ("Consent form", None, True),
        ("Pehchan card", None, True),
        ("Bank passbook first page", None, True),
        ("Bank account details", None, True),
        ("Cancelled cheque", None, True),
        ("UPI QR for payment", None, True),
        ("Thumb impression on the register", None, True),
        ("Fingerprint scan", None, True),
        ("Indigo dabu table runner", "IMG_0001.jpg", False),
        ("Portrait of Ismail at his workshop", None, False),
        ("Dyeing cloth at the riverbank", None, False),
        ("Rupinder carving a block", None, False),
        ("Opening ceremony with the officials", None, False),
    ],
)
def test_identity_documents_signatures_and_bank_details_are_the_images_withheld(
    caption: str | None, filename: str | None, identity: bool
) -> None:
    assert scrub.identity_image(caption, filename) is identity


@pytest.mark.parametrize(
    "key",
    [
        "phone", "phoneCountryCode", "Email", "e_mail", "lat", "lng", "village", "placeName", "place",
        "pincode", "aadhaarLast4", "pehchanCardNumber", "dateOfBirth", "gender", "age", "city", "venue",
        "clusterName", "ifsc", "upi", "otp", "bankAccount", "passwordHash", "signatureMediaId",
        "empanelmentNo", "addressLine", "subjectLatitude", "whatsapp", "mobile", "gps", "accuracy",
    ],
)
def test_every_never_sent_key_is_refused_wherever_it_sits(key: str) -> None:
    payload = {"changes": [{"people": [{"area": {key: "x"}}]}]}
    assert contract.forbidden_keys(payload) == [f"changes[0].people[0].area.{key}"]
    with pytest.raises(contract.NeverSent):
        contract.assert_sendable(payload)


def _transcript_item() -> dict[str, Any]:
    area = {"state": "Gujarat", "district": "Kachchh", "stateLgd": 24, "districtLgd": 449}
    return {
        "state": "LIVE", "id": "cm1", "revision": "0" * 32, "updatedAt": "2026-11-17T12:00:00.000001Z",
        "recordingId": "cmr", "mediaType": "AUDIO", "recordedAt": "2026-03-14T10:22:00+05:30", "durationMs": 1,
        "crafts": [{"id": "c", "slug": "Kutch-Ajrakh", "code": "ajrakh", "name": "Ajrakh Print of Kutch"}],
        "workshop": {"kind": "WORKSHOP", "id": "w", "code": None, "title": None, "startsOn": "2026-03-12",
                     "endsOn": None, "area": area},
        "session": {"id": "s", "title": None, "date": "2026-03-14", "purpose": "FIRST_SITTING",
                    "questionnaire": {"id": "q", "title": "Craft documentation questionnaire"}},
        "topics": [{"sectionId": "x", "sectionCode": "C", "sectionTitle": "Process", "questionId": "y",
                    "questionCode": "C-Q03", "question": "How?"}],
        "stage": {"key": "SKETCH_REVIEW", "title": "Sketch Review", "entity": "sketchReview",
                  "entityLabel": "Sketch reviews", "rowId": "r", "rowLabel": None, "field": "voiceFeedback",
                  "fieldLabel": "Voice feedback"},
        "record": {"kind": "PRODUCT", "id": "p", "name": "Ajrakh stole", "localName": None},
        "area": area,
        "people": [{"id": "a", "kind": "ARTISAN", "name": "N", "localName": None, "yearsInCraft": 31,
                    "area": area, "samePersonIn": [{"portal": "DESIGNER", "id": "b"}], "mergedIds": []}],
        "speakers": [{"key": "speaker_0", "label": "N", "role": "ARTISAN", "personId": "a"}],
        "transcript": {"source": "TURNS", "version": 2, "languages": ["gu"], "detectedLanguage": "gu",
                       "segments": [{"id": "t", "position": 0, "speakerKey": "speaker_0", "startMs": 0,
                                     "endMs": 1, "language": "gu", "text": "x", "textSource": "EDITED",
                                     "english": "x", "englishSource": "ORIGINAL", "scrubbed": ["NUMBER"]}],
                       "english": None},
        "scrubbing": items.scrubbing_block({"NUMBER": 2}, ["session.title"]),
    }


def _image_item() -> dict[str, Any]:
    return {
        "state": "LIVE", "id": "cmi", "revision": "0" * 32, "updatedAt": "2026-11-17T12:00:01.000003Z",
        "takenAt": "2026-06-24T11:40:00+05:30", "caption": "Second prototype", "artisanLinked": True,
        "crafts": [{"id": "c", "slug": "Bagru-Hand-Block-Print", "code": None, "name": "Bagru Hand Block Print"}],
        "belongsTo": [
            {"kind": "DESIGN_STAGE", "stage": {"key": "PROTOTYPE_DEVELOPMENT", "title": "Prototype Development"},
             "entity": {"key": "prototype", "label": "Prototypes"}, "row": {"id": "cme", "label": None},
             "field": {"key": "prototypePhotos", "label": "Prototype photographs"}, "prototypeId": "cme"},
            {"kind": "PRODUCT", "id": "p", "name": None, "localName": None, "productType": "FINISHED_GOOD"},
            {"kind": "TOOL", "id": "t", "name": "Block", "localName": None, "englishName": None},
            {"kind": "PROCESS", "id": "pr", "name": "Dabu", "productId": "p"},
            {"kind": "PROCESS_STEP", "id": "st", "processId": "pr", "process": "Dabu", "name": "Mud", "order": 1},
            {"kind": "CRAFT"},
            {"kind": "ARTISAN", "id": "a", "name": "Ismail", "localName": None},
            {"kind": "SESSION", "id": "s", "name": "Interview at Dhamadka"},
            {"kind": "WORKSHOP", "id": "w", "name": "Ajrakh documentation visit"},
            {"kind": "DESIGN_WORKSHOP", "id": "d", "name": "Hand block printing design workshop"},
            {"kind": "DESIGNER", "id": "u", "name": "Meera"},
        ],
        "workshop": None,
        "people": [],
        "credits": [{"personId": "a", "as": "ARTISAN"}, {"personId": "u", "as": "DESIGNER"}],
        "permission": {"statement": contract.PERMISSION_STATEMENT, "rightsHolder": "IIT", "licence": None},
        "image": {"url": "https://x/field-voices/a.jpg", "expiresAt": "2026-11-18T02:15:03Z",
                  "mimeType": "image/jpeg", "width": 2400, "height": 1600, "bytes": 1, "sha256": "a"},
        "scrubbing": items.scrubbing_block({}, []),
    }


def test_the_contract_shapes_carry_no_never_sent_key() -> None:
    assert contract.forbidden_keys(_transcript_item()) == []
    assert contract.forbidden_keys(_image_item()) == []


@pytest.mark.parametrize(
    "mutate",
    [
        lambda c: c[:-1] + ("0" if c[-1] != "0" else "1"),
        lambda c: "x" + c,
        lambda c: c.split(".")[0],
        lambda c: "",
        lambda c: c + "a" * 600,
    ],
)
def test_a_cursor_the_portal_did_not_issue_is_refused(mutate: Any) -> None:
    cursor = ledger.encode_cursor(TOKEN, stream="transcripts", view="all", stamp="2026-11-17T12:00:00.000001Z", item_id="a")
    with pytest.raises(ledger.UnknownCursor):
        ledger.decode_cursor(TOKEN, mutate(cursor), stream="transcripts", view="all")


def test_a_cursor_for_another_stream_view_or_token_is_refused() -> None:
    cursor = ledger.encode_cursor(TOKEN, stream="transcripts", view="all", stamp="2026-11-17T12:00:00.000001Z", item_id="a")
    for stream, view, token in (("images", "all", TOKEN), ("transcripts", "gone", TOKEN), ("transcripts", "all", "u" * 40)):
        with pytest.raises(ledger.UnknownCursor):
            ledger.decode_cursor(token, cursor, stream=stream, view=view)


def _row(i: int, state: str = "LIVE", payload: dict[str, Any] | None = None) -> dict[str, Any]:
    return {
        "itemId": f"cm{i:03d}", "state": state, "revision": "r" * 32 if state == "LIVE" else None,
        "reason": None if state == "LIVE" else "DELETED", "successorId": None,
        "payload": json.dumps(payload or {"id": f"cm{i:03d}", "text": "x"}) if state == "LIVE" else None,
        "copyKey": None, "stamp": f"2026-11-17T12:00:00.{i:06d}Z",
    }


class _Client:
    def __init__(self, rows: list[dict[str, Any]]) -> None:
        self.rows = rows
        self.calls: list[tuple[Any, ...]] = []

    async def query_raw(self, sql: str, *args: Any) -> list[dict[str, Any]]:
        self.calls.append((sql, *args))
        return self.rows


def test_a_page_with_a_never_sent_key_is_refused_before_it_is_signed() -> None:
    client = _Client([_row(1, payload={"id": "cm001", "village": "x"})])
    with pytest.raises(contract.NeverSent):
        asyncio.run(pages.page(client, portal="DESIGNER", token=TOKEN, stream="transcripts", view=None, cursor=None))


def _jpeg_with_metadata() -> bytes:
    from PIL import Image

    image = Image.new("RGB", (3000, 1000), (200, 30, 30))
    exif = Image.Exif()
    exif[0x0112] = 6
    exif[0x010F] = "Camera Maker"
    exif[0x8825] = {1: "N", 2: (26.0, 55.0, 12.0)}
    buffer = io.BytesIO()
    image.save(buffer, format="JPEG", exif=exif, icc_profile=b"\x00" * 128, comment=b"Bagru 302012")
    return buffer.getvalue()


def test_the_neutral_copy_is_upright_small_and_carries_no_metadata() -> None:
    from PIL import Image

    made = images.neutral_copy(_jpeg_with_metadata())
    assert (made.ext, made.mime_type) == ("jpg", "image/jpeg")
    assert (made.width, made.height) == (800, 2400)
    assert len(made.data) <= images.MAX_COPY_BYTES
    assert made.sha256 == hashlib.sha256(made.data).hexdigest()
    with Image.open(io.BytesIO(made.data)) as copy:
        assert copy.size == (800, 2400)
        assert not copy.getexif()
        assert "icc_profile" not in copy.info
        assert "exif" not in copy.info
        assert "comment" not in copy.info
        assert not any(key.lower().startswith(("xmp", "iptc")) for key in copy.info)
    assert b"Camera Maker" not in made.data and b"Bagru" not in made.data
    assert made.meta() == {"mimeType": "image/jpeg", "width": 800, "height": 2400, "bytes": len(made.data), "sha256": made.sha256}


def test_a_source_pillow_cannot_open_or_too_large_is_not_listed(monkeypatch: pytest.MonkeyPatch) -> None:
    with pytest.raises(images.Undecodable):
        images.neutral_copy(b"not an image")
    monkeypatch.setattr(images, "MAX_SOURCE_PIXELS", 100)
    from PIL import Image

    buffer = io.BytesIO()
    Image.new("RGB", (20, 20)).save(buffer, format="JPEG")
    with pytest.raises(images.Undecodable):
        images.neutral_copy(buffer.getvalue())


def _directory() -> people.Directory:
    directory = people.Directory(portal="DESIGNER", survivors={"old": "a1"})
    directory.artisans["a1"] = people.ArtisanFacts(
        id="a1", name="Ismail Khatri", local_name=None, craft_id="c1", state="Gujarat", district="Kachchh",
        craft_start="1995-03-01T00:00:00+00:00", experience_years=None,
        numbers=("9876501234",), emails=("ismail@example.net",),
    )
    directory.users["u1"] = people.UserFacts(id="u1", name="Researcher One", local_name=None, role="RESEARCHER")
    return directory


def _session_take(sources: Sources, media_id: str, text: str, **media: Any) -> None:
    sources.media[media_id] = {
        "id": media_id, "mediaType": "AUDIO", "status": "SUBMITTED", "removedAt": None,
        "transcriptText": text, "transcriptLanguage": "gu", "transcriptEditedAt": None, "linkedRecordType": None,
        "linkedRecordId": None, "craftId": "c3", "artisanId": None, "workshopId": None, "productId": None,
        "toolId": None, "questionnaireInterviewId": "i1", "recordedAt": "2026-03-14T04:52:00+00:00",
        "recordedTimezone": None, **media,
    }
    sources.sessions["i1"] = {"id": "i1", "title": "Interview_2026-03-14_Dhamadka-Kachchh_Ajrakh",
                              "sessionDate": "2026-03-14", "workshopId": None, "questionnaireId": "f1",
                              "questionnaireTitle": "Craft documentation", "deletedAt": None, "mergedIntoId": None,
                              "state": "Gujarat", "district": "Kachchh"}


def test_a_take_that_answers_an_identity_question_is_listed_with_its_numbers_scrubbed() -> None:
    sources = _sources()
    _session_take(sources, "m6", "**Ismail:** My number is 98765 01234 and my Aadhaar is 1234 5678 9012.")
    rows = transcripts.TranscriptRows()
    rows.recordings["m6"] = {"id": "r6", "mediaFileId": "m6", "capturedAt": "2026-03-14T04:52:00+00:00",
                             "durationMs": 40_000, "removedAt": None, "successor": None}
    rows.targets["r6"] = [{"recordingId": "r6", "sectionId": "s9", "questionId": "q9", "sectionCode": "RESP",
                           "sectionTitle": "Respondent Information", "prompt": "Your phone number",
                           "displayCode": "RESP-Q08", "questionCode": "CTW2.RESP.08"}]
    rows.subjects["r6"] = ["a1"]
    batch = transcripts.Batch(sources, rows, _directory(), {}, {}, set())
    outcome = transcripts.build(batch, "m6")
    assert outcome.payload is not None, outcome
    assert [s["text"] for s in outcome.payload["transcript"]["segments"]] == [
        "My number is [number] and my Aadhaar is [number]."
    ]
    assert outcome.payload["topics"][0]["question"] == "Your phone number"
    assert outcome.payload["topics"][0]["sectionCode"] == "RESP"
    assert [p["name"] for p in outcome.payload["people"]] == ["Ismail Khatri"]
    assert outcome.payload["people"][0]["craft"] == {"id": "c2", "slug": "New", "code": "new", "name": "New"}


def test_a_take_filed_on_a_product_and_a_tool_holds_back_the_records_artisans_numbers() -> None:
    sources = _sources()
    _session_take(sources, "m10", "**A:** The tool maker's card is TL-88-12 and the printer's is PR-71-45.",
                  questionnaireInterviewId=None, productId="p1", toolId="t1")
    directory = _directory()
    for artisan_id, number in (("a2", "TL-88-12"), ("a3", "PR-71-45")):
        directory.artisans[artisan_id] = people.ArtisanFacts(
            id=artisan_id, name=f"Artisan {artisan_id}", local_name=None, craft_id=None, state="Gujarat",
            district="Kachchh", craft_start=None, experience_years=None, numbers=(number,), emails=(),
        )
    rows = transcripts.TranscriptRows()
    facts = transcripts._facts(sources, rows, "m10", {})
    assert transcripts._linked_artisans(sources, rows, facts) == ([], ["a1", "a2", "a3"])
    batch = transcripts.Batch(sources, rows, directory, {}, {}, set())
    outcome = transcripts.build(batch, "m10")
    assert outcome.payload is not None, outcome
    assert [s["text"] for s in outcome.payload["transcript"]["segments"]] == [
        "The tool maker's card is [number] and the printer's is [number]."
    ]
    assert outcome.payload["record"]["kind"] == "PRODUCT"
    subjects = transcripts.subjects_of(sources, rows, "m10", {}, directory)
    assert {"a1", "a2", "a3"} <= subjects.artisans


def _sources() -> Sources:
    found = Sources()
    found.crafts = {
        "c1": {"id": "c1", "slug": "Old", "craftCode": None, "name": "Old", "localName": None, "extraMetadata": None, "mergedIntoId": "c2"},
        "c2": {"id": "c2", "slug": "New", "craftCode": "new", "name": "New", "localName": None, "extraMetadata": None, "mergedIntoId": None},
        "c3": {"id": "c3", "slug": "Other", "craftCode": None, "name": "Other", "localName": None, "extraMetadata": None, "mergedIntoId": None},
    }
    found.products = {"p1": {"id": "p1", "productName": "Stole", "localName": None, "productType": "FINISHED_GOOD", "craftId": "c3", "artisanId": "a1", "workshopId": None}}
    found.tools = {"t1": {"id": "t1", "toolkitName": "Block", "localName": None, "englishName": None, "craftId": None, "artisanId": "a2", "workshopId": None}}
    found.tool_artisans = {"t1": ["a3"]}
    found.tool_crafts = {"t1": ["c1"]}
    return found


def _participant_photo(media_id: str, caption: str | None = None) -> StagePlacement:
    return StagePlacement(
        media_id=media_id, design_workshop_id="d", stage_key="WORKSHOP_PLAN_PARTICIPANTS_OPENING",
        stage_title="Opening", stage_number=3, entity_key="participant", entity_title="Participants", row_id="r",
        row_label="Ramesh", field_key="photo", field_label="Photograph", listed=True, caption=caption,
        artisan_ids=("a1",),
    )


def test_a_participant_photo_read_as_a_card_and_not_yet_decided_is_never_listed() -> None:
    sources = _sources()
    card = {**_filed("m1"), "caption": None, "originalFilename": "IMG_2041.jpg",
            "extraMetadata": {"identityPhotograph": {"decision": "PENDING", "readById": "u1"}}}
    assert images.never_listed(sources, card, [_participant_photo("m1")], set()) is True
    portrait = {**card, "extraMetadata": None}
    assert images.never_listed(sources, portrait, [_participant_photo("m1")], set()) is False


def test_a_stage_caption_naming_an_identity_document_withholds_the_image() -> None:
    sources = _sources()
    sources.design_workshops = {"d": {"id": "d", "title": "Design workshop", "deletedAt": None, "craftId": "c3"}}
    sources.media["m1"] = {**_filed("m1"), "mediaType": "IMAGE", "status": "SUBMITTED", "removedAt": None,
                           "caption": None, "recordedAt": None, "createdAt": None, "extraMetadata": None,
                           "originalFilename": "IMG_2041.jpg"}
    staged = _participant_photo("m1", "Ramesh Aadhaar card front")
    assert images.never_listed(sources, sources.media["m1"], [staged], set()) is True
    batch = _image_batch(sources, _directory(), placements={"m1": [staged]})
    outcome, media = images.build(batch, images._group(batch, ["m1"]))
    assert media is None and outcome.payload is None
    assert (outcome.reason, outcome.withheld) == (contract.UNLISTED, items.WITHHELD_IDENTITY)
    plain = _participant_photo("m1", "Ramesh at the opening")
    batch = _image_batch(sources, _directory(), placements={"m1": [plain]})
    outcome, _media = images.build(batch, images._group(batch, ["m1"]))
    assert outcome.payload is not None and outcome.payload["caption"] == "Ramesh at the opening"


def _filed(media_id: str, **links: Any) -> dict[str, Any]:
    base = {"id": media_id, "productId": None, "toolId": None, "linkedRecordType": None, "linkedRecordId": None,
            "craftId": None, "artisanId": None, "workshopId": None, "questionnaireInterviewId": None}
    return {**base, **links}


def _image_batch(sources: Sources, directory: people.Directory, **over: Any) -> images.ImageBatch:
    base: dict[str, Any] = {"placements": {}, "designers": {}, "never_media": set(), "refused": set(),
                            "rights_holder": "IIT", "designer_photos": {}}
    base.update(over)
    return images.ImageBatch(sources, directory, **base)


def test_the_directory_reads_no_place_finer_than_district_and_no_date_of_birth() -> None:
    for column in ("dateOfBirth", "village", "placeName", "pincode", '"place"', '"address"'):
        assert column not in people.ARTISAN_SQL
    assert not hasattr(people, "under_age")


def test_a_tombstone_written_after_the_batch_was_read_is_never_turned_back_live() -> None:
    live = items.Outcome(item_id="a", payload={"id": "a", "x": 1})
    rev = ledger.revision(live.payload or {})
    since = "2026-11-18T10:00:00.000500Z"
    newer = {"state": "GONE", "revision": None, "stamp": "2026-11-18T10:00:00.000501Z"}
    older = {"state": "GONE", "revision": None, "stamp": "2026-11-18T09:59:59.999999Z"}
    assert ledger.planned(live, newer, since=since) is None
    assert ledger.planned(live, older, since=since) == ("LIVE", rev)
    assert ledger.planned(live, newer) == ("LIVE", rev)
    assert ledger.planned(items.Outcome(item_id="a", reason="WITHDRAWN"), {**newer, "state": "LIVE"}, since=since) == ("GONE", "WITHDRAWN")


def test_the_gone_pass_drops_an_image_once_every_record_it_belongs_to_is_deleted() -> None:
    from app.services.field_voices import gone

    image = {"belongsTo": [{"kind": "PRODUCT", "id": "p1"}, {"kind": "DESIGN_STAGE", "row": {"id": "r1"}}],
             "workshop": {"kind": "DESIGN_WORKSHOP", "id": "d1"}}
    alive = gone.GoneFacts(designs={"d1": {"id": "d1", "deletedAt": None}}, present={("PRODUCT", "p1")})
    assert gone._deleted("images", image, alive) is False
    product_gone = gone.GoneFacts(designs={"d1": {"id": "d1", "deletedAt": None}})
    assert gone._deleted("images", image, product_gone) is False
    assert gone._deleted("images", image, gone.GoneFacts(designs=product_gone.designs, rows_gone={"r1"})) is True
    assert gone._deleted("images", image, gone.GoneFacts()) is True
    assert gone._deleted("images", {"belongsTo": [{"kind": "CRAFT"}]}, gone.GoneFacts()) is False
    transcript = {"workshop": {"kind": "DESIGN_WORKSHOP", "id": "d1"}, "stage": None}
    assert gone._deleted("transcripts", transcript, alive) is False
    assert gone._deleted("transcripts", transcript, gone.GoneFacts()) is True
    staged = {"workshop": {"kind": "WORKSHOP", "id": "w1"}, "stage": {"rowId": "r1"}}
    assert gone._deleted("transcripts", staged, gone.GoneFacts(rows_gone={"r1"})) is True


def test_the_gone_pass_drops_an_image_filed_on_a_person_session_or_workshop_once_that_is_deleted() -> None:
    from app.services.field_voices import gone

    portrait = {"belongsTo": [{"kind": "ARTISAN", "id": "a1"}]}
    alive = gone.GoneFacts(resolved={"a1": "a1"}, artisans_present={"a1"})
    assert gone._deleted("images", portrait, alive) is False
    assert gone._deleted("images", portrait, gone.GoneFacts(resolved={"a1": "a1"})) is True
    merged = gone.GoneFacts(resolved={"a1": "a9"}, artisans_present={"a9"})
    assert gone._deleted("images", portrait, merged) is False
    session = {"belongsTo": [{"kind": "SESSION", "id": "i1"}]}
    assert gone._deleted("images", session, gone.GoneFacts()) is False
    assert gone._deleted("images", session, gone.GoneFacts(sessions_gone={"i1"})) is True
    workshop = {"belongsTo": [{"kind": "WORKSHOP", "id": "w1"}, {"kind": "DESIGNER", "id": "u1"}]}
    assert gone._deleted("images", workshop, gone.GoneFacts(present={("DESIGNER", "u1")})) is False
    assert gone._deleted("images", workshop, gone.GoneFacts()) is True
    design = {"belongsTo": [{"kind": "DESIGN_WORKSHOP", "id": "d1"}]}
    assert gone._deleted("images", design, gone.GoneFacts(designs={"d1": {"id": "d1", "deletedAt": None}})) is False
    assert gone._deleted("images", design, gone.GoneFacts(designs={"d1": {"id": "d1", "deletedAt": "x"}})) is True


def test_the_gone_pass_checks_the_stored_subjects_as_well_as_the_payload() -> None:
    from app.services.field_voices import gone

    payload = {"people": [{"id": "a1", "kind": "ARTISAN", "mergedIds": []}], "workshop": {"kind": "DESIGN_WORKSHOP", "id": "d1"}}
    stored = {"media": ["m1"], "artisans": ["p1"], "workshops": ["w1"], "users": ["u9"]}
    found = gone._subjects("m1", payload, stored, {"p1": "p2"})
    assert found == items.Subjects({"m1"}, {"a1", "p1", "p2"}, {"d1", "w1"}, {"u9"})


def test_the_gates_are_off_by_default_and_the_images_route_needs_a_rights_holder() -> None:
    from app.core.config import Settings

    assert Settings.model_fields["cross_portal_field_voices_enabled"].default is False
    assert Settings.model_fields["cross_portal_field_voices_enabled"].alias == "CROSS_PORTAL_FIELD_VOICES_ENABLED"
    assert Settings.model_fields["field_voices_rights_holder"].default is None
    assert Settings.model_fields["field_voices_rights_holder"].alias == "FIELD_VOICES_RIGHTS_HOLDER"
    on = SimpleNamespace(cross_portal_field_voices_enabled=True, cross_portal_token="t" * 32, field_voices_rights_holder=None)
    assert cross_portal.field_voices_active(on) is True
    assert cross_portal.field_voices_images_active(on) is False
    assert cross_portal.field_voices_images_active(SimpleNamespace(**{**vars(on), "field_voices_rights_holder": " IIT  Kharagpur "})) is True
    assert cross_portal.field_voices_rights_holder(SimpleNamespace(field_voices_rights_holder=" IIT  Kharagpur ")) == "IIT Kharagpur"
    assert cross_portal.field_voices_rights_holder(SimpleNamespace(field_voices_rights_holder="x" * 201)) is None
    assert cross_portal.field_voices_active(SimpleNamespace(**{**vars(on), "cross_portal_token": "t" * 31})) is False
    assert cross_portal.field_voices_active(SimpleNamespace(**{**vars(on), "cross_portal_field_voices_enabled": False})) is False
    assert cross_portal.active(on) is False
    assert cross_portal.craft_feed_active(on) is False


def test_an_answer_is_signed_the_way_kalavigyan_checks_it() -> None:
    body = b'{"schemaVersion":2}'
    nonce = "0123456789abcdef0123456789abcdef"
    path = "/api/cross-portal/peer/field-voices/transcripts"
    head = "\n".join(("GET", "/cross-portal/peer/field-voices/transcripts", nonce, "")).encode()
    expected = hmac.new(TOKEN.encode(), head + body, hashlib.sha256).hexdigest()
    assert cross_portal.sign(TOKEN, body, method="GET", path=path, nonce=nonce) == expected
