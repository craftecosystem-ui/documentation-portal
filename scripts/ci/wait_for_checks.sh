#!/usr/bin/env bash
set -euo pipefail

: "${REPO:?REPO is owner/name}"
: "${SHA:?SHA is the commit to be shipped}"
: "${GATING_JOBS:?GATING_JOBS is the JSON list of the jobs that must have passed}"
WORKFLOW="${WORKFLOW:-checks.yml}"
LABEL="${LABEL:-Checks}"
MODE="${1:-wait}"
ATTEMPTS="${ATTEMPTS:-120}"
POLL_SECONDS="${POLL_SECONDS:-20}"
BASE_BRANCH="${BASE_BRANCH:-main}"
PEER="${PEER:-}"
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
api="repos/${REPO}/actions"
runs_url="${GITHUB_SERVER_URL:-https://github.com}/${REPO}/actions/runs"

say() { printf '%s\n' "$*"; }
summary() { if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then printf '%s\n' "$@" >> "$GITHUB_STEP_SUMMARY"; fi; }
output() { if [ -n "${GITHUB_OUTPUT:-}" ]; then printf '%s\n' "$*" >> "$GITHUB_OUTPUT"; fi; }

if ! [[ "$SHA" =~ ^[0-9a-f]{40}$ ]]; then
  say "::error::'${SHA}' is not a full commit SHA. An empty or short head_sha filter matches other commits' runs, so nothing is graded and nothing is shipped."
  exit 1
fi
case "$MODE" in wait|proof) ;; *) say "usage: wait_for_checks.sh [wait|proof]"; exit 2 ;; esac

grade() {
  jq -r --argjson want "$GATING_JOBS" '
    [ .jobs[] | select(.name | IN($want[])) ]                                  as $g
    | ($want - [ $g[].name ])                                                   as $missing
    | ([ $g[] | select(.status != "completed") | .name ])                       as $running
    | ([ $g[] | select(.status == "completed" and .conclusion == "cancelled") | .name ]) as $cancelled
    | ([ $g[] | select(.status == "completed" and .conclusion == "skipped") | .name ])   as $skipped
    | ([ $g[] | select(.status == "completed" and (.conclusion | IN("success", "cancelled", "skipped") | not)) | .name ]) as $bad
    | if   ($bad | length) > 0 then "fail " + ($bad | join(", "))
      elif (($missing + $running) | length) > 0 then "wait " + (($missing + $running) | join(", "))
      elif ($cancelled | length) > 0 then "cancelled " + ($cancelled | join(", "))
      elif ($skipped | length) > 0 then "skipped " + ($skipped | join(", "))
      else "pass " end'
}

pull_request_proof() {
  local runs="$1" id branch jobs pulls base compared
  local ids
  ids="$(jq -r --arg sha "$SHA" --arg repo "$REPO" '
    .workflow_runs[]
    | select(.event == "pull_request" and .head_sha == $sha and .status == "completed" and .conclusion == "success"
             and .repository.full_name == $repo and .head_repository.full_name == $repo)
    | "\(.id) \(.head_branch)"' <<< "$runs" 2>/dev/null)" || return 1
  while read -r id branch; do
    if [ -z "${id:-}" ] || [ -z "${branch:-}" ]; then
      continue
    fi
    jobs="$(gh api "${api}/runs/${id}/jobs?per_page=100" 2>/dev/null)" || continue
    [ "$(grade <<< "$jobs" 2>/dev/null)" = "pass " ] || continue
    [ "$(jq -r 'all(.jobs[]; .conclusion == "success")' <<< "$jobs" 2>/dev/null)" = true ] || continue
    pulls="$(gh api "repos/${REPO}/pulls?state=all&base=${BASE_BRANCH}&head=${REPO%%/*}:${branch}&per_page=100" 2>/dev/null)" || continue
    base="$(jq -r --arg sha "$SHA" --arg repo "$REPO" --arg into "$BASE_BRANCH" '
      [ .[] | select(.head.sha == $sha and .head.repo.full_name == $repo and .base.repo.full_name == $repo and .base.ref == $into) | .base.sha ]
      | first // ""' <<< "$pulls" 2>/dev/null)" || continue
    [[ "$base" =~ ^[0-9a-f]{40}$ ]] || continue
    compared="$(gh api "repos/${REPO}/compare/${base}...${SHA}" 2>/dev/null | jq -r '"\(.status) \(.behind_by)"' 2>/dev/null)" || continue
    case "$compared" in
      "ahead 0"|"identical 0") printf '%s %s\n' "$id" "$base"; return 0 ;;
    esac
  done <<< "$ids"
  return 1
}

accept_proof() {
  local id="$1" base="$2"
  say "Checks passed for ${SHA} on its pull request into ${BASE_BRANCH} — run ${id}. That run tested this exact commit: its base ${base} is an ancestor of it."
  if [ -n "$PEER" ]; then
    if ! PEER="$PEER" BRANCH="$BASE_BRANCH" bash "${here}/peer_checkout.sh"; then
      say "::error::${PEER}@${BASE_BRANCH} does not carry this commit's shared files, so the two portals are not landing together. Nothing was shipped. Push the other portal's ${BASE_BRANCH}, then re-run this workflow."
      exit 1
    fi
  fi
  summary "Checks green for \`${SHA}\` on its pull request: ${runs_url}/${id}"
  exit 0
}

last=""
detail=""
run_id=""
tip=""
for attempt in $(seq 1 "$ATTEMPTS"); do
  runs="$(gh api "${api}/workflows/${WORKFLOW}/runs?head_sha=${SHA}&per_page=30" 2>/dev/null || echo '{"workflow_runs":[]}')"
  if found="$(pull_request_proof "$runs")"; then
    read -r proof_run proof_base <<< "$found"
    if [ "$MODE" = proof ]; then
      say "${LABEL} run ${proof_run}, on the pull request into ${BASE_BRANCH}, proved ${SHA}."
      exit 0
    fi
    accept_proof "$proof_run" "$proof_base"
  fi
  if [ "$MODE" = proof ]; then
    say "No successful pull request run of ${LABEL} proves ${SHA}."
    exit 1
  fi
  candidates="$(jq -r --arg repo "$REPO" '
    [ .workflow_runs[] | select(.repository.full_name == $repo and .head_repository.full_name == $repo and (.event | IN("push", "workflow_dispatch"))) ] as $own
    | ([ $own[] | select(.conclusion != "cancelled" and .event == "push") ]
       + [ $own[] | select(.conclusion != "cancelled" and .event != "push") ]
       + [ $own[] | select(.conclusion == "cancelled") ])
    | .[].id' <<< "$runs" 2>/dev/null || true)"
  if [ -z "$candidates" ]; then
    say "attempt ${attempt}/${ATTEMPTS}: no Checks run for ${SHA} yet"
    last=""
    sleep "$POLL_SECONDS"
    continue
  fi
  state=""
  for run_id in $candidates; do
    jobs="$(gh api "${api}/runs/${run_id}/jobs?per_page=100" 2>/dev/null || echo '{"jobs":[]}')"
    verdict="$(grade <<< "$jobs")"
    state="${verdict%% *}"
    detail="${verdict#* }"
    [ "$state" = skipped ] || break
  done
  last="$state"
  case "$state" in
    pass)
      say "Checks passed for ${SHA} — run ${run_id}"
      summary "Checks green for \`${SHA}\`: ${runs_url}/${run_id}"
      exit 0
      ;;
    fail)
      say "::error::Checks failed for ${SHA} (${detail}). Nothing was shipped. See ${runs_url}/${run_id}"
      summary "### Stopped — Checks are red" "" "\`${detail}\` failed on \`${SHA}\`, so nothing was shipped." "" "[Checks run](${runs_url}/${run_id})"
      exit 1
      ;;
    cancelled)
      tip="$(gh api "repos/${REPO}/git/ref/heads/${BASE_BRANCH}" 2>/dev/null | jq -r '.object.sha // ""' 2>/dev/null || true)"
      if ! [[ "$tip" =~ ^[0-9a-f]{40}$ ]]; then tip=""; fi
      if [ -n "$tip" ] && [ "$tip" != "$SHA" ]; then
        say "::notice title=Superseded by a newer commit on ${BASE_BRANCH}::Checks on ${SHA} was cancelled (${detail}), and ${BASE_BRANCH} has moved on to ${tip}. That commit's own run of this pipeline ships these changes with its own, so this run ships nothing."
        output "superseded=true"
        summary "### Superseded by a newer commit — nothing shipped from this run" "" "Checks on \`${SHA}\` was cancelled (\`${detail}\`), and \`${BASE_BRANCH}\` has moved on to \`${tip}\`." "" "[Cancelled Checks run](${runs_url}/${run_id})"
        exit 0
      fi
      say "attempt ${attempt}/${ATTEMPTS}: Checks on ${SHA} was cancelled (${detail}) and ${BASE_BRANCH}'s tip reads '${tip:-unreadable}', so nothing newer will ship it; waiting for a re-run or a dispatch of Checks"
      ;;
    skipped)
      say "attempt ${attempt}/${ATTEMPTS}: run ${run_id} skipped ${detail} because a pull request run proved ${SHA}, and no proof has been confirmed here yet; looking again"
      ;;
    *)
      say "attempt ${attempt}/${ATTEMPTS}: still waiting on ${detail}"
      ;;
  esac
  sleep "$POLL_SECONDS"
done

budget="$(( ATTEMPTS * POLL_SECONDS / 60 )) minutes"
case "$last" in
  cancelled)
    say "::error::Checks on ${SHA} was CANCELLED, not failed (${detail}), and nothing re-ran it within ${budget}. ${BASE_BRANCH}'s tip read '${tip:-unreadable}' at the last look, so no newer run will ship this commit, and nothing has been shipped from this one. Re-run that Checks run (or dispatch Checks on ${BASE_BRANCH}), then re-run this workflow."
    summary "### Stopped — Checks on this commit was cancelled, not failed" "" "Nothing was shipped. Re-run the Checks run, then re-run this workflow." "" "[Checks run](${runs_url}/${run_id})"
    ;;
  skipped)
    say "::error::Checks run ${run_id} skipped ${detail} on ${SHA} because a pull request run proved the commit, but no pull request run could be confirmed here within ${budget}. Nothing was shipped. Dispatch Checks on ${BASE_BRANCH}, which runs every job, then re-run this workflow."
    ;;
  *)
    say "::error::timed out after ${budget} waiting for the Checks jobs on ${SHA}. Nothing was shipped. If the suite is genuinely this slow now, raise ATTEMPTS rather than deleting the gate."
    ;;
esac
exit 1
