#!/usr/bin/env bash
set -euo pipefail

out="${1:-android/speech-engine/native/upstream}"

TINYASR_REPO="https://github.com/dkaraush/tinyasr.git"
TINYASR_COMMIT="c2e03f26442ab2e4b9e14c3919a85eede2f86d84"

rm -rf "$out"
git init -q "$out"
git -C "$out" remote add origin "$TINYASR_REPO"
git -C "$out" config remote.origin.promisor true
git -C "$out" config remote.origin.partialclonefilter blob:none
git -C "$out" sparse-checkout set --no-cone src/ include/ Cargo.toml LICENSE README.md
git -C "$out" fetch -q --depth 1 --filter=blob:none origin "$TINYASR_COMMIT"
git -C "$out" checkout -q --detach FETCH_HEAD
test "$(git -C "$out" rev-parse HEAD)" = "$TINYASR_COMMIT"
grep -qx 'license = "Apache-2.0"' "$out/Cargo.toml"
grep -q 'Apache License' "$out/LICENSE"
if [ -n "$(git -C "$out" status --porcelain)" ]; then
  echo "::error::The tinyasr checkout differs from $TINYASR_COMMIT"
  exit 1
fi
echo "tinyasr $TINYASR_COMMIT in $out"
