#!/usr/bin/env bash
set -euo pipefail

INSTANCE="${1:-}"
MODE="${2:---dry-run}"
REGION="${AWS_REGION:-ap-south-1}"
HERE="$(cd "$(dirname "$0")" && pwd)"
LOGDIR="${LOGDIR:-.}"

case "$INSTANCE" in i-*) ;; *) echo "usage: run_box_clear.sh <instance-id> [--dry-run | --apply]" >&2; exit 64 ;; esac
case "$MODE" in --dry-run|--apply) ;; *) echo "usage: run_box_clear.sh <instance-id> [--dry-run | --apply]" >&2; exit 64 ;; esac
export MSYS_NO_PATHCONV=1

ROOT="$(cd "$HERE/../.." && pwd)"
NODE_PIN="$(sed -n 's/^NODE_PIN=//p' "$ROOT/backend/deploy/blue_green.sh")"
[ -n "$NODE_PIN" ] || NODE_PIN="$(sed -nE 's/^ +PRISMA_CLI_NODE_VERSION: "([0-9.]+)"$/\1/p' "$ROOT/.github/workflows/deploy-backend.yml")"
case "$NODE_PIN" in
  [0-9]*.[0-9]*.[0-9]*) ;;
  *) echo "could not read the Prisma CLI Node pin from backend/deploy/blue_green.sh or .github/workflows/deploy-backend.yml" >&2; exit 1 ;;
esac

b64="$(base64 -w0 "$HERE/clear_box_versions.sh")"
params="$(mktemp)"
trap 'rm -f "$params"' EXIT
printf '{"commands":["echo %s | base64 -d > /tmp/ops-clear.sh && sudo -u ubuntu -H env NODE_PIN=%s bash /tmp/ops-clear.sh %s; rc=$?; rm -f /tmp/ops-clear.sh; exit $rc"]}' "$b64" "$NODE_PIN" "$MODE" > "$params"

ref="$params"
if command -v cygpath >/dev/null 2>&1; then ref="$(cygpath -m "$params")"; fi
id="$(aws ssm send-command --region "$REGION" --instance-ids "$INSTANCE" --document-name AWS-RunShellScript \
  --comment "clear earlier versions $MODE" --parameters "file://$ref" --query Command.CommandId --output text)"
echo "SSM command $id on $INSTANCE ($MODE, keeping the Prisma CLI Node $NODE_PIN)"
for _ in $(seq 1 90); do
  status="$(aws ssm get-command-invocation --region "$REGION" --command-id "$id" --instance-id "$INSTANCE" --query Status --output text 2>/dev/null || echo Pending)"
  case "$status" in Pending|InProgress|Delayed) sleep 10 ;; *) break ;; esac
done
out="$LOGDIR/clear-box-$INSTANCE-$(date -u +%Y%m%dT%H%M%SZ)${MODE#-}.txt"
aws ssm get-command-invocation --region "$REGION" --command-id "$id" --instance-id "$INSTANCE" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text | tee "$out"
echo "saved to $out"
