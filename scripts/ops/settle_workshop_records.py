import argparse
import os
import sys
from collections.abc import Callable
from dataclasses import dataclass

import requests
from refine_records import DEFAULT_API, Api, Log, Refused, safe_error

THIRD_WORKSHOP = "cmtydcwle0007u1we4h4p4538"
CHILIKA_WORKSHOP = "cmscy9skq0002zrdxagtmilym"
RELINKED_ARTISAN = "cmu14qfs2001l12yndmiotixd"
PICTURES_FILED_UNDER = "cmu15gfst002w12ynlmiveefk"
EMPTY_SESSION = "cmwerm9ba00ani3ebyao5mbpf"
KEPT_SESSION = "cmwetduvf00zfi3ebm7gtyow9"
EMPTY_SESSION_NOTE = f"Empty duplicate of session {KEPT_SESSION}"
DUPLICATE_REASON = "DUPLICATE"
OPEN_REVIEW_STATES = ("PENDING", "APPROVED")


@dataclass(frozen=True)
class DuplicatePicture:
    media_id: str
    size_bytes: int
    original_id: str
    original_size_bytes: int


DUPLICATE_PICTURES = (
    DuplicatePicture("cmxkiicta04dvuv1d6519hxzr", 3439409, "cmu779iod00meb2y26fi2pbgc", 99751),
    DuplicatePicture("cmxkifm1x03qvuv1dwk98yolx", 3905296, "cmu77sgss00mwb2y2465ucndo", 157866),
    DuplicatePicture("cmxkruxvz0d74uv1dmngvju1y", 3360186, "cmu77p5u300mqb2y26ptj87z2", 138080),
)

Write = Callable[[Api], tuple[int, object]]


@dataclass(frozen=True)
class Step:
    name: str
    state: str
    detail: str
    write: Write | None = None


def read(api: Api, path: str) -> dict:
    status, payload = api.call("GET", path)
    if status != 200 or not isinstance(payload, dict):
        raise Refused(f"GET {path} answered {status} {safe_error(payload)}")
    return payload


def send_once(api: Api, method: str, path: str, body: dict) -> tuple[int, object]:
    try:
        response = api.session.request(method, api.base + path, json=body, timeout=120)
    except requests.RequestException as exc:
        return 599, {"detail": type(exc).__name__}
    try:
        return response.status_code, response.json() if response.content else None
    except ValueError:
        return response.status_code, None


def linked_artisans(rows: object) -> set[str]:
    if not isinstance(rows, list):
        raise Refused("a record answered without its artisan links")
    found: set[str] = set()
    for row in rows:
        if not isinstance(row, dict):
            continue
        nested = row.get("artisan") if isinstance(row.get("artisan"), dict) else {}
        artisan_id = row.get("artisanId") or nested.get("id")
        if artisan_id:
            found.add(str(artisan_id))
    return found


def roster(api: Api, workshop_id: str) -> set[str]:
    return linked_artisans(read(api, f"/api/workshops/{workshop_id}").get("artisans"))


def same_size(value: object, expected: int) -> bool:
    return str(value) == str(expected)


def link_step(api: Api) -> Step:
    name = f"artisan {RELINKED_ARTISAN} to workshop {THIRD_WORKSHOP}"
    artisan = read(api, f"/api/artisans/{RELINKED_ARTISAN}")
    if artisan.get("id") != RELINKED_ARTISAN:
        return Step(name, "conflict", f"the artisan now reads as {artisan.get('id')}")
    if RELINKED_ARTISAN not in roster(api, CHILIKA_WORKSHOP):
        return Step(name, "conflict", f"the roster row of workshop {CHILIKA_WORKSHOP} is gone, so it cannot be kept")
    home = artisan.get("workshopId")
    on_third = RELINKED_ARTISAN in roster(api, THIRD_WORKSHOP)
    status = artisan.get("status")
    if home == THIRD_WORKSHOP and on_third:
        return Step(name, "done", f"workshop {THIRD_WORKSHOP}, on both rosters, status {status}")
    if home not in (CHILIKA_WORKSHOP, THIRD_WORKSHOP):
        return Step(name, "conflict", f"the artisan's workshop is {home}")
    body: dict = {"workshopId": THIRD_WORKSHOP}
    if artisan.get("updatedAt"):
        body["expectedUpdatedAt"] = artisan["updatedAt"]
    return Step(
        name,
        "to-do",
        f"workshop {home} -> {THIRD_WORKSHOP} through the artisan edit, which records a revision and adds the "
        f"roster row; the {CHILIKA_WORKSHOP} roster row stays; status {status} stays",
        lambda target: send_once(target, "PATCH", f"/api/artisans/{RELINKED_ARTISAN}", body),
    )


def picture_problem(api: Api, picture: DuplicatePicture, media: dict, original: dict) -> str | None:
    if media.get("artisanId") != PICTURES_FILED_UNDER or media.get("productId"):
        return f"it is no longer filed under artisan {PICTURES_FILED_UNDER}"
    if not same_size(media.get("sizeBytes"), picture.size_bytes):
        return "its size differs from the file that was compared"
    if not same_size(original.get("sizeBytes"), picture.original_size_bytes):
        return f"the size of {picture.original_id} differs from the file that was compared"
    if original.get("status") != "APPROVED":
        return f"{picture.original_id}, the copy that stays, is {original.get('status')}"
    product_id = original.get("productId")
    if not product_id:
        return f"{picture.original_id} is no longer filed with a product"
    product = read(api, f"/api/products/{product_id}")
    if product.get("artisanId") != RELINKED_ARTISAN:
        return f"product {product_id} no longer belongs to artisan {RELINKED_ARTISAN}"
    return None


def picture_step(api: Api, picture: DuplicatePicture, *, include: bool) -> Step:
    name = f"duplicate picture {picture.media_id}"
    media = read(api, f"/api/media/{picture.media_id}")
    original = read(api, f"/api/media/{picture.original_id}")
    problem = picture_problem(api, picture, media, original)
    if problem:
        return Step(name, "conflict", problem)
    status = media.get("status")
    if status == "REJECTED":
        return Step(name, "done", f"rejected; {picture.original_id} stays")
    if status not in OPEN_REVIEW_STATES:
        return Step(name, "conflict", f"its review status is {status}")
    if not include:
        return Step(name, "held", f"{status}; the same photograph as {picture.original_id}; --pictures rejects it")
    body = {
        "reason": DUPLICATE_REASON,
        "notes": f"Duplicate of media {picture.original_id}, the same photograph filed with a product of artisan "
        f"{RELINKED_ARTISAN}",
    }
    return Step(
        name,
        "to-do",
        f"{status} -> REJECTED ({DUPLICATE_REASON}) through the review action; {picture.original_id} stays",
        lambda target: send_once(target, "POST", f"/api/review/media/{picture.media_id}/reject", body),
    )


def session_problem(api: Api, session: dict, kept: dict) -> str | None:
    if session.get("deletedAt") or session.get("mergedIntoId"):
        return "it was deleted or merged"
    if kept.get("deletedAt") or kept.get("mergedIntoId") or kept.get("status") != "APPROVED":
        return f"session {KEPT_SESSION}, the one that stays, is no longer approved"
    artisans = linked_artisans(session.get("artisans"))
    if not artisans or artisans != linked_artisans(kept.get("artisans")):
        return f"its artisans differ from those of session {KEPT_SESSION}"
    files = read(api, f"/api/review/questionnaire/{EMPTY_SESSION}/media").get("rejectable")
    if not isinstance(files, list):
        raise Refused(f"the files of session {EMPTY_SESSION} could not be read")
    if files:
        return f"it holds {len(files)} files"
    return None


def session_step(api: Api) -> Step:
    name = f"empty session {EMPTY_SESSION}"
    session = read(api, f"/api/questionnaire/interviews/{EMPTY_SESSION}")
    kept = read(api, f"/api/questionnaire/interviews/{KEPT_SESSION}")
    problem = session_problem(api, session, kept)
    if problem:
        return Step(name, "conflict", problem)
    status = session.get("status")
    if status == "REJECTED":
        return Step(name, "done", f"rejected; session {KEPT_SESSION} stays")
    if status != "PENDING":
        return Step(name, "conflict", f"its review status is {status}")
    body = {"reason": DUPLICATE_REASON, "notes": EMPTY_SESSION_NOTE}
    return Step(
        name,
        "to-do",
        f"PENDING -> REJECTED ({DUPLICATE_REASON}, \"{EMPTY_SESSION_NOTE}\") through the review action",
        lambda target: send_once(target, "POST", f"/api/review/questionnaire/{EMPTY_SESSION}/reject", body),
    )


def plan(api: Api, *, pictures: bool) -> list[Callable[[], Step]]:
    readers: list[Callable[[], Step]] = [lambda: link_step(api), lambda: session_step(api)]
    for picture in DUPLICATE_PICTURES:
        readers.append(lambda picture=picture: picture_step(api, picture, include=pictures))
    return readers


def show(step: Step) -> None:
    print(f"{step.state:<9} {step.name}: {step.detail}", flush=True)


def apply_step(api: Api, reader: Callable[[], Step], step: Step) -> bool:
    status, payload = step.write(api)
    after = reader()
    if status in (200, 201) and after.state == "done":
        print(f"applied   {after.name}: {after.detail}", flush=True)
        return True
    print(f"refused   {step.name}: answered {status} {safe_error(payload)}; now {after.state}: {after.detail}", flush=True)
    return False


def main() -> int:
    parser = argparse.ArgumentParser(description="Settle three workshop records as the owner ruled, as the master admin.")
    parser.add_argument("--api", default=os.environ.get("REFINE_API_BASE", DEFAULT_API))
    parser.add_argument("--pictures", action="store_true", help="also reject the three duplicate photographs")
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--dry-run", dest="apply", action="store_false")
    mode.add_argument("--apply", dest="apply", action="store_true")
    args = parser.parse_args()
    api = Api(args.api, Log(None))
    api.sign_in()
    print(f"signed in as {api.user.get('role')}; {'APPLY' if args.apply else 'DRY RUN'}", flush=True)
    readers = plan(api, pictures=args.pictures)
    steps = [reader() for reader in readers]
    for step in steps:
        show(step)
    counts = {state: sum(1 for step in steps if step.state == state) for state in ("done", "to-do", "held", "conflict")}
    print("plan: " + " · ".join(f"{state} {count}" for state, count in counts.items()), flush=True)
    if counts["conflict"]:
        print("stopped: a record is not as the ruling expects; nothing was written", flush=True)
        return 1
    if not args.apply or not counts["to-do"]:
        return 0
    applied = [apply_step(api, reader, step) for reader, step in zip(readers, steps) if step.state == "to-do"]
    print(f"applied {sum(applied)} of {len(applied)}", flush=True)
    return 0 if all(applied) else 1


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Refused as exc:
        print(f"stopped: {exc}", flush=True)
        sys.exit(1)
