import argparse
import json
import os
import subprocess
import sys
import time
from datetime import UTC, datetime
from pathlib import Path

import requests

DEFAULT_API = "https://d2b34i3e92al6i.cloudfront.net"
PATCH_PATHS = {
    "artisan": "/api/artisans/{id}",
    "product": "/api/products/{id}",
    "tool": "/api/tools/{id}",
    "workshop": "/api/workshops/{id}",
    "craft": "/api/crafts/{id}",
    "process": "/api/processes/{id}",
}
READ_PATHS = {
    **PATCH_PATHS,
    "questionnaire": "/api/questionnaire/interviews/{id}",
    "media": "/api/media/{id}",
}
REVIEW_EDITED = {"questionnaire", "media"}
LOCATION_KEYS = (
    "latitude", "longitude", "altitude", "accuracy", "address", "placeName", "state", "district", "village",
    "pincode", "subjectLatitude", "subjectLongitude", "capturedAt", "extraMetadata",
)
REVIEW_NOTE = "Proofread: spelling, grammar, punctuation and capitalisation."


class Refused(RuntimeError):
    pass


def stamp() -> str:
    return datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%SZ")


class Log:
    def __init__(self, path: Path | None) -> None:
        self.path = path
        self.counts: dict[str, int] = {}

    def __call__(self, event: str, **fields: object) -> None:
        self.counts[event] = self.counts.get(event, 0) + 1
        if self.path is None:
            return
        self.path.parent.mkdir(parents=True, exist_ok=True)
        with self.path.open("a", encoding="utf-8") as handle:
            handle.write(json.dumps({"at": stamp(), "event": event, **fields}, ensure_ascii=False, default=str) + "\n")


class Api:
    def __init__(self, base: str, log: Log) -> None:
        self.base = base.rstrip("/")
        self.session = requests.Session()
        self.session.headers.update({"accept": "application/json", "cache-control": "no-cache"})
        self.log = log
        self.user: dict = {}

    def call(self, method: str, path: str, body: object | None = None) -> tuple[int, object]:
        for attempt in range(6):
            try:
                response = self.session.request(method, self.base + path, json=body, timeout=120)
            except requests.RequestException as exc:
                self.log("api-retry", method=method, path=path, error=type(exc).__name__)
                time.sleep(5 * (attempt + 1))
                continue
            if response.status_code in (429, 502, 503, 504):
                self.log("api-retry", method=method, path=path, status=response.status_code)
                time.sleep(10 * (attempt + 1))
                continue
            try:
                parsed = response.json() if response.content else None
            except ValueError:
                parsed = {"detail": response.text[:300]}
            return response.status_code, parsed
        return 599, {"detail": "no answer after retries"}

    def sign_in(self) -> None:
        email = os.environ.get("REFINE_ADMIN_EMAIL", "")
        password = os.environ.get("REFINE_ADMIN_PASSWORD", "")
        if not email or not password:
            raise Refused("set REFINE_ADMIN_EMAIL and REFINE_ADMIN_PASSWORD (the master admin account)")
        status, payload = self.call("POST", "/api/auth/login", {"email": email, "password": password})
        if status != 200 or not isinstance(payload, dict):
            raise Refused(f"sign-in answered {status}")
        if payload.get("two_factor_required"):
            raise Refused("this account has two-factor sign-in")
        token = payload.get("accessToken") or payload.get("access_token") or ""
        if not token:
            raise Refused("sign-in answered 200 with no token")
        self.session.headers["authorization"] = f"Bearer {token}"
        self.user = payload.get("user") or {}
        if str(self.user.get("role") or "") != "MASTER_ADMIN":
            raise Refused(f"the edits must be made by the master admin, this account is {self.user.get('role')}")


def safe_error(payload: object) -> object:
    if isinstance(payload, dict):
        detail = payload.get("detail")
        if isinstance(detail, list):
            return [{"type": d.get("type"), "loc": d.get("loc")} for d in detail if isinstance(d, dict)]
        if isinstance(detail, dict):
            return {k: detail.get(k) for k in ("code",) if k in detail}
        if isinstance(detail, str):
            return detail[:160]
    return None


def same(a: object, b: object) -> bool:
    return (a or "") == (b or "")


def pick(changes: dict, current: dict, undo: bool) -> tuple[dict, list[str], list[str]]:
    body: dict = {}
    moved: list[str] = []
    done: list[str] = []
    for field, change in changes.items():
        before, after = (change["new"], change["old"]) if undo else (change["old"], change["new"])
        held = current.get(field)
        if same(held, after):
            done.append(field)
        elif same(held, before):
            body[field] = after
        else:
            moved.append(field)
    return body, moved, done


def location_body(item: dict, current: dict, undo: bool, log: Log) -> dict | None:
    plan = item.get("location")
    if not plan:
        return None
    held = current.get("location") or {}
    if held.get("id") != plan["id"]:
        log("location-moved", type=item["type"], id=item["id"])
        return None
    changed, moved, _ = pick(plan["fields"], held, undo)
    if moved:
        log("location-field-moved", type=item["type"], id=item["id"], fields=moved)
    if not changed:
        return None
    if held.get("latitude") is None or held.get("longitude") is None:
        log("location-without-coordinates", type=item["type"], id=item["id"])
        return None
    body = {key: held.get(key) for key in LOCATION_KEYS if held.get(key) is not None}
    body.update(changed)
    return body


def steps_body(item: dict, current: dict, undo: bool, log: Log) -> list | None:
    plan = item.get("steps")
    if not plan:
        return None
    held = sorted(current.get("steps") or [], key=lambda s: (s.get("sortOrder") or 0, s.get("id")))
    by_id = {s["id"]: s for s in held}
    if set(plan) - set(by_id):
        log("steps-moved", id=item["id"])
        return None
    edited = False
    out = []
    for step in held:
        row = {"id": step["id"], "name": step.get("name") or "", "stepType": step.get("stepType") or "SEQUENTIAL",
               "sortOrder": step.get("sortOrder") or 0, "notes": step.get("notes")}
        if step["id"] in plan:
            changed, moved, _ = pick(plan[step["id"]], step, undo)
            if moved:
                log("step-field-moved", id=item["id"], step=step["id"], fields=moved)
            if changed:
                row.update(changed)
                edited = True
        out.append(row)
    return out if edited else None


def relocate_body(item: dict, current: dict, undo: bool, log: Log) -> dict | None:
    plan = item["relocate"]
    wanted = plan["previous"] if undo else plan["location"]
    held = current.get("location") or {}
    if undo and not wanted:
        log("relocate-nothing-to-restore", id=item["id"])
        return None
    if all(same(held.get(key), wanted.get(key)) for key in ("latitude", "longitude", "state", "district", "village")):
        log("relocate-already-done", id=item["id"])
        return None
    if not undo and (held.get("id") or None) != plan["from"]:
        log("relocate-moved", id=item["id"])
        return None
    return dict(wanted)


def apply_item(api: Api, item: dict, apply: bool, undo: bool, log: Log) -> None:
    kind = item["type"]
    status, current = api.call("GET", READ_PATHS[kind].format(id=item["id"]))
    if status == 404:
        log("gone", type=kind, id=item["id"])
        return
    if status != 200 or not isinstance(current, dict):
        log("read-failed", type=kind, id=item["id"], status=status, error=safe_error(current))
        return
    if item.get("relocate"):
        moved_to = relocate_body(item, current, undo, log)
        if not moved_to:
            return
        if not apply:
            log("would-relocate", id=item["id"])
            return
        body = {"location": moved_to}
        if current.get("updatedAt"):
            body["expectedUpdatedAt"] = current["updatedAt"]
        status, payload = api.call("PATCH", PATCH_PATHS[kind].format(id=item["id"]), body)
        if status in (200, 201):
            log("relocated", id=item["id"])
        else:
            log("edit-refused", type=kind, id=item["id"], status=status, error=safe_error(payload))
        return
    body, moved, done = pick(item.get("fields") or {}, current, undo)
    if moved:
        log("field-moved", type=kind, id=item["id"], fields=moved)
    for _ in done:
        log("field-already-done", type=kind)
    location = location_body(item, current, undo, log)
    if location:
        body["location"] = location
    steps = steps_body(item, current, undo, log)
    if steps:
        body["steps"] = steps
    if not body:
        log("nothing-to-do", type=kind)
        return
    count = len(body) - ("location" in body) - ("steps" in body)
    if not apply:
        log("would-edit", type=kind, id=item["id"], fields=sorted(body), location="location" in body, steps="steps" in body)
        log.counts[f"would-edit-fields:{kind}"] = log.counts.get(f"would-edit-fields:{kind}", 0) + count
        return
    if kind in REVIEW_EDITED:
        status, payload = api.call("POST", f"/api/review/{kind}/{item['id']}/edit", {"fields": body, "note": REVIEW_NOTE})
    else:
        if current.get("updatedAt"):
            body["expectedUpdatedAt"] = current["updatedAt"]
        status, payload = api.call("PATCH", PATCH_PATHS[kind].format(id=item["id"]), body)
    if status in (200, 201):
        log("edited", type=kind, id=item["id"], fields=sorted(k for k in body if k != "expectedUpdatedAt"))
        log.counts[f"edited-fields:{kind}"] = log.counts.get(f"edited-fields:{kind}", 0) + count
    else:
        log("edit-refused", type=kind, id=item["id"], status=status, error=safe_error(payload))


def load_plan(path: Path) -> dict:
    data = path.read_bytes()
    if path.suffix == ".enc":
        if not os.environ.get("REFINE_PLAN_KEY"):
            raise Refused("set REFINE_PLAN_KEY to open the encrypted plan")
        data = subprocess.run(
            ["openssl", "enc", "-d", "-aes-256-cbc", "-pbkdf2", "-iter", "200000", "-pass", "env:REFINE_PLAN_KEY"],
            input=data, capture_output=True, check=True,
        ).stdout
    return json.loads(data.decode("utf-8"))


def main() -> int:
    parser = argparse.ArgumentParser(description="Apply proofread text to Field Repository records as the master admin.")
    parser.add_argument("--api", default=os.environ.get("REFINE_API_BASE", DEFAULT_API))
    parser.add_argument("--plan", type=Path, required=True)
    parser.add_argument("--log", type=Path, default=None)
    parser.add_argument("--only", default="", help="comma-separated record types to run")
    parser.add_argument("--limit", type=int, default=0)
    parser.add_argument("--undo", action="store_true", help="put the old text back")
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--dry-run", dest="apply", action="store_false")
    mode.add_argument("--apply", dest="apply", action="store_true")
    args = parser.parse_args()
    log = Log(args.log)
    plan = load_plan(args.plan)
    api = Api(args.api, log)
    api.sign_in()
    print(f"signed in as {api.user.get('role')}; {'APPLY' if args.apply else 'DRY RUN'}{' UNDO' if args.undo else ''}", flush=True)
    only = {t for t in args.only.split(",") if t}
    items = [i for i in plan["records"] if not only or i["type"] in only]
    if args.limit:
        items = items[: args.limit]
    for index, item in enumerate(items, 1):
        apply_item(api, item, args.apply, args.undo, log)
        if index % 100 == 0:
            print(f"{index}/{len(items)}", flush=True)
    print("done: " + " · ".join(f"{k} {v}" for k, v in sorted(log.counts.items())), flush=True)
    return 1 if log.counts.get("edit-refused") or log.counts.get("read-failed") else 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Refused as exc:
        print(f"stopped: {exc}", flush=True)
        sys.exit(1)
