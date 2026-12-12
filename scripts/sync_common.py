"""Keep the files listed in a shared manifest byte-identical in both portals.

One script serves every manifest whose list of files is the manifest itself, such as
``shared/android-common.sha256`` and ``shared/backend-common.sha256``. Each line is
``<sha256>  <path>``. An Android path names the package folder as ``<pkg>``, which reads as
``com/designprototype/workshop`` here and ``com/fieldrepository/app`` in documentation-portal.
Digests are taken over LF-normalised text with both package names read as ``<pkg>``, so a Windows
checkout (CRLF) and CI (LF) agree, and the two portals' manifests are the same file.

Edit a listed file in designer-portal, then from this repository's root:

    python scripts/sync_common.py --manifest shared/android-common.sha256 --to ../documentation-portal
    python scripts/sync_common.py --manifest shared/android-common.sha256 --check
    python scripts/sync_common.py --manifest shared/android-common.sha256 --check --peer ../documentation-portal
    python scripts/sync_common.py --manifest shared/android-common.sha256 --add <path> [<path> ...]

``--to`` rewrites this manifest, copies every listed file to the other portal with its package
renamed, writes the same manifest there and verifies the copy. ``--check`` verifies this
repository only; with ``--peer`` it also requires the other portal's manifest to be the same.
``--add`` lists more files (paths as they are in this repository) and rewrites the digests.
"""

from __future__ import annotations

import argparse
import hashlib
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TOKEN = "<pkg>"
PACKAGES = {
    "designer-portal": ".".join(("com", "designprototype", "workshop")),
    "documentation-portal": ".".join(("com", "fieldrepository", "app")),
}
ANDROID_SOURCES = "android/app/src"


def portal_of(root: Path) -> str:
    for portal, package in PACKAGES.items():
        if (root / ANDROID_SOURCES / "main/java" / package.replace(".", "/")).is_dir():
            return portal
    raise SystemExit(f"{root} holds neither portal's Android package")


def to_listed(root: Path, rel: str) -> str:
    folder = PACKAGES[portal_of(root)].replace(".", "/")
    return rel.replace(f"/{folder}/", f"/{TOKEN}/")


def to_disk(root: Path, listed: str) -> Path:
    return root / listed.replace(TOKEN, PACKAGES[portal_of(root)].replace(".", "/"))


def normalise(text: str) -> str:
    text = text.replace("\r\n", "\n")
    for package in PACKAGES.values():
        text = text.replace(package, TOKEN)
    return text


def digest(path: Path) -> str:
    return hashlib.sha256(normalise(path.read_bytes().decode("utf-8")).encode("utf-8")).hexdigest()


def read_list(root: Path, manifest: Path) -> list[str]:
    path = root / manifest
    if not path.is_file():
        return []
    rows = []
    for line in path.read_text(encoding="utf-8").replace("\r\n", "\n").splitlines():
        if line.strip():
            rows.append(line.split("  ", 1)[1])
    return rows


def manifest_text(root: Path, listed: list[str]) -> str:
    return "".join(f"{digest(to_disk(root, rel))}  {rel}\n" for rel in listed)


def problems(root: Path, manifest: Path) -> list[str]:
    listed = read_list(root, manifest)
    name = manifest.as_posix()
    found = []
    if not listed:
        found.append(f"{name} lists no files")
    if listed != sorted(set(listed)):
        found.append(f"{name} is not sorted or lists a file twice")
    missing = [rel for rel in listed if not to_disk(root, rel).is_file()]
    found.extend(f"{rel} is listed in {name} and does not exist" for rel in missing)
    if not missing:
        expected = (root / manifest).read_text(encoding="utf-8").replace("\r\n", "\n")
        if expected != manifest_text(root, listed):
            stale = [
                rel for rel, line in zip(listed, expected.splitlines())
                if line.split("  ", 1)[0] != digest(to_disk(root, rel))
            ]
            found.append(f"{name} is out of date for: {', '.join(stale) or 'its order'}")
    return found


def copy_to(target: Path, listed: list[str]) -> None:
    source_package = PACKAGES[portal_of(ROOT)]
    target_package = PACKAGES[portal_of(target)]
    for rel in listed:
        body = to_disk(ROOT, rel).read_bytes().decode("utf-8").replace("\r\n", "\n")
        body = body.replace(source_package, target_package)
        destination = to_disk(target, rel)
        crlf = destination.is_file() and b"\r\n" in destination.read_bytes()
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes((body.replace("\n", "\r\n") if crlf else body).encode("utf-8"))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--manifest", type=Path, required=True, help="the manifest, relative to the repository root")
    parser.add_argument("--to", type=Path, help="the other portal's repository root, to copy the files to")
    parser.add_argument("--check", action="store_true", help="verify this repository's manifest")
    parser.add_argument("--peer", type=Path, help="with --check: the other portal's root, whose manifest must match")
    parser.add_argument("--add", nargs="+", default=[], help="files to list, as paths in this repository")
    args = parser.parse_args()

    if args.check:
        found = problems(ROOT, args.manifest)
        if args.peer is not None:
            peer = args.peer.resolve()
            mine = (ROOT / args.manifest).read_text(encoding="utf-8").replace("\r\n", "\n")
            theirs_path = peer / args.manifest
            theirs = theirs_path.read_text(encoding="utf-8").replace("\r\n", "\n") if theirs_path.is_file() else ""
            if mine != theirs:
                found.append(f"{args.manifest.as_posix()} differs from the other portal's copy at {peer}")
            found.extend(f"other portal: {line}" for line in problems(peer, args.manifest))
        if found:
            print("\n".join(found), file=sys.stderr)
            return 1
        print(f"{args.manifest.as_posix()} OK ({len(read_list(ROOT, args.manifest))} files)")
        return 0

    listed = read_list(ROOT, args.manifest)
    for rel in args.add:
        path = (ROOT / rel).resolve()
        if not path.is_file():
            print(f"{rel} does not exist", file=sys.stderr)
            return 1
        listed.append(to_listed(ROOT, path.relative_to(ROOT).as_posix()))
    listed = sorted(set(listed))
    text = manifest_text(ROOT, listed)
    (ROOT / args.manifest).parent.mkdir(parents=True, exist_ok=True)
    (ROOT / args.manifest).write_text(text, encoding="utf-8", newline="\n")
    if args.to is None:
        print(f"{args.manifest.as_posix()} rewritten ({len(listed)} files)")
        return 0
    target = args.to.resolve()
    copy_to(target, listed)
    (target / args.manifest).write_text(text, encoding="utf-8", newline="\n")
    if manifest_text(target, listed) != text:
        print("the copy does not match after syncing", file=sys.stderr)
        return 1
    print(f"synced {len(listed)} files to {target}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
