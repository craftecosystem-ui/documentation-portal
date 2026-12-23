#!/usr/bin/env bash
set -euo pipefail
: "${OUT:?}" "${SEALED:?}"
mkdir -p "$SEALED"
if [ -z "${EVIDENCE_KEY:-}" ]; then
  echo "::warning::RELEASE_EVIDENCE_KEY is not set, so no evidence is kept: this repository is public and the evidence shows production records."
  exit 0
fi
if [ ! -d "$OUT" ] || [ -z "$(ls -A "$OUT")" ]; then
  echo "Nothing to keep in $OUT"
  exit 0
fi
tar -C "$OUT" -czf - . \
  | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:EVIDENCE_KEY -out "$SEALED/evidence.tar.gz.enc"
echo "Sealed $(du -sh "$SEALED/evidence.tar.gz.enc" | cut -f1) of evidence"
