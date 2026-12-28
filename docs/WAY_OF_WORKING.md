# Way of working

These rules hold in both portals, and this file is the same in both. Each rule names the incident
that caused it. CI enforces what it can; [CI.md](CI.md) §1.8 describes the two CI tiers.

## 1. Only the coordinator touches shared state

- Only the coordinator merges, cancels, reruns or updates a branch.
- Everyone else writes code on their own branch, pushes, and reports. Nobody else waits on a CI
  queue or watches runs.
- Nobody cancels a run by hand. A new push to a pull request cancels that pull request's older run;
  pushes, schedules and dispatches never cancel.

Incidents: a running 37-minute bench was force-cancelled; a mass update-branch queued 446 jobs on
2026-12-12; one finishing pass spent 130 steps watching queues.

## 2. One short-lived branch per batch

- `main` is the only branch that stays on the remote. A batch of work goes on one short-lived branch,
  with the same name in both portals, so each repository's shared-file checks find the other's branch.
- The full CI tier runs on that branch's pull request into `main`. A draft pull request runs it too.
- Every other pull request runs the fast tier. Add the `full-ci` label only when a change needs the
  heavy jobs before it joins the batch.
- A release lands on `main` as a local fast-forward push of that branch, and the branch is deleted
  straight after. Never use the merge button or update-branch: both write GitHub as the committer.

## 3. Commits

- Author and committer are `ankits1802`, with the address the `Commit identity` job accepts (`WANT`
  in `.github/workflows/checks.yml`), set in each clone's git config.
- No trailers: no `Co-Authored-By:`, no `Signed-off-by:`, no "Generated with".
- No code comments. Keep only functional directives.
- Never mention AI in code, commits, pull requests or documents.
- GitHub's merge and update-branch commits break this rule, because GitHub is their committer.
- The `Commit identity` job in Checks fails a pull request that breaks any of these, names each
  commit and why, and prints the fix. Only the coordinator runs that fix, a `git rebase -r` with
  the author reset.

## 4. Tests

- Never loosen a test to make it pass. Find the cause and fix it.

Incident: P2b.

## 5. Deletions and worktrees

- Delete by literal path only. Never use a glob, the working directory or a parent of it.
- In a worktree whose `node_modules` is a junction, never run `git clean`, `git worktree remove` or
  `npm install`.

Incident: the 04:16 `node_modules` wipe.

## 6. Runners

- If a tool is missing on an `iit-fast` runner, ask for it to be installed on the runner machine
  through its mailbox. Never add a workflow workaround.
- Never route a deploy job, or any job that holds a production secret, to a self-hosted runner.

## 7. Generated files

- Regenerate a generated file with its script. Never hand-merge one.
- Regenerate `docs/REPO_FACTS.md` after `git add`, because it counts tracked files.

## 8. Releases

- Release one batch.
- Before release, the full tier and the E2E runs against production pass.
- Deploy both portals together.
- After deploy, verify the live SHA on each platform.

## How this document is kept true

| Claim | Kept true by |
|---|---|
| The commit rules in §3 | the `Commit identity` job in `.github/workflows/checks.yml` |
| The tiers and cancellation in §1 and §2 | `.github/workflows/checks.yml` and `.github/workflows/design-fidelity.yml`, described in [CI.md](CI.md) §1.8 |
| Everything else | Nothing mechanical. When an incident adds or changes a rule, add it here with the incident, in both portals |
