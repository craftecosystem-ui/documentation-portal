#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"
KEEP_PACKED=1 bash scripts/ci/fetch_tinyasr_models.sh speech-packs/unpacked \
  hi-mr-ur.tzf bn.tzf gu-bn-pa-si-or-as.tzf ta-te-kn-ml.tzf en-es-it-pt.tzf silero_vad.onnx
for group in hi-mr-ur bn gu-bn-pa-si-or-as ta-te-kn-ml en-es-it-pt; do
  folder="speech-packs/served/tinyasr-$group-0b8ad96c"
  mkdir -p "$folder"
  cp "speech-packs/unpacked/$group.tzf.gz" speech-packs/unpacked/silero_vad.onnx.gz "$folder/"
done
rm -r speech-packs/unpacked
cat > speech-packs/compose.yml <<'Y'
services:
  api:
    environment:
      MODEL_ARTIFACT_DIR: /speech-packs
      AADHAAR_FINGERPRINT_KEY: ${AADHAAR_FINGERPRINT_KEY:-}
    volumes:
      - ./speech-packs/served:/speech-packs:ro
Y
AADHAAR_FINGERPRINT_KEY="$(openssl rand -base64 32)"
export AADHAAR_FINGERPRINT_KEY
compose() { docker compose -f docker-compose.yml -f speech-packs/compose.yml "$@"; }
compose --profile migrate run --rm migrate
compose --profile api up -d --wait api
compose exec -T -e PYTHONPATH=/app -e ADMIN_PASSWORD="${ADMIN_PASSWORD:-local-speech-packs}" api python scripts/seed_admin.py
curl -fsS http://127.0.0.1:8000/health
echo
echo "The API answers on port 8000; an emulator reaches it at http://10.0.2.2:8000/api/."
echo "Sign in as admin@example.com with the password ${ADMIN_PASSWORD:-local-speech-packs}."
