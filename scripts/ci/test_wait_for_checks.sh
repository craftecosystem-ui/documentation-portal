#!/usr/bin/env bash
set -uo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
script="${here}/wait_for_checks.sh"
root="$(mktemp -d)"
trap 'rm -rf "$root"' EXIT
failures=0
repo=o/r
sha=1111111111111111111111111111111111111111
base=2222222222222222222222222222222222222222
gating='["Backend tests","Web typecheck, lint and unit specs","Docs check"]'

mkdir -p "$root/bin"
cat > "$root/bin/gh" <<'STUB'
#!/usr/bin/env bash
[ "$1" = api ] || exit 2
key="$(printf '%s' "$2" | tr -c 'A-Za-z0-9' '_')"
[ -f "$STUB_DIR/api/$key" ] || { echo '{"message":"Not Found"}'; exit 1; }
cat "$STUB_DIR/api/$key"
STUB
chmod +x "$root/bin/gh"

serve() {
  local key
  key="$(printf '%s' "$1" | tr -c 'A-Za-z0-9' '_')"
  printf '%s' "$2" > "$root/api/$key"
}

run() {
  printf '{"id":%s,"event":"%s","head_sha":"%s","head_branch":"%s","status":"completed","conclusion":"%s","repository":{"full_name":"%s"},"head_repository":{"full_name":"%s"}}' \
    "$1" "$2" "$sha" "$3" "$4" "$repo" "${5:-$repo}"
}

gating_jobs() {
  printf '{"jobs":[{"name":"Backend tests","status":"completed","conclusion":"%s"},{"name":"Web typecheck, lint and unit specs","status":"completed","conclusion":"%s"},{"name":"Docs check","status":"completed","conclusion":"success"}]}' "$1" "$2"
}

scenario() {
  rm -rf "$root/api"
  mkdir -p "$root/api"
  serve "repos/${repo}/actions/workflows/checks.yml/runs?head_sha=${sha}&per_page=30" "{\"workflow_runs\":[$1]}"
  serve "repos/${repo}/pulls?state=all&base=main&head=o:integration/features&per_page=100" \
    "[{\"head\":{\"sha\":\"${sha}\",\"repo\":{\"full_name\":\"${repo}\"}},\"base\":{\"ref\":\"main\",\"sha\":\"${base}\",\"repo\":{\"full_name\":\"${repo}\"}}}]"
  serve "repos/${repo}/compare/${base}...${sha}" "{\"status\":\"${2:-ahead}\",\"behind_by\":${3:-0}}"
  serve "repos/${repo}/git/ref/heads/main" "{\"object\":{\"sha\":\"${sha}\"}}"
}

expect() {
  local want_rc="$1" name="$2" pattern="$3" mode="${4:-wait}" out rc
  out="$(PATH="$root/bin:$PATH" STUB_DIR="$root" REPO="$repo" SHA="$sha" GATING_JOBS="$gating" \
    ATTEMPTS=1 POLL_SECONDS=0 GITHUB_STEP_SUMMARY="$root/summary" GITHUB_OUTPUT="$root/output" bash "$script" "$mode" 2>&1)"
  rc=$?
  if [ "$rc" != "$want_rc" ]; then
    echo "not ok - $name: wanted exit $want_rc, got $rc"; printf '%s\n' "$out" | sed 's/^/    /'
    failures=$((failures + 1))
  elif ! grep -qE -- "$pattern" <<< "$out"; then
    echo "not ok - $name: output lacks /$pattern/"; printf '%s\n' "$out" | sed 's/^/    /'
    failures=$((failures + 1))
  else
    echo "ok - $name"
  fi
}

scenario "$(run 7 pull_request integration/features success),$(run 8 push main in_progress)"
serve "repos/${repo}/actions/runs/7/jobs?per_page=100" "$(gating_jobs success success)"
expect 0 "a green pull request run into main proves the commit, without waiting for the push run" "run 7\. That run tested this exact commit"
expect 0 "the same proof lets the push run skip its suites" "Checks run 7, on the pull request into main, proved" proof

scenario "$(run 7 pull_request integration/features success),$(run 8 push main success)"
serve "repos/${repo}/actions/runs/7/jobs?per_page=100" "$(gating_jobs success skipped)"
serve "repos/${repo}/actions/runs/8/jobs?per_page=100" "$(gating_jobs success success)"
expect 0 "a pull request run that skipped a gating job proves nothing, and the push run decides" "Checks passed for ${sha} — run 8$"
expect 1 "a pull request run that skipped a gating job does not let the push run skip" "No successful pull request run" proof

scenario "$(run 7 pull_request integration/features success),$(run 8 push main success)"
carried="$(gating_jobs success success)"
serve "repos/${repo}/actions/runs/7/jobs?per_page=100" "${carried%]\}},{\"name\":\"Backend integration tests (2 of 3)\",\"status\":\"completed\",\"conclusion\":\"skipped\"}]}"
serve "repos/${repo}/actions/runs/8/jobs?per_page=100" "$(gating_jobs success success)"
expect 0 "a pull request run that skipped any other job proves nothing, and the push run decides" "Checks passed for ${sha} — run 8$"
expect 1 "a pull request run that skipped any other job does not let the push run skip" "No successful pull request run" proof

scenario "$(run 7 pull_request integration/features success o/fork),$(run 8 push main failure)"
serve "repos/${repo}/actions/runs/7/jobs?per_page=100" "$(gating_jobs success success)"
serve "repos/${repo}/actions/runs/8/jobs?per_page=100" "$(gating_jobs failure success)"
expect 1 "a pull request run from a fork proves nothing" "Checks failed for ${sha} \(Backend tests\)"

scenario "$(run 7 pull_request integration/features success),$(run 8 push main in_progress)" diverged 1
serve "repos/${repo}/actions/runs/7/jobs?per_page=100" "$(gating_jobs success success)"
serve "repos/${repo}/actions/runs/8/jobs?per_page=100" '{"jobs":[]}'
expect 1 "a pull request run whose base is not an ancestor tested another tree" "timed out after"

scenario "$(run 8 push main success)"
serve "repos/${repo}/actions/runs/8/jobs?per_page=100" "$(gating_jobs skipped skipped)"
expect 1 "a push run that skipped its suites never passes without a confirmed proof" "no pull request run could be confirmed here"

if [ "$failures" -gt 0 ]; then echo "$failures failed"; exit 1; fi
