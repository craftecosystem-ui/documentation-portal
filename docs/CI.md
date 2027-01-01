# Continuous integration and delivery

Everything that happens automatically when you open a pull request or push to `main`, why it happens
in that order, and every secret it needs. Sister documents:

- [docs/RELEASING.md](RELEASING.md) — cutting a signed Android release. The tag-driven publish
  pipeline is described there in full; this document only says where it sits.
- [docs/DEPLOYMENT_VERCEL.md](DEPLOYMENT_VERCEL.md) — the Vercel project itself (env vars, domains).
- [backend/DEPLOY_AWS.md](../backend/DEPLOY_AWS.md) — the EC2/S3/CloudFront side.
- [docs/ENVIRONMENT.md](ENVIRONMENT.md) — every environment variable, per service.

---

## 1. The pipeline

**The workflow files fall into groups that do not talk to each other.** Only the first group is a
chain; the rest are named here rather than counted, because a count is the one fact a new file
falsifies silently.

1. **The deploy chain** — three workflows, chained. One push to `main` walks the whole chain.
2. **The checks** — `checks.yml`, on **every** pull request and every push to `main`. Runs the tests.
   Deploys nothing.
3. **The release** — `publish-android.yml`, on a `v*` **tag** only. The only thing in this repository
   that can reach a handset.
4. **The crons** — `keep-supabase-active.yml` and `backup-db.yml`. Neither asserts anything about the
   code.
5. **The emulator smoke** — `android-emulator.yml`, run by hand only (`workflow_dispatch`, since
   2026-10-09). Boots an emulator and drives the debug APK through what targetSdk 37 changed. Gates
   nothing.
6. **The uptime probe** — `monitor.yml`, every 15 minutes (since 2026-10-17). Watches production;
   says nothing about the code.
7. **The live specs** — `e2e-live.yml`, run by hand, and on a push that changes it or the session-join spec (since 2026-10-20). Stands up a throwaway
   API, database and web build on one runner, seeds one admin and runs the signed-in Playwright
   specs (default: `e2e/scan-session-join.spec.ts`). Gates nothing.
8. **Code scanning** — `codeql.yml`.
9. **Google sign-in on devices** — `google-signin-devices.yml`, on a push that touches the sign-in
   code, or by hand. Drives the Google button in emulated phones and tablets. Gates nothing.
10. **The README check** — `readme-check.yml` (since 4 Nov 2026), on any change to `README.md`, a Markdown file
    under `docs/` or `.claude/skills/`, or the README kit. Rebuilds the kit's SVGs and fails on drift,
    checks every SVG and image reference, renders every mermaid block in mermaid-cli (on the mermaid
    release github.com ships) and the Markdown through `gh api markdown`, then opens every file with a
    mermaid block on github.com with Playwright and fails on a block GitHub cannot draw, a label that
    prints an HTML tag or entity raw, or a label wider than its box. It uploads the `github-mermaid`
    screenshots and a `readme-preview` artifact with light, dark and reduced-motion screenshots. The rules are in [readme-kit/README_STYLE.md](readme-kit/README_STYLE.md).
    Since 2026-12-24 a pull request that leaves the kit and the workflow alone renders through
    `gh api markdown` and opens on github.com only the Markdown files it changed, and skips github.com
    when none of them has a mermaid block; a manual run checks every file. A push no longer runs it,
    because every push to a release's branch also updates its pull request, which ran the same
    check on the same tree.
11. **Design fidelity** — `design-fidelity.yml`, on every pull request and by hand: the approved
    boards beside the web and Android builds at board size. Gates no deploy.
12. **The hotfix gate** — `targeted-tests.yml`, on a push to `hotfix/**` and by hand: the files in
    `backend/tests/targeted.txt` against a database ([RELEASE.md](RELEASE.md), Hotfix deploy).
13. **Production checks before a release** — `release-gate.yml` and `e2e-production-android.yml`, by
    hand only: read-only checks and journeys against production ([RELEASE.md](RELEASE.md), Release gate).
14. **Speed and size** — `gradle-home.yml` (a push to `main` that changes the Gradle build files, and
    by hand: saves the Gradle home the pull request jobs restore, §1.11), `perf-bench.yml` (a pull
    request that changes the backend code, schema or lock: hot endpoints before and after),
    `perf-android.yml` (by hand: the release APK, R8 and the Baseline Profile), `trace-bench.yml` (a
    pull request that changes the trace engine, §1.11) and `trace-runtime-apk-size.yml` (a pull request
    that changes the APK's build or shrink rules: the release APK before and after).
    `speech-try-out.yml` (a push to `tinyasr` that touches `android/`, and by hand) builds a debug APK
    without the production address, with every speech language on and an x86_64 engine for the
    emulator ([SPEECH_PACKS.md](SPEECH_PACKS.md)). Gates nothing.
15. **Operations, by hand** — `ops-import-drive-workshops.yml`, `ops-import-transcript-insights.yml`
    (also on a push that changes its script or plan), `ops-refine-records.yml`,
    `ops-settle-workshop-records.yml` and `ops-share-fourth-toolkit.yml`: one-off data steps on
    production, each a dry run unless `apply` is set ([RELEASE.md](RELEASE.md)).

```mermaid
%%{init: {"theme":"base","fontFamily":"Inter, ui-sans-serif, system-ui, -apple-system, Segoe UI, Roboto, Helvetica, Arial, sans-serif","themeVariables":{"fontSize":"15px","primaryColor":"#F2E9FE","primaryTextColor":"#1E1B2E","primaryBorderColor":"#9148D2","secondaryColor":"#FAEECD","secondaryTextColor":"#1E1B2E","secondaryBorderColor":"#CD9200","tertiaryColor":"#F3F1FA","tertiaryTextColor":"#1E1B2E","tertiaryBorderColor":"#A7A3BC","mainBkg":"#F2E9FE","nodeBorder":"#9148D2","nodeTextColor":"#1E1B2E","lineColor":"#AA69E9","textColor":"#857F9E","edgeLabelBackground":"#F9F5FF","clusterBkg":"#F9F5FF","clusterBorder":"#D6B6FB","titleColor":"#762CB1","noteBkgColor":"#FAEECD","noteTextColor":"#1E1B2E","noteBorderColor":"#CD9200","actorBkg":"#F2E9FE","actorBorder":"#9148D2","actorTextColor":"#1E1B2E","actorLineColor":"#AA69E9","signalColor":"#AA69E9","signalTextColor":"#857F9E","labelBoxBkgColor":"#F2E9FE","labelBoxBorderColor":"#9148D2","labelTextColor":"#1E1B2E","loopTextColor":"#857F9E","activationBkgColor":"#E7D5FE","activationBorderColor":"#9148D2","sequenceNumberColor":"#FFFFFF","transitionColor":"#AA69E9","transitionLabelColor":"#857F9E","stateLabelColor":"#1E1B2E","stateBkg":"#F2E9FE","compositeBackground":"#F9F5FF","compositeTitleBackground":"#F2E9FE","attributeBackgroundColorOdd":"#FFFFFF","attributeBackgroundColorEven":"#F9F5FF","relationColor":"#AA69E9","relationLabelBackground":"#F9F5FF","relationLabelColor":"#1E1B2E"}}}%%
flowchart LR
    PR([pull request]) --> C["<b>checks.yml</b><br/>Checks"]
    P([push to main]) --> C
    P --> B["<b>deploy-backend.yml</b><br/>Deploy backend to EC2"]
    C -.->|polled by<br/>wait-for-checks| B
    B -->|workflow_run:<br/>success only| F["<b>deploy-frontend.yml</b><br/>Deploy frontend to Vercel"]
    C -.->|polled by<br/>wait-for-checks| F
    F -->|workflow_run:<br/>any outcome| A["<b>android-build.yml</b><br/>Android build"]
    A --> R([app-debug.apk artifact])
    T([push tag v*]) --> V["<b>publish-android.yml</b><br/>Publish Android release"]
    V --> H([signed APK on handsets])
```

~~Note what that diagram does **not** contain: an arrow from `checks.yml` into the deploy chain.~~
**The two dotted arrows are a WAIT, not a trigger.** A workflow still cannot `needs:` a job in another
workflow file. Instead each deploy workflow carries a `wait-for-checks` job that polls the REST API
for the `checks.yml` run at the exact SHA it is about to ship, and refuses to hand over to its
`deploy` job until `Backend tests`, `Web typecheck, lint and unit specs` and `Docs check` are green.
The backend's copy landed first (`deploy-backend.yml`) and runs only when `backend/` changed. The
frontend's copy landed on 2026-10-09 and covers the push the backend's cannot see: a frontend-only
push, which until then was published without anything waiting on Checks. Both skip the wait on a
manual dispatch, which is the documented emergency override (§4). A Checks run that was
**cancelled** is not a failed one (since 2026-10-09): when a newer push to `main` cancels it, the wait
ends green as *superseded* and the newer commit's own run ships both (§6). See **The checks** below,
under "it runs; it does not gate", for what this still does not cover.

Both waits run `scripts/ci/wait_for_checks.sh` (2026-12-24), identical in designer-portal and compared
by `peer_checkout.sh`. **It accepts the pull request run first.** A release reaches `main` by
fast-forwarding it to the release's short-lived branch, so the commit on `main` is the head of a pull
request whose Checks ran in full. The script takes that run, and the deploy starts at once instead of
waiting about eight minutes for the push run, when the run's event is `pull_request`, its `head_sha`
is the exact commit, it ran in this repository from this repository's branch, it completed `success`
with each of the three gating jobs `success` and no other job skipped, a pull request into `main` from that branch has that
commit as its head, and `compare/<that pull request's base>...<commit>` shows the base is an ancestor,
so the run's merge ref had the same tree. Any API or `jq` failure counts as no proof, never as a pass.
With a proof it runs `peer_checkout.sh` against `designer-portal@main`, so a lone push still stops the
deploy. Each wait job checks out its own workflow's commit, never the commit it grades, so the script
it runs has already been reviewed onto that branch (2026-12-24, after CodeQL's
`actions/cache-poisoning/poisonable-step`). When `main` has moved on while the backend deployed, that
commit is not the one graded, so the frontend's wait reports the run superseded and publishes nothing;
the newer commit's own run ships the frontend. The same script in `proof` mode runs in the `Changed
areas` job of the push run, and when it finds the proof, `Backend tests` and the web job skip there.
Without a proof it polls the push run as before; a skipped gating job is never a pass. The budget is
120 polls twenty seconds apart in the backend's wait and 60 in the frontend's; each job's
`timeout-minutes` (55 and 35) adds the ten minutes the peer check may wait. Both jobs need `actions:
read` and `pull-requests: read`.

| # | Workflow | File | Trigger | What it does |
|---|---|---|---|---|
| 1 | Deploy backend to EC2 | `.github/workflows/deploy-backend.yml` | `push` to `main` | `wait-for-checks` → **the release venv built on the runner** (CPython 3.15.3 from a checksummed python-build-standalone build, the lock, the Prisma client generated from this schema, `pip check` and the app's own imports; named after interpreter, lock and schema, so a code-only release ships none, 2026-10-19) → open port 22 for this runner's /32 → the pinned CPython under `/opt/cpython` if the box lacks it → rsync into the **idle** blue/green port's tree → write and pin `.env` (database URL, CORS, origin secret, provider keys, two-step keys, proxy hops) → `backend/deploy/blue_green.sh release`: migrate through `python -m app.prisma_cli` with the live port still serving, start the idle port, wait for `/health`, reload nginx onto it, stop the old port → ask the transcript providers from the box (status codes only) → close port 22. [backend/DEPLOY_AWS.md](../backend/DEPLOY_AWS.md) has the layout and `blue_green.sh rollback`. |
| 2 | Deploy frontend to Vercel | `.github/workflows/deploy-frontend.yml` | `workflow_run` on **1** completing | gate → `wait-for-checks` (2026-10-09) → `vercel pull` → **refuse any project but `field-repository`** → **assert the pulled env carries what the app needs** (every `NEXT_PUBLIC_*`, `[SENSITIVE]` placeholders included), and *warn* when the project's Node.js Version is not `engines.node` → `vercel build --prod` → print the Node runtime the functions were stamped with → **assert those values actually reached the bundle** → `vercel deploy --prebuilt --prod` → **prove the production domain resolves to the new deployment, and `vercel promote` it when a rollback has turned auto-assignment off** (2026-10-09) → smoke-check the alias → **assert the bundle the CDN serves is the one that was verified**, starting with which deployment it is |
| 3 | Android build | `.github/workflows/android-build.yml` | `workflow_run` on **2** completing, plus `pull_request` filtered to `android/**` | JDK 27 → `compileDebugKotlin` → `testDebugUnitTest` plus the five core modules' `test` (ParityTest among them, since 2026-10-09) → `assembleDebug` → upload APK, with `lintDebug` (a gate since 2026-10-09) in its own job beside it since 2026-12-24. After the deploy it builds nothing when the pull request run of this workflow already built and linted the same commit (the proof `scripts/ci/wait_for_checks.sh` makes for the deploys), so the debug APK of a release is that run's `app-debug-<sha>` artifact. **Debug variants only.** Nothing it produces can install over a release build, and nothing it produces reaches a phone. |
| 4 | Checks | `.github/workflows/checks.yml` | `pull_request`, `push` to `main`, manual | Independent jobs; the three that gate a deploy are the backend suite, the web typecheck/lint/unit specs and the documentation check, and the rest are listed under **The checks** below (browser specs, database tests, questionnaire parity, the deploy scripts, the comment stripper). **No `paths:` filter**; since 0.0.15 a first `Changed areas` job lets a pull request that touches only `android/` skip the database suites and the browser jobs, never the three that gate (*CI speed* below). |
| 11 | README check | `.github/workflows/readme-check.yml` | `pull_request` touching `README.md`, `docs/**/*.md`, `.claude/skills/**` or the kit; manual | Kit assets match `kit.json`, SVG rules and an XML parse, image references and budgets, every mermaid block renders in mermaid-cli, GitHub renders the Markdown, and github.com draws every mermaid block (Playwright; errors, raw tags or entities and clipped labels fail); `github-mermaid` and `readme-preview` artifacts. |
| 5 | Publish Android release | `.github/workflows/publish-android.yml` | `push` of a `v*` **tag**, plus a manual dry run | Builds and **signs** the release APK on the runner, proves the signer against `ANDROID_RELEASE_CERT_SHA256`, uploads it, and `POST`s `/api/app/release` so the in-app updater offers it. See [RELEASING.md](RELEASING.md). |
| 6 | Keep Supabase active | `.github/workflows/keep-supabase-active.yml` | nightly cron | Pings Postgres so Supabase does not pause the free-tier project. |
| 7 | Back up the database | `.github/workflows/backup-db.yml` | cron 21:47 UTC (03:17 IST) and 09:53 UTC, plus manual | The night run `pg_dump`s to S3 and writes the week's copy under `weekly/`. The afternoon run checks the newest dumps with `scripts/ci/backup_freshness.sh` (0.0.9): it expects the dump the schedule says should exist by now, today's IST date once IST is past 03:17 plus 6 hours of grace and yesterday's before that, not simply today's; it fails when that dump is missing, when the newest nightly was written more than 26 hours before its deadline, or when the newest weekly copy is over 8 days old. `scripts/ci/test_backup_freshness.sh` pins the verdict against fixed clocks in Checks → Deploy scripts. |
| 8 | Android emulator smoke | `.github/workflows/android-emulator.yml` | manual only (`workflow_dispatch`; inputs `api-level`, default `37.2`, and `target`, default `google_apis_ps16k`) | Two parts since 0.0.15, each on its own emulator (*CI speed* below). Builds the same debug APK as row 3, and the release variant unsigned to check what its manifest declares (target 37, no local-network permission); boots an emulator and runs `android/scripts/emulator-smoke.py`: launch, edge-to-edge insets in portrait, landscape and at a large-screen size, back and home, and — with a second debug build aimed at a stub on the runner — the Android 17 local-network permission. Screenshots and logcat come back as an artifact. Signs nothing in, publishes nothing. |
| 9 | Uptime probe | `.github/workflows/monitor.yml` | cron every 15 minutes, plus manual | Asks production four questions from a GitHub runner: is the API up (`/health`), can it reach the database in under 2000 ms (`/health/ready`), does the web app serve its home page, and is the Android App Link file (`/.well-known/assetlinks.json`) served as JSON for `com.fieldrepository.app` with the release certificate from `ANDROID_RELEASE_CERT_SHA256`. Any red check fails the run and opens an issue labelled `outage` (updated, not duplicated, while it lasts); the first all-green run comments and closes it. The `outage` label is reserved for the probe: it only edits or closes an issue it opened itself (marked by a hidden `outage-signature` line), so an issue a person labels `outage` by hand stays open until a person closes it. Same shape as designer-portal's. It runs on GitHub, so a GitHub outage silences it; a free external checker on `/health/ready` is the upgrade. |
| 10 | Live end-to-end specs | `.github/workflows/e2e-live.yml` | manual (`workflow_dispatch`; input `specs`, default `e2e/scan-session-join.spec.ts`), and `push` touching the workflow or that spec | A pgvector Postgres service container, `prisma migrate deploy`, `scripts/seed_admin.py` with a throwaway password written in the workflow, the API on the runner, `next build` + `next start`, Chromium, then the named specs. No repository secret is read and nothing reaches production. Report and traces come back as an artifact on failure. |

**Rows 3 and 5 are the two halves of one rule worth stating plainly: `android-build.yml` builds
DEBUG and only debug, and `publish-android.yml` is the only workflow that reaches a handset.** A
debug-signed APK cannot install over a release-signed one and the in-app updater will not offer it;
a release is a deliberate act with a tag behind it, a key on the runner, and a signer check. The
build fielded before the first tagged release was the exception that motivated all of this — it was
signed with the Android **debug** key by hand, which [RELEASING.md §0](RELEASING.md) explains at
length; every build published since came through `publish-android.yml`, the latest `v0.0.12`
(code 49) on 2026-12-28.

### Why the order is a dependency, not a preference

**Backend before frontend.** The browser calls the FastAPI box **directly**; there is no Next.js
proxy or rewrite in front of it (DEPLOYMENT_VERCEL.md §0). So the bundle Vercel publishes assumes
every endpoint it calls already exists. A single commit routinely adds a page *and* the API route
that page reads — if the Vercel deploy wins that race, the live site spends the gap calling routes
that answer `404`, which users see as empty lists, failed saves and "Failed to fetch" toasts. The
window is not theoretical: the old release keeps serving until the new one answers `/health`
(blue/green, since 2026-10-19), so for the minutes a backend deploy takes, a freshly shipped frontend
would be talking to the previous API. Backend first, frontend second, always.

**Android last, and unconditional.** Stage 3 builds a **debug** APK; it deploys nothing. (Getting a
build onto phones is a separate deliberate act with its own workflow and its own trigger: the in-app
OTA updater compares `versionCode` against a *release-signed* APK, and `publish-android.yml` is the
only thing that can produce one. Nothing in **this chain** can reach a device.) It is ordered
last only because it is the cheapest and least urgent stage, and running it first would delay the
deploys. It deliberately has **no success gate**: a build gate's inputs are the source tree, not the
state of the servers, so "does the Android app still compile?" is a question you want answered *more*
urgently when a deploy just failed, not less. Gating it would hide a Kotlin compile break behind an
unrelated infrastructure failure.

### What actually runs, per kind of change

The backend workflow has **no `paths:` filter** — it starts on every push to `main` and decides for
itself whether to touch EC2. That is the fix for the obvious `workflow_run` dead-lock: if stage 1
were filtered to `backend/**`, a frontend-only push would never start it, so stage 2 would never be
triggered and the frontend would never ship. Instead, each stage decides for itself.

**Neither stage asks the per-push question any more — changed 2026-09-20.** Stage 1's `changes` job
used to diff the PUSH RANGE alone and publish the answer as the `pipeline-changes` artifact, which
stage 2 then downloaded and skipped on. That made deploy eligibility a pure function of ONE PUSH,
with nothing comparing it against what is deployed — and when a deploy fails, the next push silently
inherits a wrong answer in the dangerous direction. Stage 1 now UNIONS the push range with the range
from the last commit it actually deployed (a run whose `deploy` job itself concluded success, since
a run that skipped its deploy also goes green). Stage 2 reads the commit the Vercel production alias
is serving (`meta.deployedCommitSha`, stamped by its own deploy step) and diffs that against what it
would publish. Anything either cannot determine — API down, first deploy, force-pushed history —
**deploys**.

The `pipeline-changes` artifact is still UPLOADED by stage 1 and is now read by nobody. It is kept
rather than deleted because removing a producer is its own change with its own readers to check;
if it is ever wired to a gate again it may only turn a deploy ON, never off.

| Push touches | 1 · backend deploy | 2 · frontend deploy | 3 · Android build | 4 · Checks |
|---|---|---|---|---|
| `backend/**` only | **runs**, after Checks is green on that SHA | skipped (nothing to publish) | runs | **all three jobs** |
| `frontend/**` only | skipped (run still succeeds) | **runs**, after Checks is green on that SHA | runs | **all three jobs** |
| `android/**` only | skipped | skipped | **runs** | **all three jobs** |
| several areas | **runs**, after Checks is green | **runs**, after 1 is green *and* Checks is green | runs | **all three jobs** |
| docs only | skipped | skipped | runs | **all three jobs** |
| backend deploy **fails** | ❌ red | **refuses to deploy**, says why in the summary | still runs | unaffected |
| **Checks red** | **refuses to deploy** *if `backend/` was touched*: its wait is scoped to that | **refuses to deploy** whatever changed (since 2026-10-09) | still runs — `android-build.yml` has no conclusion filter | ❌ red |

Anything the diff cannot be computed for — manual dispatch, the first push of a branch, a force-push
that orphaned the previous head — is treated as "everything changed". The pipeline over-deploys
rather than silently skipping a real change.

The Checks column has one value on purpose. `checks.yml` carries no `paths:` filter and never skips a
job, which is the difference between it and everything else in that table; the reasoning is in the
next section and, at length, in the header of the workflow itself.

**On a pull request, only rows 3 and 4 are reachable at all** — the deploys fire on `push`/
`workflow_run`, so nothing in columns 1 and 2 runs before a merge. And row 3 is path-filtered
(`android-build.yml:8-10`), so a pull request that touches only `backend/` or `frontend/` gets
exactly one workflow: this one.

### The three assertions stage 2 makes about the environment

Added after a green pipeline shipped a live site nobody could log in to. Each is a separate step,
and each fails the run loudly:

1. **After `vercel pull`** — every variable the app cannot run without is present in the pulled
   environment. A variable typed **Sensitive** in the dashboard is withheld from `vercel pull` by
   design; because the build happens on a GitHub runner rather than on Vercel, Next.js then inlines
   `undefined` and *both the build and the deploy still succeed*.
2. **After `vercel build`** — those values are actually present in the compiled output. The pull
   succeeding does not prove the build consumed them.
3. **After deploy** — the bundle the CDN is serving is the one that was verified. The step fetches
   `/login`, walks its JavaScript chunks, and confirms the API host appears in them.

Assertion 3 is the one that catches a class the other two cannot: a correct build published behind a
stale alias. Together they turn "the site is live but nobody can log in" from a support ticket days
later into a red run in five minutes.

**A host search cannot tell one good build from another, so since 2026-10-09 identity is asserted
first.** After an Instant Rollback (the dashboard button, or `vercel rollback`), Vercel turns **off**
auto-assignment of production domains: every later `vercel deploy --prod` is *staged*, never receives
`field-repository.vercel.app`, and still exits 0, while the site stays on the rolled-back build until a
deployment is promoted ([Vercel: Undo a rollback](https://vercel.com/docs/instant-rollback#undo-a-rollback)).
That build answers 200 and carries the same API host, so the smoke check and assertion 3 both passed
it, and production would have frozen behind green runs. The step *Prove production is serving this
deployment* now reads which deployment the domain resolves to, through the same Vercel API call the
gate already makes, and compares it with the upload. If they differ it runs `vercel promote` on the
new deployment, which moves the domains and turns auto-assignment back on, reads again, and fails the
run if production is still elsewhere. Assertion 3 repeats the identity read before it searches the
bundle.

### The checks

`.github/workflows/checks.yml`. Until it landed, **this repository ran no test automatically** — the
1000-plus backend cases, the web unit specs and the Kotlin suite all existed, all passed, and nothing
executed any of them unless a human typed the command. A pull request could break any of them and
still show a clean list of checks.

Three jobs, deliberately independent, so one red does not hide another's answer:

| Job (the name branch protection needs) | Where it runs | What it runs |
|---|---|---|
| **Backend tests** | `backend/` | Python 3.15.3, the release the EC2 box runs → `pip install -r requirements.lock` → `pip install --no-deps -e .` → `pip check` → `python -m prisma generate` → `python -m pytest -rf --durations=15` |
| **Web typecheck, lint and unit specs** | `frontend/` | Node 26, read from `engines.node` in `frontend/package.json` → npm 12 (*npm 12 and the install-script policy* below) → `npm ci` → `npx tsc --noEmit` (TypeScript 7) → `npx tsc6 --noEmit` (TypeScript 6, what `next build` runs; *The web app's two TypeScripts* below) → `npm run lint` → the trace engine's manifest and pairing checks (`scripts/tools/trace_engine_manifest.py --check`, `trace_engine_pairing.py`) → `npm run test:unit`, which includes the trace engine's web conformance runner and presets golden |
| **Docs check** | repository root | Node 26 (the same field) → `node docs/tools/check-docs.mjs` → `scripts/tools/trace_engine_spec.py --check` (the trace engine's generated files are current) |

The other jobs in the same file run beside those three and are just as red when they fail; they are
not named in `GATING_JOBS`, so a deploy does not wait on them:

| Job | What it runs |
|---|---|
| **Backend database tests (1 of 2)**, **(2 of 2)** | the suites that need a migrated Postgres, against a service container, split by test file into two shards (*CI speed* below) |
| **Failing-first proofs** | each entry in `backend/tests/failing_first.json` fails with its fix reverted and passes at this commit (*CI speed* below) |
| **Map coverage view in a browser**, **Questionnaire screens in a browser**, **Transcript viewer in a browser**, **Back to the list in a browser** | Playwright specs for that screen in Chromium |
| **Web outbox against a real stack** | the web outbox replaying against a real API and database on the runner |
| **Questionnaire unify backfill** | the questionnaire backfill before and after the U0 migration, then the deferred migrations, on an empty Postgres |
| **Questionnaire parity (both portals)** | the shared manifests, the schema fragment and `shared/questionnaire-features.json`, checked against a checkout of designer-portal, and `shared/trace-engine.sha256` against designer-portal's copy (a warning while that checkout predates it) |
| **Deploy scripts** | shellcheck, `backend/deploy/test_blue_green.sh` (the release logic against stubs), `scripts/ci/test_backup_freshness.sh` (the backup verdict against fixed clocks), `scripts/ci/test_peer_checkout.sh` (the peer checkout against a local peer that pushes late, moves on or differs) `scripts/ci/test_await_backend_release.sh` (the Android publish gate against stubbed deploy runs and `/health`), `scripts/ci/test_wait_for_checks.sh` (the deploy wait against stubbed Checks runs and pull requests) and `scripts/ci/test_carry_results.py` (§1.13) |
| **Shared-file manifests** | `scripts/sync_data_report.py --check`, `scripts/sync_field_voices.py --check` and `scripts/sync_trace_engine.py --check`, the same verdict a local run gives |
| **Comment stripper** | `scripts/tools/strip_comments.py`: its self-test, a stripped copy that still parses (Python, TypeScript, shell), then `--check`, which fails when any comment is left in code (since 4 Nov 2026). Since 0.0.12 (5 Nov 2026) a quoted heredoc that feeds a shell, such as `ssh host 'bash -s' <<'REMOTE'` or a `cat <<'REMOTE'` group piped into one, is read as shell code, so its comments are stripped and checked too, while shebangs, `shellcheck` directives, unquoted heredocs and data heredocs stay; `scripts/tools/verify_strip_workflows.py` then runs `bash -n` over every POSIX `run:` script and every such heredoc body, committed and stripped |

Measured on the tree the workflow landed with (2026-09-14, on a laptop — a runner will differ):
pytest 1019 passed in 54 s, `tsc` clean, `eslint` clean, 104 unit specs in 8 s, check-docs in about a
second. Every one of those commands is exactly what the workflow runs, from exactly the directory it
runs it in, so **anything the workflow reports you can reproduce in one line** — see §4.

**There is no `paths:` filter, and one must never be added.** A filter is why `android-build.yml`
cannot see the change that breaks it (next paragraph); the property that makes this workflow worth
having is that *every* pull request runs it. The job-level skip added in 0.0.15 keeps that property:
the workflow still starts on every pull request, the three gating jobs always run, and only an
`android/`-only pull request skips the database and browser jobs (*CI speed* below).

**No secrets.** The backend job exports six obviously-fake placeholder values because
`app.core.config.Settings` refuses to build without `DATABASE_URL`, `JWT_SECRET`, the three `AWS_*`
values and `MASTER_ADMIN_EMAIL` (`backend/app/core/config.py:47`, `:54`, `:80-83`, `:112`) and
`backend/.env` is gitignored, so on a runner there is nothing else for them to come from. Without
them a plain `pytest` does not fail a few tests, it fails to **collect**. The DSN names `ci.invalid`
— a hostname RFC 2606 guarantees can never resolve — and the whole suite passes against it, which is
the measurement that proves nothing in the suite opens a connection. **Do not make any of those
values real, and do not add a database service container.**

#### It runs; it does not gate

Two things this workflow does **not** do, spelled out because a green tick read as more than it is
costs more than no tick at all:

1. ~~**It does not block a merge** until `Backend tests`, `Web typecheck, lint and unit specs` and
   `Docs check` are named as required status checks on `main` (**Settings → Branches**).~~ **It
   blocks a merge through `Checks gate`**, which `main` requires (read 2026-12-26 with
   `gh api repos/:owner/:repo/branches/main/protection`, beside `Design fidelity gate` and `Android gate`).
2. ~~**It does not block a deploy.**~~ **It now blocks both deploys, and it did not used to.**
   `deploy-backend.yml` fires on its own `push: main` trigger, and one workflow cannot `needs:` a
   job in another, so on `main` the checks and the deploy start together and the deploy used to win
   the race: an rsync starts faster than a minute of pytest. The fix this item asked for is in
   place. A `wait-for-checks` job inside each deploy workflow polls for the Checks run at the exact
   SHA being shipped and refuses to hand over until those three jobs are green. The backend's copy
   came first, and the frontend's followed on 2026-10-09 (the diagram above). **What it still does
   not do is block a MERGE**, which is item 1, and a manual dispatch skips both waits by design (§4).

#### What is licensed to fail, and how the ratchets work

Neither the test suite nor the documentation set was green on the day this workflow landed, and a job
that is red on day one is a job somebody disables. Both jobs therefore carry an **explicit,
by-name list of the pre-existing failures** — never a `|| true`, never a `--deselect`, never a bare
count. Everything runs; the listed failures are not fatal; **anything else is red**.

**Backend — none since 2026-10-09. The list is empty, like the docs one, and that is the state to
defend.** It began at four, and both pairs were fixed and their lines deleted on 2026-10-09:

| Test | What was wrong, and the fix |
|---|---|
| `test_public_census.py::test_the_census_is_mounted_at_the_public_path_the_cdn_rule_would_be_scoped_to` | Read `api_router.routes` expecting flattened route objects. Since FastAPI 0.137 that list holds one `_IncludedRouter` per `include_router`, with no `.path`. The tests now ask FastAPI's public `iter_route_contexts`, added in 0.137.2 for exactly this. |
| `test_public_census.py::test_the_census_asks_for_no_token` | Same cause, same fix; the effective route it finds carries router-level dependencies, which is what the test inspects. Deleted in the second test prune, 2026-12-24. |
| `test_manifest_stream.py::test_the_declared_size_refuses_before_a_byte_moves` | On Python 3.13+ `import pydub` failed (PEP 594 removed `audioop`), so the old in-process converter in `data_browser.py` answered 503 before the 413 check (it was replaced in 0.0.12 by the streaming converter, and these two tests with it). `audioop-lts` is now a dependency (marker `python_version >= '3.13'`), and the job runs 3.15.2 like production. |
| `test_manifest_stream.py::test_the_real_length_refuses_what_the_column_lied_about` | Same cause, same fix. |

The census pair is worth reading twice, because it was not a code change: **it was a dependency
upgrade** reaching CI through a `>=` range, with no commit behind it. That is the failure
`backend/requirements.lock` exists to stop (see *The backend dependency lock* below).

**Docs — none. The list is empty, and that is the state to defend.** It began at four:
`docs/REPO_FACTS.md is out of date`, two documents with no "How this document is kept true" section
(`DATASET_API.md`, `DESIGN-claude.md`), and one broken link in `docs/README.md`. None of them
belonged to the change that added the workflow, and the reasoning for licensing them rather than
blocking on them still holds for the next such case: a gate whose green depends on edits to four
documents owned by other people arrives red and gets switched off in a week.

**All four were fixed on 2026-09-14 and their lines deleted.** REPO_FACTS.md was regenerated with
`node docs/tools/check-docs.mjs --write`, which was indeed the most valuable of the four — that
generated file had been reporting the backend suite as 14 files and 260 cases against a real 56 files
and 832 `def test_`, claiming there were no Android tests when there are eight test files, and
telling the reader that neither suite is a CI gate, which this workflow had already made false. The
two missing sections were written; `docs/README.md`'s link to `../DESIGN-claude.md` was repointed
after that document moved into `docs/`, which also turned up the fact that `DATASET_API.md` had never
been in the documentation index at all.

**So `Docs check` is now an ordinary gate: the first `FAIL` line of any kind fails the job.** Adding
a line back to the licensed list is not forbidden, but it is the thing to argue about in review —
for a document that genuinely belongs to another workstream the cheaper mechanism already exists and
is not this list, it is `OWNED_ELSEWHERE` in `docs/tools/check-docs.mjs` (§6), where a finding
becomes a warning that everybody can still see.

**Both lists may only shrink, and that is enforced asymmetrically on purpose.** A *new* failure is an
error and fails the job. A listed failure that starts passing is a `::warning` and a line in the run
summary naming the exact line to delete — not an error, because "your tree got better" must never be
the thing that turns a pull request red. Deleting a line is a one-line reviewable diff; **adding**
one is the thing to argue about in review.

#### What it deliberately does not run

- **No Android job.** `android-build.yml` already compiles Kotlin and runs `:app:testDebugUnitTest`
  on a pull request, and a second Gradle job would spend five more minutes to learn the same thing.
  **What is missing is two lines in that file, not a job here:** its `pull_request` trigger is
  filtered to `android/**` (`android-build.yml:8-10`). Until the Android test prune of 2026-12-13
  the Kotlin suite also read the *web* tree (`WalkthroughStepsTest.kt` held the two walkthroughs
  equal step for step), so a frontend-only pull request could break an Android test nothing ran.
  The prune deleted those source-reading tests; the filter is still worth widening for the shared
  contract files the Kotlin suite reads.
- **~~No `ruff`.~~ A gate since 2026-12-13.** The backend job's `Lint the backend with ruff` step,
  copied from designer-portal's, runs `ruff check .` under designer-portal's `[tool.ruff.lint]`
  selection in `backend/pyproject.toml`, with no per-file ignores. It fails on any finding, and when
  the run sees far fewer than the 712 files measured when it landed.
- **No Playwright end-to-end.** It needs a running app and real credentials. See §5.
- **The database-backed backend tests run in their own job**, `Backend database tests` (`backend-db`,
  since 2026-10-19), against a throwaway `pgvector/pgvector:0.8.7-pg17-trixie` service container: every Prisma
  migration is applied to an empty database (and to a second one for the questionnaire backfill test,
  which deletes every legacy row), the opt-in variables each module reads are set to loopback
  placeholders, and the step fails if any test still skips on one of those gates. `Backend tests`
  stays database-free on purpose. The new job is advisory: the deploys' `GATING_JOBS` do not name it.

### The backend dependency lock

`backend/requirements.lock` (since 2026-10-09) is the pinned resolution every machine installs from:
`checks.yml`'s backend job, the EC2 deploy and `backend/Dockerfile` alike. CI and the box both run

```bash
pip install -r requirements.lock
pip install --no-deps -e .
pip check
```

and the Dockerfile runs the first line only (it puts `app/` on `PYTHONPATH` instead of installing
the project; its comment said why until the comment strip of 4 Nov 2026). `--no-deps` on the editable install keeps the lock
authoritative — without it pip re-resolves `pyproject.toml`'s `>=` floors and can quietly lift a pin
— and `pip check` is what notices when those floors have outgrown the lock. Before the lock, CI took
whatever the index offered each day while the box sat on the versions of its first install, June's,
security advisories included; the two ran different `anthropic` majors.

**Refresh it deliberately, never as a side effect of something else**, resolved for the Python and
the platform that run it everywhere (3.15 on x86-64 Linux since 0.0.7; the lock's header records
`--python-version 3.15`). Since 2026-12-24 it is compiled with uv, which does that from any machine,
with no container:

```bash
cd backend
uv pip compile pyproject.toml --extra dev --upgrade --python-version 3.15 \
  --python-platform x86_64-unknown-linux-gnu -o requirements.lock
```

It is the same recipe the sister repository uses, on the same day, so every package the two locks
share carries the same pin, and the same two traps apply:

* **`--extra dev`, and NOT `--all-extras`.** The `ai-local` extra pulls `rembg` and `onnxruntime` —
  roughly 400 MB of wheels that `backend/pyproject.toml` forbids on the API box.
* **Do not paste the command out of the lock's own header**: it never records `--upgrade`, so it
  reproduces a compile, not a refresh.

Two things to know about the result. It is resolved for Linux: `uvloop` (from `uvicorn[standard]`)
is in it, and uvloop does not install on Windows, so a Windows venv installs the lock without that
one line. And Dependabot cannot refresh it: a pip pull request
raises a floor in `pyproject.toml`, and the lock is recompiled by hand in the same pull request —
`pip check` fails Backend tests until it is.

### The web app's two TypeScripts

Since 2026-10-09 `frontend/` installs two TypeScript compilers on purpose, in the side-by-side
arrangement the TypeScript team documents for 7.0 ("Running side-by-side with TypeScript 6.0" in the
7.0 announcement):

| `frontend/package.json` | What it installs | What it provides | Who uses it |
|---|---|---|---|
| `"@typescript/native": "npm:typescript@^7.1.2"` | TypeScript 7, the native compiler | the `tsc` binary | `npx tsc --noEmit` in `checks.yml`, `npm run typecheck` |
| `"typescript": "npm:@typescript/typescript6@^6.0.2"` | TypeScript 6.0 (6.0.3, through that wrapper's `@typescript/old` dependency) | the `tsc6` binary, and `require("typescript")`: the JavaScript compiler API | `next build`'s type check, which runs `tsc6`; typescript-eslint inside `npm run lint`; the two specs that parse source with the API (`e2e/trace-frame-geometry-unit.spec.ts`, `e2e/trace-frame-panel.spec.ts`) |

**Why not TypeScript 7 alone.** 7.0 ships no JavaScript compiler API: `require("typescript")` on
7.0.2 returns `{ version, versionMajorMinor }` and nothing else. typescript-eslint 8.77.0, the newest
on 2026-12-24, and eslint-config-next 16.5.3 both declare `typescript >=4.8.4 <6.1.0`. Measured with a plain `typescript@7.0.2` and
eslint-config-next 16.4.0: `npm install` succeeds with the peer range reported invalid, and then
every lint stops with `typescript-eslint does not support TS 7.0`, pointing at this setup and at
typescript-eslint#10940, which tracks support for 7.1 and later. The two specs call
`ts.createSourceFile` and `ts.transpileModule`.

**Why `next build` gets 6.** next 16.4 finds its compiler by resolving `typescript/package.json` and
running that package's `bin.tsc`, or failing that a `tsc<N>` entry; here that is `tsc6`. Recorded
from a real build on 2026-10-09: it spawned `node_modules/typescript/bin/tsc6 --showConfig …` and then
`… tsc6 --project tsconfig.json --noEmit …`. So the type check that gates the deploy is TypeScript 6,
and `checks.yml` runs `npx tsc6 --noEmit` beside the 7 check: a file the two ever disagree about fails
before the merge, not in the deploy.

**What else to know.** `tsconfig.json` names `"types": ["node"]`: 6.0 and 7.0 stopped loading every
installed `@types/*` package by default. It is not load-bearing today (`next-env.d.ts` already pulls
Node's types in through `next`'s own reference, and both compilers passed without the line); it
states the dependency instead of inheriting it. No option 7.0 removed is in use. The `next` plugin
listed in `tsconfig.json` runs only in a TypeScript 6 language server, because 7's runs no plugins; an
editor set to the workspace TypeScript should point at `node_modules/@typescript/old/lib`, since the
`typescript` wrapper does not carry `tsserver.js`.

**The day it collapses back to one.** When a typescript-eslint release accepts TypeScript 7 (7.1 or
later), replace both entries with one `"typescript": "^7"`, move the two specs to the 7.x API or to
another parser, and delete the `tsc6` step from `checks.yml`. `next build` needs nothing: given a 7.x
`typescript` package, next 16.4 runs its `tsc`.

### ESLint 10 and the three plugins that predate it

The web app lints with ESLint 10 (10.12.0 on 2026-10-09; ESLint 9 reached end of life on 2026-08-06)
through eslint-config-next 16.4.0 and an unchanged `frontend/eslint.config.mjs`. Three plugins inside
eslint-config-next, each at its newest release, still declare `eslint` 9 or older as their peer:
eslint-plugin-react 7.37.5, eslint-plugin-import 2.32.0 and eslint-plugin-jsx-a11y 6.10.2. So
`npm ci` prints three `ERESOLVE overriding peer dependency` warnings and `npm ls eslint` calls the
install invalid. Both are true and both are expected; the install succeeds.

**Why the rules still run.** ESLint 10 removed the rule-context methods those plugins call
(`getFilename()`, `getSourceCode()`, `getCwd()`, `getPhysicalFilename()`, `parserOptions`,
`parserPath`). eslint-config-next 16.4.0 wraps eslint-plugin-react and eslint-plugin-import in its
own `fixupPluginRules` (`dist/rule-context.js`), which puts them back. With that shim disabled, every
lint dies with `Error while loading rule 'react/display-name': contextOrFilename.getFilename is not a
function`, the crash vercel/next.js#89764 reports against eslint-config-next 16.3 and earlier.
eslint-plugin-jsx-a11y is not wrapped, and none of the six rules eslint-config-next enables from it
calls a removed method. One behaviour is lost, quietly: eslint-plugin-react's detection of a
component declared only in a comment (`@extends React.Component`) calls `SourceCode#getJSDocComment`,
which ESLint 10 also removed, inside a `try`, so it now answers "not a component"; nothing in this
codebase is declared that way.

**The day it goes.** When those three plugins declare ESLint 10, the warnings stop and nothing else
changes. If eslint-config-next drops its shim first, every lint dies with the error above; the fallback is a flat
config built by hand from `@next/eslint-plugin-next`, eslint-plugin-react-hooks, typescript-eslint,
eslint-plugin-import-x and `@eslint-react/eslint-plugin`, with jsx-a11y wrapped by `@eslint/compat`'s
`fixupPluginRules`, keeping the `react-hooks/set-state-in-effect` override.

### npm 12 and the install-script policy

Since 2026-10-10 the two jobs that install `frontend/` replace setup-node's npm with npm 12 before
installing anything: `checks.yml`'s web job, and `deploy-frontend.yml`'s deploy job, whose
`vercel build` runs `frontend/vercel.json`'s `npm ci` with the npm on PATH. The step is
`npm install --global npm@12`, so every run takes the newest 12.x, the way `check-latest` takes the
newest 26.x. The step stays until the Node in `engines.node` bundles npm 12, and then goes.

**What npm 12 changes here.** It runs a dependency's install script only when the `allowScripts`
field of `frontend/package.json` approves that package, and skips every other one with a warning that
names it. This tree has exactly one dependency with an install script, `unrs-resolver` (the resolver
inside eslint-config-next's TypeScript import resolver), and `allowScripts` approves it at the
version that was reviewed, `unrs-resolver@1.12.2`. Its script is napi-postinstall, which fetches the
platform's native binding only when the binding did not already arrive as an optional dependency;
with this lockfile it always arrives. It is approved rather than denied so that an install behaves
exactly as it did under npm 11.

**When a dependency bump brings an install script**, or moves `unrs-resolver` past the approved
version, `npm ci` prints `install scripts blocked` and names the package. Nothing fails; the script
simply does not run. Read the script, then from `frontend/`, with npm 12, run
`npm install-scripts approve <pkg>` (or `deny <pkg>`) and commit `package.json`;
`npm install-scripts ls` lists anything still unreviewed. npm 11, which local machines and
`frontend/Dockerfile`'s `node:24-alpine` still bundle, ignores the field and runs every install
script, as it always has.

**The Vercel CLI.** `npm install --global vercel@latest` has no `package.json` whose `allowScripts`
could approve anything, so under npm 12 none of its dependencies' install scripts run. The CLI has
one, esbuild's postinstall, which only re-checks a binary that the optional `@esbuild/<platform>`
package already supplied, so the deploy log lists esbuild as blocked and the CLI works without it.

**Not moved.** `keep-supabase-active.yml` installs the repository root with the npm its setup-node
brings; it runs against the production database, so it was not exercised here, and it keeps npm 11
until the Node it uses bundles 12.

---

### CI speed: concurrency, path filters, shards and failing-first proofs (0.0.15)

The account is a free GitHub user with about twenty concurrent jobs across both portals, so 0.0.15
cut the runner time a pull request costs without changing what any job tests. designer-portal's
`docs/CI.md` §1.7 describes the same design.

**Concurrency.** Checks, Android build, Design fidelity and CodeQL each have
`concurrency: { group: <workflow>-<ref>, cancel-in-progress: true }`, so a new push to a pull request
cancels the run for the old head. The key is the pull request number, or the ref outside a pull
request (`android-build.yml` uses `github.event.workflow_run.head_branch` for its `workflow_run`
trigger). `android-build.yml` used to key on the head SHA, which never cancelled anything because
every push has a new SHA. The deploys and the release still never cancel.

**Path filters, job by job.** The workflows still start on every pull request; a first `Changed areas`
job diffs the pull request against its base with plain git (`git diff --name-only base...head`, a
blobless full-history checkout) and the other jobs read its output in their `if:`.

| Change | Skips |
|---|---|
| only `android/**` (Checks) | `Backend database tests` (both shards), `Failing-first proofs`, `Questionnaire unify backfill`, `Web outbox against a real stack` and the five `… in a browser` jobs |
| nothing under `android/**` and not `design-fidelity.yml` (Design fidelity) | `Android screens at board size`, the only emulator a pull request starts. `Board and build side by side` already treats the Android shots as optional |
| nothing under `android/**` or `android-build.yml` (unchanged `paths:`) | the whole Android build |

`android-emulator.yml` runs only by hand, so no change starts it. These are never skipped:
`Backend tests`, `Web typecheck, lint and unit specs` and `Docs check` (the three in `GATING_JOBS`),
plus `Questionnaire parity (both portals)`, `Deploy scripts`, `Shared-file manifests` and
`Comment stripper`. `Backend tests` stays on for Android-only changes because 26 of its test modules
read Kotlin sources under `android/` (contract and parity tests). Pushes to `main`,
`workflow_dispatch`, and pull requests from a `release/*` branch always run everything. If the diff
cannot be computed, everything runs.

~~There is no branch protection on `main` (read 2026-11-08:
`gh api repos/craftecosystem-ui/documentation-portal/branches/main/protection` answers 404, and the
repository has no rulesets).~~ On 2026-12-26 the same call shows `main` protected, requiring exactly
`Checks gate`, `Design fidelity gate` and `Android gate` (not strict). Those gates never skip, so a
skipped job cannot leave a required check pending.

**Shards.** `Backend database tests` is a two-way matrix. `scripts/ci/pytest_shard.py` lists every
`test_*.py` and `*_test.py` under `backend/tests` as pytest would collect them, sorts the paths, and
gives shard *k* the files whose position modulo 2 is *k−1*. It refuses to run if the shards do not
partition the list exactly, or if a shard is empty, so every test file runs in exactly one shard.
The workflow passes `--exclude` for `test_report_budget.py`, which needs LibreOffice and runs in
`Backend tests`, and for `test_report_options_matrix.py`, which runs in `Report workbook budget`;
the script refuses an excluded file that does not exist.
Each shard keeps the check that no test skipped on its database opt-in gate. On run 42405238515, the
suite took 300 s of a 6-minute job.

`android-emulator.yml` is a two-part matrix, `device` and `ui`, each on its own emulator:

- `device` builds the release variant check and the local-network APK, then runs the
  `connectedDebugAndroidTest` classes and `android/scripts/emulator-smoke.py`.
- `ui` installs the debug and test APKs, then runs the five `am instrument` groups (the map, admin,
  focus and static-control classes, plus the questionnaire, forms, transcript and explorer packages).

Every test and check runs in exactly one part. The artifacts carry the part as a suffix:
`android-emulator-smoke-<api>-<target>-<part>`.

Since 2026-12-25 every emulator job, the stack job included, boots the emulator with
`scripts/ci/android_emulator.sh` rather than `reactivecircus/android-emulator-runner`. The API 37.2
image restarted `system_server` shortly after first boot on GitHub's runners: installs in that
window failed with `Can't find service: package`, and the action's own `input keyevent 82` right
after boot failed with `Broken pipe` before the stack proof began. The script creates the AVD,
starts the emulator, runs `scripts/ci/android_settle.sh`, which waits until `system_server` has kept
one pid and the package service has answered for 60 seconds and keeps the logcat and dropbox entries
of any restart it sees, then turns animations off and runs the job's commands. When those fail, it
keeps the whole logcat (`adb logcat -d -b all`) as `emulator/logcat-all.txt` beside the job's other
results.

The logcat the settle step kept on 2026-12-25 (run 51701051397) named the cause of the restarts:
SurfaceFlinger aborting on `Assertion failed: !rcEnc->featureInfo()->hasReadColorBufferDma` every
20 seconds or so. That is the failure the Design Repository met on 2026-10-09: the runner image's
SDK command-line tools were older than 23.0, whose avdmanager writes `target=android-0` for a
minor-versioned image such as `android-37.2`, so the emulator booted without the graphics features
Android 17 needs. The script replaces command-line tools older than 23.0 with 24.0 before it creates
the AVD, and refuses an AVD whose `target=` is not the API level asked for.

**Failing-first proofs.** `backend/tests/failing_first.json` is a JSON array, sorted by `id`, of
`{"id", "tests", "revert", "to"}` entries. `tests` are pytest node ids relative to `backend/`.
`revert` are paths relative to the repository root, and must not include the test files.
`to` is the commit before the fix. The `Failing-first proofs` job checks out the full history, runs
the runner's self-test (`scripts/ci/test_failing_first.py`, with no database), then migrates the same
service databases as `Backend database tests`, with the same environment, and runs
`scripts/ci/failing_first.py`. For each entry, the runner:

1. checks out `revert` at `to` (a path that did not exist at `to` is removed);
2. runs the tests, which must **fail**: exit code 1, at least one failed test, and no errors. A
   collection or import error is a runner failure, not proof;
3. restores the paths from `HEAD`;
4. runs the tests again, which must **pass**, with at least one test executed.

It refuses an entry whose paths are identical at `to` and `HEAD`, or that have local changes. It
writes a proven or NOT proven table to the job summary. An empty array passes. An entry is proof for
the release that adds it: delete it once that release is on `main`.

### 1.8 Two tiers: fast on every pull request, full before a release (2026-12-12)

Every push to every pull request used to run about 25 jobs per portal, whatever changed. On
2026-12-12 that queued 446 jobs. Since then CI has two tiers. This section supersedes any earlier
statement in this file about cancellation or about which jobs a run starts. The rules for who merges, cancels and reruns are in
[WAY_OF_WORKING.md](WAY_OF_WORKING.md).

**Cancellation.** Every workflow with a concurrency key uses
`group: ${{ github.workflow }}-${{ github.event.pull_request.number || github.run_id }}` and
`cancel-in-progress: ${{ github.event_name == 'pull_request' }}`. A new push to a pull request
cancels that pull request's older run. Any other run is its own group, so a push to `main`, a
schedule or a dispatch never cancels or queues behind another run. Deploy, publish and Ops workflows keep their fixed
groups and never cancel. Nobody cancels a run by hand.

**Which tier runs.** The `Changed areas` job in Checks and in Design fidelity writes a `tier`
output. The tier is `full` when any of these holds:

| Event | Tier |
|---|---|
| a pull request whose base is `main` (the release pull request, draft or not) | full |
| a pull request with the `full-ci` label | full |
| `workflow_dispatch` | full |
| a push to `main` | fast, with every area treated as changed |
| any other pull request | fast |

No push to a release's branch starts a run: with the release pull request open, every push
would otherwise start two full runs. The pull request trigger lists `opened`, `synchronize`,
`reopened` and `labeled`, so adding `full-ci` starts a full run at once. Adding
any other label also restarts the pull request's run in its current tier, and cancels the run in
progress.

Heavy jobs test `needs.changes.outputs.tier != 'fast'`, so if `Changed areas` fails they still run.
In the full tier no path filter applies: every job runs, except a job that keeps its green result
from an earlier push of the same pull request (§1.13). A job that reads the picker's `routes`
falls back to the hosted label when `Changed areas` produced no routes.

**The gate.** Checks ends in `Checks gate` and Design fidelity in `Design fidelity gate`. Each gate
runs `if: always()`, needs every other job in its workflow, and fails when any of them failed or was
cancelled. In the full tier it also fails when any of them was skipped, unless an earlier
push's green result was carried over (§1.13; never in Checks). If `Changed areas` failed,
the gate treats the run as full. These two gates are the only checks branch protection should
require. Checks and Design fidelity have no workflow-level `paths:` filter, so their gates always
report.

**The fast tier.** The fast tier runs on every pull request, filtered by the areas it touches:

| Job | Runs in the fast tier when |
|---|---|
| `Backend tests` (one job, no database) | `backend/`, `shared/`, `scripts/`, `.github/actions/` or `checks.yml` changed |
| `Web typecheck, lint and unit specs` | `frontend/`, `shared/`, `scripts/`, `.github/actions/` or `checks.yml` changed |
| `Android build` (its own workflow) | its `paths:` list changed |
| `Trace models conformance` (its own workflow) | its `paths:` list changed |
| `Trace bench` (its own workflow, not a gate) | the trace engine, its bench spec or `trace-bench.yml` changed |
| `README check` (its own workflow) | `README.md` changed |
| `Docs check` (which also fails when `docs/REPO_FACTS.md` is stale), `Comment stripper`, `Shared-file manifests`, `Deploy scripts`, `Questionnaire parity (both portals)`, `Container and manifest packaging` (designer portal only) | always |
| `Commit identity`, `Conflict markers` | always |

A push to `main` has no pull request diff, so every fast job runs. The three jobs in `GATING_JOBS`
(`Backend tests`, `Web typecheck, lint and unit specs`, `Docs check`) are all fast-tier jobs, so the
deploy gate on `main` is unchanged.

**The full tier.** The full tier adds:

- Checks: the database shards (`Backend integration tests` ×3 here, `Backend database tests` ×2 in
  the field repository), `Failing-first proofs`, the questionnaire unify job, the real-stack job, the
  five `… in a browser` jobs, `Report workbook budget` and the request-body contract job.
  On a pull request in the full tier `Backend tests` runs only `test_report_budget.py`, the one
  file that needs LibreOffice, because the database shards run every other file and the deploy
  wait accepts a pull request run only when the whole run passed (§1.1). A dispatched run still
  runs every file there, because for a push or dispatch run the wait reads only the gating jobs.
- All of Design fidelity.
- `Trace runtime APK size`.

CodeQL already runs only for pull requests into `main`, pushes to `main` and its schedule.
`Android instrumented tests` and `E2E live` run only by dispatch, as part of a release.

**The runner picker.** In the fast tier the picker offers only `Backend tests` to the idle `iit-fast`
runners, and only when the backend changed. In the full tier it offers the same heavy jobs as before.
Every fallback to GitHub's runners is unchanged.

**Commit identity.** On a pull request, this job checks out with full history and lists every
commit in `pull_request.base.sha..pull_request.head.sha`. It never uses `HEAD`, which is GitHub's
synthetic merge commit. On any other event it passes with nothing to check. It fails if a
commit's author or committer email is not the job's `WANT` address in `.github/workflows/checks.yml`, or if its message carries a
trailer: any git trailer, `Co-authored-by:`, `Signed-off-by:`, or a line beginning
"Generated with". GitHub's merge and update-branch commits fail too, because GitHub is their
committer. The job names each commit and why, and prints the `git rebase -r` that resets the
author. Only whoever integrates the branch runs it.

**Conflict markers.** This job fails when any tracked file has a line matching
`^(<<<<<<<|>>>>>>>|=======$)`.

**Expected fast-tier time.** This is the `Changed areas` job plus the slowest fast job the change
starts, using the hosted medians in §1.9 and excluding queue time:

- a frontend-only change takes about 8.5 minutes, set by `Web typecheck, lint and unit specs`;
- a designer-portal backend change takes about 4.5 minutes;
- a field-repository backend change takes about 17.5 minutes, because its `Backend tests` alone
  take 17.3 minutes;
- an Android change takes 12 to 17 minutes, set by `Android build`;
- a docs-only change takes about 1.5 minutes.

The 10-minute target holds except for field-repository backend changes and Android changes.

### 1.9 Test inventory

The durations below are medians from the five most recent successful runs of each workflow, read
from the Actions API on 2026-12-12. Each figure is in minutes, from a job's start to its end, so it
excludes queue time. A job that ran on an `iit-fast` runner is counted on that runner. DR is the
designer portal and FR the field repository; "–" means the portal has no such job. No test has been
deleted; the owner decides.

| Workflow / job | DR | FR | Tier | Guards |
|---|---|---|---|---|
| Checks / Changed areas | 0.1 | 0.1 | both | changed areas, tier and runner routes |
| Checks / Commit identity | new | new | fast | commit author, committer and trailers |
| Checks / Backend tests | 4.2 | 17.3 | fast if backend | backend pytest without a database; deploy gate |
| Checks / Web typecheck, lint and unit specs | 8.4 | 8.3 | fast if frontend | tsc, eslint and unit specs; deploy gate |
| Checks / Docs check | 0.2 | 0.2 | fast | docs set, REPO_FACTS and the trace engine's generated files; deploy gate |
| Checks / Comment stripper | 1.2 | 0.9 | fast | no code comments |
| Checks / Shared-file manifests | 0.1 | 0.1 | fast | shared files match their manifests |
| Checks / Deploy scripts | 0.3 | 0.4 | fast | shellcheck on the deploy scripts |
| Checks / Questionnaire parity (both portals) | 1.0 | 0.8 | fast | questionnaire definitions agree across the portals |
| Checks / Container and manifest packaging | 0.2 | – | fast | the manifest tree is present |
| Checks / Backend integration or database tests, per shard | 6.3 ×3 | 21.8 ×2 | full | backend pytest against Postgres |
| Checks / Failing-first proofs | 2.5 | 1.7 | full | each fix's test failed before the fix |
| Checks / Questionnaire unify migration or backfill | 1.4 | 1.3 | full | the unify data migration |
| Checks / real-stack job | 1.7 | 1.7 | full | the web client against a real backend and database |
| Checks / Map coverage view in a browser | 1.9 | 1.6 | full | the map coverage route in Playwright |
| Checks / Questionnaire screens in a browser | 3.6 | 3.3 | full | questionnaire screens in Playwright |
| Checks / Transcript viewer in a browser | 3.0 | 2.5 | full | the transcript viewer in Playwright |
| Checks / Data explorer in a browser | 6.0 | 6.8 | full | the data explorer in Playwright |
| Checks / Back to the list in a browser | 4.1 | 3.7 | full | list back-navigation in Playwright |
| Checks / Report workbook budget | 4.6 | 16.9 | full | report workbook budgets, strings, round-trips and a comparison with main |
| Checks / request-body contract | 5.2 | 4.9 | full | every client request body validates against its backend model |
| Design fidelity / Boards and the web build at board size | 6.5 | 6.1 | full | web screens against the approved boards |
| Design fidelity / Android screens at board size | 19.5 | 16.7 | full if android | Android screens against the boards (emulator) |
| Design fidelity / Take-interview screens on the web | 6.1 | 5.7 | full if interview | interview screens at 360, 768 and 1280 |
| Design fidelity / Take-interview screens on an Android phone | 11.5 | 13.1 | full if android | interview screens on an emulator |
| Design fidelity / Take-interview screens on an Android tablet | 12.6 | 9.8 | full if android | interview screens on an emulator |
| Design fidelity / Board and build side by side | 1.9 | 1.1 | full | the side-by-side report |
| Android build / build | 16.7 | 12.1 | fast if android | APK build and JVM unit tests |
| Trace models conformance | 2.6 | 3.2 | fast if engine | TEED and NAFNet on the JVM and on onnxruntime-web against PyTorch |
| Trace runtime APK size | 15.6 | 12.5 | full | release APK size before and after |
| README check | 7.9 | 7.3 | fast if README | the README kit's tools, assets and SVGs |
| CodeQL / actions, java-kotlin, javascript-typescript, python | 0.8, 9.2, 3.1, 2.6 | 0.8, 6.7, 2.1, 1.9 | PRs into main | static analysis |
| Android instrumented tests (dispatch) / connectedDebugAndroidTest or Debug APK on API 37.2 | 26.8 and 29.5 | 14.6 and 29.9 | release | instrumented tests on an emulator |
| Android instrumented tests (dispatch) / Take-interview flow on a phone and a tablet | 10.9 and 12.5 | 10.8 and 11.9 | release | interview flow against a CI backend |
| Android instrumented tests (dispatch) / Targeted tests | 8.7 | 9.2 to 10.7 | by hand | chosen test classes |
| Android instrumented tests (dispatch) / Record saves | – | 8.4 | release | record saves against a CI backend |
| E2E live | 4.1 | 2.6 | release | the interview flow and browser specs against a seeded or live stack |

**Overlaps.**

1. **The take-interview flow is tested five ways.** It is tested by Design fidelity's web and two
   Android interview jobs, by Android instrumented tests' phone and tablet flows, by E2E live, and
   by Checks' `Questionnaire screens in a browser` and real-stack job. Two of these start an
   emulator per device for the same flow.
2. **The same code runs in both portals.** Shared-file manifests prove that the trace engine, the
   questionnaire, the data report and field voices are byte-identical in both portals. Even so, both
   portals run `Trace models conformance`, `Questionnaire parity (both portals)` and the comment
   stripper's self-test on the same code.
3. **Browser specs overlap Design fidelity.** `Questionnaire screens in a browser`,
   `Data explorer in a browser` and `Back to the list in a browser` render routes that Design
   fidelity's `Boards and the web build at board size` also renders. Each of the five browser jobs
   pays its own checkout, `npm ci`, Playwright install and build.
4. **The Android app is compiled three times.** `Android build`, CodeQL's java-kotlin job and
   `Trace runtime APK size` (which builds it twice) each compile it.
5. **The same database is set up again and again.** The database shards, `Failing-first proofs`,
   the unify job and the real-stack job each start and migrate the same `pgvector` service.

**Candidates to merge or delete (the owner decides).**

| Candidate | Change | Reason |
|---|---|---|
| A | Merge the five `… in a browser` jobs into one Playwright job | five setups become one; saves about 6 runner-minutes and 4 job slots per full run per portal |
| B | Drop Design fidelity's two Android take-interview jobs, or the instrumented phone and tablet flows | both start an emulator per device for the same flow; about 23 runner-minutes |
| C | Run `Trace models conformance` and `Questionnaire parity` in one portal only | Shared-file manifests already prove both copies identical |
| D | Fold the unify job, `Failing-first proofs` and the real-stack job into the database shards | one `pgvector` setup instead of four |
| E | Run CodeQL java-kotlin on its schedule, and on a pull request only when it changes `android/**`, Kotlin under `shared/` or `codeql.yml` (2026-12-24) | it recompiles the app the Android build already compiles; 7 to 9 minutes per release pull request. Schedule-only meant a release reached `main` with Kotlin never analysed, and GitHub reported the pull request's `/language:java-kotlin` configuration missing; web-only pull requests keep the saving. CodeQL is not a required check and no deploy waits for it. Kotlin 2.5.0 is newer than any CodeQL, released or nightly, supports (both stop below 2.4.30). So when the compile fails with exactly CodeQL's "Kotlin version … is too recent" message, the job posts a warning and a step-summary line naming both versions and D48 in `C:/dev/IIT/docs/DEFERRED_FOR_LAUNCH.md`, and skips Analyze; on a pull request it uploads an empty `/language:java-kotlin` result, so the configuration `main` has is not missing from the pull request's code scanning check. Any other compile failure still fails. Kotlin analysis resumes by itself on the first CodeQL release that supports Kotlin 2.5 |
| F | Merge `Shared-file manifests`, `Deploy scripts` and `Container and manifest packaging` into `Docs check` | each takes under 30 s of work, but each costs a runner start and a queue slot |
| G | Find why FR's `Backend tests` and `Report workbook budget` take 17 minutes each when DR's take 4 | they are the reason the fast tier misses 10 minutes for FR backend changes. Speed them up; do not delete them |
| H | Delete `release-0.0.4-targeted.yml` | a one-off dispatch workflow for a release that has shipped |

### 1.10 The cuts of 2026-12-12

The owner's order was to remove everything CI does not need. These cuts were made in both portals
unless a row says otherwise. Where they disagree with §1.8 or §1.9, this section is current.

| Cut | Before | After |
|---|---|---|
| Browser jobs | five `… in a browser` jobs and a shared-build job, each with its own checkout, `npm ci` and Chromium | one `Browser specs` job: one build serves the map coverage, transcript, data explorer and back-to-the-list specs; a second build with the place-search key serves the questionnaire screens. Each group keeps its own step, so a failure names its group |
| Database setup | `Failing-first proofs`, the questionnaire unify job and the real-stack job each started and migrated their own Postgres | they run inside the database shards: failing-first in shard 1, unify in shard 2, the real-stack client in the last shard, each on its own database in the shard's service. A folded group's steps stop at its first failure and never block the shard's own suite |
| Take-interview on Android | Design fidelity's phone and tablet jobs and `Android instrumented tests`' interview jobs ran the same stack and device script | only Design fidelity's two jobs run it, one emulator session per form factor, which also checks every screen. `Android instrumented tests` has no interview part |
| Shared code in two portals | both portals ran `Trace models conformance` and `Questionnaire parity (both portals)` | only the designer portal runs them. The field repository relies on `Shared-file manifests`, which proves its copies identical |
| CodeQL | Kotlin was analysed on every pull request into `main` and every push to `main` | The Kotlin job runs on the weekly schedule and on pull requests that change Android or shared Kotlin (row E), and analyses nothing until CodeQL supports Kotlin 2.5. The other three languages no longer fetch the ONNX Runtime AAR (10 to 14 s each), and the Kotlin job restores the `gradle-home-v2-` home read-only instead of `setup-java`'s cache |
| `release-0.0.4-targeted.yml` | a one-off dispatch workflow for a shipped release | deleted |
| Android build | a workflow-level `paths:` filter, so an Android-only pull request had no check that always reports | `Changed areas` decides whether to build, and `Android gate` always reports: it passes when the build passed or nothing the build reads changed |
| Field repository `Backend tests` and `Report workbook budget` | about 17 minutes each. In run 49000087573, one test, `test_every_sheet_in_the_dialog_round_trips_alone_and_unticked[designer]`, took 817 of the 968 seconds; the same file takes 12.8 seconds in the designer portal | the placeholder `DATABASE_URL` carries `connect_timeout=1&pool_timeout=1`. The designer portal's conftest refuses a remote connection at once; the field repository's waits for the pool. The tests are unchanged |

**Required checks.** Branch protection should require `Checks gate`, `Design fidelity gate` and
`Android gate`, and nothing else.

### 1.11 CI speed: the release chain and the pull request workflows (2026-12-24)

Measured on release 0.0.10 (2026-12-24), in minutes. The release chain ran 94 minutes from the
production Android journey to the end of the release gate, and about 45 of those were waiting:
each deploy waited for a Checks run on `main` that repeated the pull request's, and the Android
publish waited for the backend before it started building.
The pull request times after a change were measured on 2026-12-24, on DR `5fedea94` and FR
`79494242`, as each run's wall time; the release chain times in the table are
projections from the measured steps, and the 0.0.12 table below has the measured ones. On those runs a
job waited up to 5.5 minutes for a hosted runner, because the organisation's 40 hosted slots are
shared.

| What | Before | Change |
|---|---|---|
| `deploy-backend.yml` | 12.2, of which 7.9 waiting for Checks | The wait accepts the green pull request run for the exact commit (§1). About 4.5 |
| `Checks` on the push to `main` | 8.2 | `Backend tests` and the web job skip when that proof holds; nothing waits for them |
| `publish-android.yml` | 21, of which 12 waiting for the backend | The publish job builds and signs while the backend deploys and waits for `/health` only before it signs in to the API. About 10 |
| `Android build` after the deploy | 13.8 | Builds nothing when the pull request run built and linted the same commit |
| `Android build` on a pull request | 21.6 (DR), 12.4 (FR) | `lintDebug` runs in its own job beside the build. 9.1 (DR), 9.7 (FR) |
| Release gate | 19.3 (FR), 6.0 (DR) | The Python checks run beside the browser checks, and the browser checks four at a time. About 9 (FR) |
| `Trace runtime APK size` | 24.8 (DR), 13.3 (FR) | Base and head build in parallel jobs; nothing builds when only the version lines of `android/app/build.gradle.kts` changed. 15.3 (DR), 12.1 (FR), with `assembleRelease` cold at 7.5 to 12 minutes a side |
| `Performance bench` | 9.4 | Runs only for `backend/app` outside its scripts, the schema, the lock, `pyproject.toml`, the Prisma client generator and the bench |
| `README check` | 8 to 10, twice per push | Pull requests only; on a pull request that leaves the kit alone it renders only the changed Markdown files. 8.7 (DR), 7.9 (FR), once per push |
| `Google sign-in on devices`, FR `Live end-to-end specs` | ran again on every release tag | `branches: ["**"]`, so a tag push no longer starts them |
| `Android production end-to-end` | 49.3 (DR), 45.7 (FR): one phone and one tablet job of 33 to 41 minutes | Six parts per device, balanced by estimated time, and one *Production journey verdict* job over all twelve. Measured 26.6 (DR) and 21.4 (FR), with parts waiting up to 6.3 minutes for a runner; about 21 and 18 on idle runners. Each part repeats about 2 minutes of sign-in and discovery and 3 of boot and install |
| Gradle home | `setup-java`'s exact-key cache: a changed build file meant a cold start, and `main` held none, so each new pull request started cold | `actions/cache` keyed `gradle-home-` with that prefix as the restore key, so a job restores its ref's newest home or `main`'s; `gradle-home.yml` builds every APK the pull request jobs build, and runs `lintDebug`, when the build files change on `main`, so `main` always holds one. `publish-android.yml` only restores. Measured on the next two pull request runs: the build job 4.5 and 5.6 minutes (DR, from 7.1) and 1.7 and 1.6 (FR, from 8.4); `Android Lint` 1.9 and 2.2 (DR, from 7.8) and 5.9 and 5.0 (FR, from 7.3). A key is written once, by the job that finishes first, and in DR that was `Android Lint`, so the unit tests still fetched their dependencies and a 429 from Maven Central failed a build. Since then the keys start `gradle-home-v2-`: on a pull request `build` writes that key and `Android Lint` its own `gradle-home-v2-lint-` key, which keeps lint's cached analysis, and every other job only restores. With those keys the build job took 1.2 (DR) and 1.3 (FR) minutes, its compile and unit tests coming from the cache, because the app's sources matched the saved home. A home is written once per build-file hash, so once the app's sources change its compile and lint run again and only the dependencies stay cached. `Trace runtime APK size` stayed at 12 to 17 minutes: no home holds its release builds |
| `Checks`, full tier | `Backend tests` ran every file the database shards ran (73 s DR, 63 s FR), and `test_report_options_matrix.py` ran three times (21 to 27 s each) | On a pull request `Backend tests` runs only `test_report_budget.py` in the full tier, 9 s (DR) and 11 s (FR); the shards leave out both report files, so the matrix runs once, in *Report workbook budget*. On the green runs after the change the shards' pytest steps took 68 to 87 s on GitHub's runners and 116 to 118 s for DR's shard 2 on `iit-fast-3`, and FR's two shards 69 to 74 and 93 s. A split by measured file time would gain at most about 12 s, so the split stays by position. On `iit-fast` a shard also spent 129 to 139 s in *Set up Node* and 36 to 51 s fetching the other portal, which made it the longest job of its run |
| Chromium's system packages | `playwright install-deps` on every browser job: 42 s (DR) and 543 s (FR) on 2026-12-24, 524 s of it the package mirror at 70 kB/s | `.github/actions/playwright-chromium` saves the `.deb` files it fetched, keyed on the runner image and the Playwright version, and installs them without the mirror on the next run. The first run on image `ubuntu24/20261129.29` saved 22 packages, and the next installed them with the whole step taking 13 to 39 s; FR's `Browser specs` took 2.0 minutes instead of 11.3. A run whose apt kept none saves nothing, so it never caches an empty set |
| Trace bench | ran on request only, so a pull request that changed the engine ran it only if someone remembered | `trace-bench.yml` runs it with `TRACE_BENCH=1`, outside the gate, when the engine changed since the last commit the bench passed on in that pull request: a web job (2.8 to 4.7 minutes) and a Kotlin job (1.8 to 2.1) |
| `android-emulator.yml` `ui` part | ran the `transcript` package, which holds no device tests | that run is gone |
| Gradle | cold dependency and task caches, one module at a time | `org.gradle.parallel` and `org.gradle.caching` in `android/gradle.properties`. A cold build measured the same with them; with the Gradle home restored, `compileDebugKotlin` took 0.2 to 0.3 minutes instead of 2.8 to 4.4. A cache hit restores only a task's declared outputs, so a test run whose side files a later step reads (the request-contract fixtures, the bench, DR's trace models conformance) passes `--rerun`: on 2026-12-24 `:core-models:test` came `FROM-CACHE` and the conformance run found no JVM output |
| Node on the owner's runners | `setup-node`'s npm cache on `iit-fast`: *Set up Node* took 120 s (DR) and 139 s (FR), downloading 189 to 208 MB at about 1.5 MB/s, although each slot keeps a `~/.npm` of about 530 MB | Every `setup-node` step sets `cache:` to `npm` only on GitHub's runners and `package-manager-cache: false`, so `iit-fast` installs from its own `~/.npm` |
| LibreOffice | `Backend tests` and `Report workbook budget` ran `apt-get update` and installed it on every run, 15 s and 28 to 29 s on GitHub's runners; on `iit-fast-1` a broken package source failed `Backend tests` there (exit 100) | Both skip the install when `soffice` is already on the runner, and the budget job also needs `pdftoppm` and `fonts-noto-core`; GitHub's runners install them as before |

**The release chain as measured on 0.0.12 (2026-12-28)**, each run's wall time in minutes, from
`gh run list`:

| What | DR | FR |
|---|---:|---:|
| `Checks` on the push to `main` | 1.5 | 1.1 |
| `deploy-backend.yml` | 4.4 | 4.3 |
| `deploy-frontend.yml` | 2.3 | 2.4 |
| `Android build` after the deploy | 0.3 | 0.3 |
| `publish-android.yml` | 10.3 | 11.2 |
| Release gate | 4.3 | 9.6 |

What stays as it was, on purpose:

- Every deploy still needs green gating jobs for its exact commit: either the pull request run
  that tested that tree, under the conditions in §1, or the push run. A lone push still stops
  at `peer_checkout.sh`.
- The production Android journey before a release, the release gate after the deploy, CodeQL
  and the pull request's full tier run as before.
- Design fidelity is not filtered by surface in the full tier: the release pull request's diff
  against `main` touches every surface, so a filter would skip nothing it needs to and would
  let a skip pass where the full tier refuses one (§1.8).
- The Gradle configuration cache stays off: it is kept in the project directory, which a fresh
  runner never has, so it saves nothing on CI.

Registered workflows whose file no longer existed on `main` or on `integration/features`, the
release branch of that time, were disabled on 2026-12-24 (15 here, 16 in the other portal). The
`dynamic/` entries, which are Dependabot and CodeQL default setup, were left alone.

### 1.12 Every JDK comes from Amazon Corretto (2026-12-24)

Every `setup-java` step, the one in `.github/actions/bare-runner` included, sets
`distribution: corretto`. No `java-version` moved: every job stays on 27.
Until 24 December 2026 they set `temurin`. That day Adoptium took `api.adoptium.net` offline while it
investigates a security incident ([adoptium/infrastructure#4634](https://github.com/adoptium/infrastructure/issues/4634)),
and any Temurin setup that has to ask that API fails. A job kept passing only where setup-java found
Temurin 27.0.1.1+4 in its Actions caches or in the runner's tool cache.

Why Corretto rather than Zulu, the other vendor that publishes every version the org uses:

- Corretto's index lists 17, 21, 25 and 27 for Linux, macOS and Windows on x64, and for Linux and
  macOS on aarch64. Those are the same builds Temurin had: 17.0.21.1, 21.0.13.1, 25.0.5.1 and 27.0.1.1.
- setup-java v6.3.0 reads each archive's SHA-256 from that index and stops when it is missing. For
  Zulu it skips the check when Azul's metadata has no digest. setup-java cannot verify either
  vendor's signature (`verify-signature`), so for both the SHA-256 is the check that remains.
- The org uses one distribution: this portal, the designer portal, Colloquia and behavioural-games.

Nothing else here fetches from Adoptium. There is no Gradle toolchain provisioning (foojay), no
`packages.adoptium.net` apt source and no `eclipse-temurin` image. Going back is the same one-word
change, once Adoptium has published its findings.

### 1.13 After a small push, a green job keeps its result (2027-01-01)

Every push to a pull request into `main` starts the full tier again. Since 2027-01-01 a long job is
skipped on that push when it was green on an earlier push of the same pull request and nothing it
reads has changed since. `scripts/ci/carry_results.py` decides this in the `Changed areas` job, and
the run's summary names each carried job with a link to the run that did the work. The script, its
table of jobs and its test are identical in both portals, and `peer_checkout.sh` compares them.

| Workflow | Job | Keeps its result when the pushes since changed only |
|---|---|---|
| Design fidelity | `Boards and the web build at board size` | prose, `android/`, `backend/` |
| Design fidelity | `Android screens at board size` | prose, `backend/`, `frontend/` |
| Design fidelity | `Take-interview screens on the web` | prose, `android/` |
| Design fidelity | `Take-interview screens on an Android` phone and tablet, together | prose, `frontend/` |
| Design fidelity | `Board and build side by side` | prose, and all six jobs were green in one run |
| Android build | `Android Lint` | prose, `backend/`, `frontend/` |
| Performance bench | `Hot endpoints, before and after` | prose, `android/`, `frontend/` |
| Trace runtime APK size | both builds and the comparison, together | prose, `backend/`, `frontend/` |

Prose is `.claude/`, `README.md`, `docs/` without `docs/design-fidelity/`, and the hash lists
`shared/*.sha256`. Two folders never count as unread, because `backend/app/services/report_map.py`
looks for the map outlines there: `frontend/public/boundaries/` and `android/app/src/main/res/raw/`.
The table lists what a job does **not** read, so any path it does not know, a new folder or a CI
script among them, runs the job.

**When a result is carried.** All of this must hold, and any doubt runs every job:

- The event is a new push (`synchronize`), in the run's first attempt, to a pull request into `main`
  from a branch of this repository.
- `main` holds nothing the branch lacks, and the same was true of the earlier push, so both runs
  tested exactly their branch's tree and a plain `git diff` between the two commits is the whole
  difference.
- The earlier commit is an ancestor of the new one, and its run is this workflow's own pull request
  run, for this pull request, in this repository, at most 24 hours old.
- The job itself ended `success` there. A run that was cancelled later still counts for the jobs it
  had finished. A skipped job never counts, so a result always points at the run that did the work.
  A failure on a newer push is never covered by an older green.
- The pull request does not change that workflow file, `.github/actions/` or the script itself. Then
  nothing is carried in that workflow for the life of the pull request.

`Board and build side by side` fetches the pictures of a carried job from the run named for it.

**What the gates accept.** `Design fidelity gate` and `Android gate` fail on a failed or cancelled job
as before, and on a skipped one unless `Changed areas` succeeded and named that job with the run and
commit it was green on.

**What never keeps its result.** Every job in Checks runs on every push, and so do the Android `build`
job and CodeQL:

- The deploys trust a pull request's Checks run (§1). `wait_for_checks.sh` takes a run as proof
  only when every job in it succeeded, so one skipped job of any name sends the deploy to the
  push run instead. The same rule decides whether `Android build` builds again after the deploy, so
  a release whose last push carried `Android Lint` builds once more there. Nothing waits for it.
- The backend, web and Android unit tests also read the other portal's branch, which no diff of this
  repository shows, and sources across the whole repository.
- CodeQL takes about two minutes and records its findings per commit.

**To run everything on the last commit**, choose *Re-run all jobs* on that workflow's run, or add any
label to the pull request, which restarts Checks, Design fidelity and Trace runtime APK size.

## 2. Required repository secrets

**Settings → Secrets and variables → Actions → New repository secret.** Names are case-sensitive.

| Secret | Used by | Where to get the value |
|---|---|---|
| `EC2_HOST` | backend | Public/Elastic IP of the API box. `cd infra/terraform && terraform output api_public_ip`, or EC2 console → Instances → the `fieldrepo` instance → Public IPv4. Currently `15.207.145.174`. |
| `EC2_SSH_KEY` | backend | The **entire** private key file for the instance's key pair, `-----BEGIN…` through `-----END…` inclusive, with the trailing newline: `infra/terraform/fieldrepo-deploy.pem`. Paste the file contents, not the path. `*.pem` is gitignored — never commit it. |
| `BACKEND_ENV` | backend | The full contents of the production `backend/.env`: `DATABASE_URL`, `JWT_SECRET`, `AWS_*`, `OPENAI_API_KEY`, `GEMINI_API_KEYS`, `ELEVENLABS_*`, `DEEPGRAM_*`, `BACKEND_CORS_ORIGINS`, … Every key and its meaning is in [ENVIRONMENT.md](ENVIRONMENT.md). Easiest source of truth: `ssh ubuntu@$EC2_HOST cat /home/ubuntu/app/backend/.env`. The workflow pipes it over the SSH tunnel; it is never on a command line. |
| `VERCEL_TOKEN` | frontend | <https://vercel.com/account/tokens> → **Create Token**. Scope it to the **team that owns `field-repository`**, not "Personal Account", or the CLI 403s. Set an expiry you will actually remember — the deploy starts failing with `Error: Not authorized` the day it lapses. This is the only genuinely sensitive value of the three Vercel ones. **Measured 2026-10-09 (token metadata, never the value):** the token this repository uses had USER scope and NO expiry, so a leak would give permanent control of every project on the account. Replacing it with a team-scoped, expiring one, then revoking the old one, is an open owner decision; record the expiry date here when it is made. |
| `VERCEL_ORG_ID` | frontend | `team_pcTf4Alb2DCIwq2IZcdu00dS`. Also at Vercel → Team Settings → General → **Team ID**, or in `frontend/.vercel/project.json` (`orgId`) after a local `vercel link`. An identifier, not a credential. |
| `VERCEL_PROJECT_ID` | frontend | `prj_EzXN8hhGKpMciFBrZRdxpcgUUzN0`. Also at Vercel → Project `field-repository` → Settings → General → **Project ID**, or `frontend/.vercel/project.json` (`projectId`). An identifier, not a credential. |
| `SUPABASE_DATABASE_URL` *or* `DATABASE_URL` | keep-alive cron | The Supabase Postgres connection string (Supabase → Project → Connect). Pre-existing; unrelated to deploys. |

**Every secret a workflow names**, read from `.github/workflows/` on 2026-12-26 (names only; the
table above says where the deploy chain's own come from):

| Workflow | Secrets it reads |
|---|---|
| `deploy-backend.yml` | `EC2_HOST`, `EC2_SSH_KEY`, `EC2_SSH_HOST_KEYS`, `BACKEND_ENV`, `DATABASE_URL`, `DEPLOY_SG_ID`, `DEPLOY_SG_AWS_ACCESS_KEY_ID`, `DEPLOY_SG_AWS_SECRET_ACCESS_KEY`, `ORIGIN_VERIFY_SECRET`, `WEB_PROXY_SECRET`, `TWO_FACTOR_ENCRYPTION_KEY`, `TWO_FACTOR_ENCRYPTION_PREVIOUS_KEYS`, `AADHAAR_FINGERPRINT_KEY`, `ARTISAN_CARD_KEY`, `CROSS_PORTAL_TOKEN`, `ELEVENLABS_API_KEY`, `GEMINI_API_KEY`, `MEDIA_CDN_PRIVATE_KEY`, `MICROSOFT_CLIENT_SECRET`, `YAHOO_CLIENT_SECRET`, `CLIENT_REFUSALS_WEBHOOK`, `MODEL_ARTIFACTS_READ_AWS_*` |
| `deploy-frontend.yml` | `VERCEL_TOKEN`, `VERCEL_ORG_ID`, `VERCEL_PROJECT_ID` |
| `publish-android.yml` | `ANDROID_RELEASE_KEYSTORE_BASE64`, `ANDROID_RELEASE_KEYSTORE_PASSWORD`, `ANDROID_RELEASE_KEY_ALIAS`, `ANDROID_RELEASE_KEY_PASSWORD`, `ANDROID_RELEASE_CERT_SHA256`, `APP_PUBLISH_EMAIL`, `APP_PUBLISH_PASSWORD`, `MODEL_ARTIFACTS_READ_AWS_*` |
| `backup-db.yml` | `DATABASE_URL`, `AWS_BACKUP_ACCESS_KEY_ID`, `AWS_BACKUP_SECRET_ACCESS_KEY` |
| `keep-supabase-active.yml` | `SUPABASE_DATABASE_URL` or `DATABASE_URL` |
| `monitor.yml` | `ANDROID_RELEASE_CERT_SHA256` |
| `release-gate.yml` | `RELEASE_GATE_EMAIL`, `RELEASE_GATE_PASSWORD`, `APP_PUBLISH_EMAIL`, `APP_PUBLISH_PASSWORD`, `RELEASE_EVIDENCE_KEY` |
| `e2e-production-android.yml` | `APP_PUBLISH_EMAIL`, `APP_PUBLISH_PASSWORD`, `RELEASE_EVIDENCE_KEY`, `MODEL_ARTIFACTS_READ_AWS_*` |
| `ops-import-drive-workshops.yml` | `DRIVE_API_KEY`, `DRIVE_SA_JSON`, `DRIVE_IMPORT_KEY`, `APP_PUBLISH_EMAIL`, `APP_PUBLISH_PASSWORD` |
| `ops-import-transcript-insights.yml` | `DATABASE_URL`, `TRANSCRIPT_INSIGHTS_PLAN_KEY` |
| `ops-refine-records.yml` | `REFINE_PLAN_KEY`, `APP_PUBLISH_EMAIL`, `APP_PUBLISH_PASSWORD` |
| `ops-settle-workshop-records.yml`, `ops-share-fourth-toolkit.yml` | `APP_PUBLISH_EMAIL`, `APP_PUBLISH_PASSWORD` |
| `checks.yml`, `design-fidelity.yml`, `android-emulator.yml` | `GH_RUNNER_ADMIN_PAT`, `MODEL_ARTIFACTS_READ_AWS_*` |
| every other Android, CodeQL and trace workflow | `MODEL_ARTIFACTS_READ_AWS_*` |

`GITHUB_TOKEN` is **not** something you create — GitHub injects it per run. ~~Stage 2 uses it only to
download stage 1's change-detection artifact.~~ Stage 2 no longer downloads that artifact (2026-09-20).
It uses the token, with `permissions: actions: read`, to ask whether the run that published what is
live concluded success, and, since 2026-10-09, to read the Checks run and its jobs for the commit it
is about to publish.

**The Vercel project is deliberately NOT linked to the GitHub repository.** It was, and every push
produced a second, competing build: Vercel's own Git integration cloning the repo and building it
with no knowledge of this pipeline's ordering. Twelve of those failed outright with `No Next.js
version detected`, because the project's Root Directory was unset and Vercel was building the
repository root, whose `package.json` has no `next` in it. Setting Root Directory to `frontend`
fixed the error; `frontend/vercel.json`'s `ignoreCommand` then turned the builds into cancellations
rather than failures — but a cancelled build is still a deployment record and still an email, for
work that was never wanted. So the link is removed outright: `DELETE /v9/projects/{id}/link`.

GitHub Actions is the only publisher, it authenticates with `VERCEL_TOKEN` rather than with the
repository connection, and `vercel deploy --prebuilt` does not need the project to know about GitHub
at all — verified by deploying successfully immediately after unlinking. The cost is that pull
requests no longer get automatic preview deployments; if those are ever wanted back, re-link in the
dashboard and rely on `ignoreCommand` to keep Git builds off `main`.

~~**Until the three Vercel secrets exist, stage 2 skips instead of failing.**~~ **Since 2026-10-09,
stage 2 FAILS when `VERCEL_TOKEN` is missing.** Its gate job checks for the secret and, when it is
absent, writes the table above into the run summary, reports `should_deploy=false` and exits 1. The
paragraph that stood here defended a green skip ("a red X that everyone knows to ignore is worse than
no X at all"). The sister repository's copy of that skip concluded `success` on 2026-08-23 while
publishing nothing, and the owner found out by looking for changes the live site had never received.
A green run that published nothing is the more expensive lie. Stage 3 still fires either way,
because `android-build.yml` chains on completion, not success.

> **UNVERIFIED:** which secrets the repository currently holds cannot be read from a checkout. An
> earlier version of this document asserted the set was `BACKEND_ENV`, `DATABASE_URL`, `EC2_HOST` and
> `EC2_SSH_KEY` only; the Vercel project has since been unlinked and deployed successfully through
> the CLI, which is only possible with `VERCEL_TOKEN` present, so that list is stale. Read the real
> one at **Settings → Secrets and variables → Actions**, or `gh secret list`. Do not restate it here
> — the value of this paragraph is the *mechanism*, and the inventory belongs in the console.

**`android-build.yml` holds no signing secret**: it produces a debug-signed APK, and debug signing
uses the auto-generated debug keystore. The one secret it reads is `MODEL_ARTIFACTS_READ_AWS_*`, a
read-only key for the reduced ONNX Runtime AAR and the trace test model. **`checks.yml` reads no deploy
or database secret** — its backend job exports obviously-fake placeholders instead, for the reason
given in *The checks* above, and a deploy secret in a workflow that runs on every pull request would be
exposed to every pull request. The two it reads are `GH_RUNNER_ADMIN_PAT`, for the runner picker, and
the same read-only model-artifacts key.

What has changed is that **the release key is now in CI**, in exactly one workflow. `publish-android.yml`
reads `ANDROID_RELEASE_KEYSTORE_BASE64`, `ANDROID_RELEASE_KEYSTORE_PASSWORD`,
`ANDROID_RELEASE_KEY_ALIAS`, `ANDROID_RELEASE_KEY_PASSWORD` and `ANDROID_RELEASE_CERT_SHA256` to
build and sign the release APK, and `APP_PUBLISH_EMAIL` / `APP_PUBLISH_PASSWORD` to authenticate the
`POST /api/app/release` that tells the fleet a new build exists. That workflow's own preflight refuses
to start when any of them is missing, naming the one it could not find — **a missing secret on a
release path is a failure, never a skip**, which is the lesson §2's Vercel paragraph above was
written from. [RELEASING.md](RELEASING.md) is the document for all of it: what each secret is, how
the key was generated, who holds it, and what to do when one needs rotating.

> **Set since:** the five `ANDROID_RELEASE_*` values were created by 2026-09-14,
> `APP_PUBLISH_EMAIL` / `APP_PUBLISH_PASSWORD` after it, and the latest tagged publish, `v0.0.12` on
> 2026-12-28, passed that preflight. The account `APP_PUBLISH_EMAIL` names must be a
> **master admin**, because
> `POST /api/app/release` is `Depends(require_master_admin)`
> (`backend/app/api/routes/app_release.py`). As always with secrets: read the real inventory at
> **Settings → Secrets and variables → Actions** or with `gh secret list`, never from this table.

### Not GitHub secrets: the `NEXT_PUBLIC_*` values

`NEXT_PUBLIC_API_URL`, `NEXT_PUBLIC_GOOGLE_CLIENT_ID`, `NEXT_PUBLIC_MAPTILER_API_KEY` and friends are
**build-time** variables that live in the Vercel project (Project → Settings → Environment
Variables, DEPLOYMENT_VERCEL.md §2). `vercel pull` fetches them into the runner before
`vercel build`, so the Vercel dashboard stays the single source of truth and you do not maintain the
same value in two places. Change one there and re-run this workflow (or push) to pick it up.

---

## 3. One-time setup

1. **Add the three `VERCEL_*` secrets** above. The other secrets already exist.

2. **Ensure Vercel is not also publishing.** ~~This is not optional and it is the easiest thing to
   miss.~~ **Already done, and done more thoroughly than this step described:** the Vercel project
   has been **unlinked from the GitHub repository** outright (`DELETE /v9/projects/{id}/link`), so
   there is no Git integration left to race the pipeline. See the "deliberately NOT linked"
   paragraph in §2 for why cancelling builds was not enough.

   The belt-and-braces layers behind that are still in place and should stay: `ignoreCommand:
   "exit 0"` in `frontend/vercel.json`, and `gitProviderOptions.createDeployments` disabled at the
   project level. If the link is ever restored for PR previews, those two are what keep Git builds
   off `main`.

3. **Merge these workflow files to `main`.** `workflow_run` only fires for workflow files that exist
   **on the default branch** — on a feature branch, stages 2 and 3 will not trigger no matter what
   stage 1 does. Stage 3 still builds on pull requests, so PR feedback works before the merge.

4. **First run:** push a no-op commit to `main` (or `workflow_dispatch` the backend workflow) and
   watch all three go green in order before trusting the chain.

5. **Make the checks required.** *Settings → Branches → branch protection rule for `main` → Require
   status checks to pass* → tick **Backend tests**, **Web typecheck, lint and unit specs** and
   **Docs check**. Until this is done `checks.yml` reports and blocks nothing, which is the state
   described under *The checks* in §1. The names must match exactly; renaming a job silently
   un-requires it.

6. **Clear the two ratchets.** On the first green run, read the run summary: it will name any entry
   in the workflow's expected-failure or known-problem lists that no longer describes anything. Delete
   those lines. Both lists are meant to reach zero — see *What is licensed to fail* in §1.

---

## 4. Running things by hand

| Goal | How |
|---|---|
| Deploy the backend now | Actions → *Deploy backend to EC2* → **Run workflow**. Manual dispatch always deploys (it skips change detection and the wait for Checks). Stage 2 does **not** chain off a manual dispatch of stage 1 unless the run completes on `main`. |
| Deploy the frontend now | Actions → *Deploy frontend to Vercel* → **Run workflow**. A manual dispatch bypasses the backend gate whatever `force` says. Leave `force` = true to deploy regardless of what changed: it also skips the comparison with the live site and, **since 2026-10-09, the wait for Checks on that SHA** — that is the escape hatch, use it knowing why. **Untick `force` to keep those two.** |
| Drive the Android app against production | Actions → *Android production end-to-end* → **Run workflow** on the branch to test. It builds the debug app, which talks to production, and the UiAutomator journey in `android/e2e`, then drives it in six parts on a phone and six on a tablet emulator (GitHub-hosted, twelve jobs). Each part signs in with the publishing account, reads the menu and the At a glance tiles, and walks only its share of them: `Probe.kt` splits the menu destinations, the record lists, the tiles and the feature screens by estimated time, the same way on every part, and each part's report gives the measured time of every unit it walked. Together the parts open every menu destination and the first record of each list, rotate, kill the process once per device and relaunch. *Production journey verdict* is the one job to read: it fails unless the build and every part passed, every part left its result, every planned unit ran on some part, and each device passed at least 25 screens across its parts. It fails on a crash, an ANR, a blank or error screen, a list whose records cannot be opened, or a write other than sign-in, the consent answer and usage events. `feature_gaps` excuses only the feature-programme screens, for a run before their backend is live. Screenshots and logcat are kept 7 days with the account redacted; the repository is public. |
| Build the APK now | Actions → *Android build* → **Run workflow**, or open a PR touching `android/**`. |
| Re-deploy after changing a Vercel env var | Re-run *Deploy frontend to Vercel*. `NEXT_PUBLIC_*` values are baked at build time; changing them in the dashboard does nothing until something rebuilds. |
| Get the APK | The run's **Artifacts** section → `app-debug-<sha>`, holding `FieldRepository_Android-App_Debug-Build_v<version>.apk`. Debug-signed: sideload-only, and Android will refuse to install it over a release-signed build. |
| Run the APK on an emulator | Actions → *Android emulator smoke* → **Run workflow** (`api-level` 37.2 and `target` `google_apis_ps16k`, a 16 KB-page device, by default; 37.2 has no other x86_64 image), or `gh workflow run android-emulator.yml --ref <branch> -f api-level=37.0`. Screenshots, UI dumps and the logcat land in the run's `android-emulator-smoke-*` artifact. Do it before a release and after any pull request that moves the SDK levels, Compose or activity. |
| Run the checks now | Actions → *Checks* → **Run workflow**. Or just open a pull request: it runs on every one, with no path filter. |
| Ship a signed build to handsets | Not from this page. Push a `v*` tag — [RELEASING.md](RELEASING.md) §2 is the procedure, and it is the only route to a device. |

**Every check, reproduced locally, in the same directory the job uses.** These are the exact commands
the workflow runs; if CI is red and one of these is green, the difference is the environment, and the
first thing to check is the Python version (3.15.3 in CI and on the box) and whether your venv holds what
`backend/requirements.lock` pins (`pip install -r requirements.lock && pip install --no-deps -e .`
from `backend/`, as CI does):

```bash
# Backend — from backend/, with the same placeholder environment the job exports.
DATABASE_URL='postgresql://ci:ci@ci.invalid:5432/no_such_database' \
JWT_SECRET='ci-placeholder-not-a-secret-0123456789abcdef' \
AWS_ACCESS_KEY_ID=ci-placeholder AWS_SECRET_ACCESS_KEY=ci-placeholder \
AWS_S3_BUCKET=ci-placeholder MASTER_ADMIN_EMAIL=ci@example.invalid \
python -m pytest -rf --durations=15

# Web — from frontend/. tsc is TypeScript 7, tsc6 is the TypeScript 6 that next build runs.
npx tsc --noEmit && npx tsc6 --noEmit && npm run lint && npm run test:unit

# Docs — from the repository root. Add --write to regenerate REPO_FACTS.md.
node docs/tools/check-docs.mjs
```

A `backend/.env` holding the same placeholders does the same job as those six variables and is what
most people here have; the variables are written out because they are what the runner does, and
because a `.env` that is quietly pointed at a real database is a much worse way to run a test suite.

---

## 5. Known limits, and things that are deliberately not gates

> **Three entries left this list on 2026-09-14** when `checks.yml` landed: the backend suite, the
> Playwright unit specs and the web typecheck/lint now all run on every pull request and every push
> to `main`. What follows is what is *still* true. A row leaves this list when a workflow gains the
> step — so re-read it against the workflow files, never against memory.

- ~~**The checks run, but nothing is required yet.** Branch protection has to name the three job names
  before a red Checks run can block a merge (§3.5).~~ **Required, read 2026-12-26:** `main` requires
  `Checks gate`, `Design fidelity gate` and `Android gate`.
- ~~**The checks do not gate the deploy, and on `main` they lose the race.**~~ **BUILT, in both
  stages.** The `wait-for-checks` job this bullet asked for polls the Checks run for the exact SHA
  being shipped and refuses to hand over until the three jobs are green. `deploy-backend.yml`'s copy
  came first and is scoped to pushes that touch `backend/`. `deploy-frontend.yml`'s landed on
  2026-10-09 and covers the frontend-only push the backend's copy structurally cannot see (§1). What
  is left is the merge (the bullet above) and the manual-dispatch override, which skips both waits
  on purpose (§4).
- ~~**Eight backend tests' worth of failure is licensed, in two named lists.**~~ **Both lists are
  EMPTY**: the four documentation problems were fixed on 2026-09-14 and the four pytest failures on
  2026-10-09. The mechanism stays in `checks.yml` for the next day-one red, a ratchet that may only
  shrink; *What is licensed to fail* in §1 says what each former entry was.
- ~~**`backend/` has no lock file, so CI installs a different dependency set every day.**~~ **DONE on
  2026-10-09.** `backend/requirements.lock`, compiled on `python:3.14` with `--extra dev`, is what CI,
  the EC2 deploy and the Docker image install (§1, *The backend dependency lock*). The same change
  moved CI and the box to Python 3.14 (3.15.2 since 0.0.7) and rebuilt the box's venv from the lock, which retired the
  June-vintage versions production had been running.
- **The Android tests cannot see the change that breaks them.** `android-build.yml`'s `pull_request`
  trigger is filtered to `android/**` (`android-build.yml:8-10`), and the Kotlin suite reads
  `shared/` contract files that a web-only change can edit. (`WalkthroughStepsTest.kt`, which read
  the web walkthrough's source, was deleted in the 2026-12-13 test prune.) Add `frontend/**` and
  `shared/**` to that filter — a two-line change in a file `checks.yml` deliberately does not duplicate.
- ~~**Most actions are still on mutable tags.**~~ **DONE on 2026-10-09, in every workflow.** A tag
  (`actions/checkout@v4`) lets whoever controls that repository decide what runs; a commit SHA does
  not. This bullet asked for the Dependabot config and the pins together, because a hand-pinned SHA
  with nothing to refresh it rots silently, and both landed that day: `.github/dependabot.yml`, and a
  SHA on every `uses:` in `android-build.yml`, `checks.yml`, `deploy-backend.yml`,
  `deploy-frontend.yml`, `keep-supabase-active.yml` and `publish-android.yml`, with its release in a
  trailing comment (`backup-db.yml` uses no action; `webfactory/ssh-agent` in `deploy-backend.yml` and
  `reactivecircus/android-emulator-runner` in `android-emulator.yml` are the actions from outside
  `actions/`). `android-emulator.yml`, added the same day by the Android upgrade, was pinned to the
  latest releases from its first commit. Five workflows were pinned that morning to the commit their
  old tag resolved to, so nothing that ran changed; `deploy-backend.yml`'s pins waited for a real
  backend change, because any edit to that file redeploys the backend, and went in with the move to
  Python 3.14 the same day. That change also moved every pin to its action's **latest** release —
  checkout v7.0.1, setup-python v7.0.0, setup-node v7.1.0, setup-java v6.1.0, upload-artifact
  v7.0.2, download-artifact v8.0.2, ssh-agent v0.10.0 — and every job to `runs-on: ubuntu-26.04`.
  Dependabot now also watches npm, pip, gradle, docker, docker-compose and terraform (monthly,
  minor and patch grouped). **Deliberately still unpinned:** the Vercel CLI, which
  `deploy-frontend.yml` installs as `vercel@latest` (its comment said why until the comment strip of 4 Nov 2026). How to check a pin, or
  redo one by hand, is in *How this document is kept true*.

**Two runner images, split by purpose (2026-12-12).** Every job names its image, never `ubuntu-latest`,
so an image move is a reviewed diff. `ubuntu-26.04`, the Ubuntu the servers run, keeps the jobs that need
production parity or stable screenshot fonts: Backend tests, the two backend database shards,
Failing-first proofs, Questionnaire unify backfill, Web outbox against a real stack, Every client request
body validates against its backend model, `targeted-tests.yml`, Deploy scripts (24.04's shellcheck 0.9.0
reports SC2015 at `backend/deploy/blue_green.sh` line 312, which 26.04's newer shellcheck accepts), every
Design fidelity job except `Changed areas`, and backup-db's `pg_dump to S3`, which installs
`postgresql-client-17` from the image's `resolute-pgdg` source. Every other job runs on `ubuntu-24.04`:
the path filters, the web typecheck, lint and unit specs, the browser jobs, Android build, README check,
Trace models conformance, APK size, docs, the comment stripper, manifests, questionnaire parity, the
report budget, CodeQL, the emulator workflow, and the deploy, publish and probe workflows. `ubuntu-26.04`
is not one of GitHub's standard labels: on 2026-12-12 its jobs queued for hours while the organisation
used 20 of its 60 hosted slots, and `ubuntu-24.04` jobs started within seconds.

**The owner's machine takes the heaviest jobs while it is idle.** Three organisation runners,
`iit-fast-1` to `iit-fast-3`, labelled `iit-fast`, each a container with its own Docker daemon, network
and KVM, serve both portals. A picker step on `ubuntu-24.04` (the last step of `Changed areas` in Checks
and in Design fidelity, and the `Pick the runners for the emulator jobs` job in `android-emulator.yml`)
counts the online, idle runners that carry the label in `vars.EMULATOR_RUNNER`, through the
organisation's runners API with `GH_RUNNER_ADMIN_PAT`, and gives up to that many of the run's heaviest
eligible jobs to them: emulator and Android screenshot jobs first, then backend database tests. Design
fidelity and `android-emulator.yml` send at most one emulator job per run to the label, because the three
runners share one 23 GB machine and three 6 GB emulators beside their Gradle builds and API stacks starved
it until the emulators stopped booting (2026-12-22); the build steps also stop the Gradle daemons before
the emulator boots. In Design
fidelity: Android screens at board size, then the interview phone, then the interview tablet. In Checks:
database shard 2, Backend tests, shard 1, Failing-first proofs, Questionnaire unify backfill. In
`android-emulator.yml`: `targeted`; `stack` for parts=stack;
otherwise the `ui` smoke, `stack`, the `device` smoke.
Every other job, and every job of a run where the variable is unset, the secret is missing, the API
fails, nothing is idle or the pull request comes from a fork, runs on its hosted image. Two pickers that
count at the same moment can both see the same runner idle; the job that loses waits for the next free
runner. `EMULATOR_RUNNER` is the master switch: delete it and every job runs hosted. Only the jobs a
picker may route carry `.github/actions/bare-runner` and `bare-runner-cleanup`. No deploy, publish,
production or secret-holding job is ever a candidate.
- **The Playwright end-to-end suite is still not a gate.** `checks.yml` runs only the eight
  `*-unit.spec.ts` files, which touch no server. The rest of `frontend/e2e/` signs in against a real
  API and drives real records, and `frontend/scripts/pw-smoke.mjs` is a login-and-visit smoke run.
  They need a running app and credentials, so they are a genuinely larger job — but "not wired up" is
  the current state, not "not worth wiring up".
- **~~No `ruff` gate.~~ A gate since 2026-12-13.** See `Lint the backend with ruff` above: the
  backend is at zero findings under designer-portal's rule selection.
- **~~Android Lint is advisory.~~ It is a gate since 2026-10-09.** It was advisory because the
  tree carried a pre-existing error — `AndroidManifest.xml:6 PermissionImpliesUnsupportedChromeOsHardware`,
  `CAMERA` with no matching `<uses-feature android:name="android.hardware.camera" android:required="false"/>`
  — and a hard gate would have failed every run. The AGP 9.4.1 upgrade fixed it together with the
  four other errors the new lint reported (two `MissingPermission`, and the Compose checks
  `NonObservableLocale` and `RememberInComposition`), each at its source, with no suppression and no
  `lint-baseline.xml`, and `continue-on-error` came off the step. Errors fail the build; warnings do
  not. The HTML/XML report is still uploaded on every run.
- **~~There are no Android tests.~~ There are now, and `android-build.yml` runs them.**
  `android/app/src/test/` holds eight Kotlin test files; the step's own guard checks for sources at
  runtime and only warns when it finds none, so it started enforcing them the moment they landed —
  but the prose comment beside it still describes the empty tree and is stale. **Instrumented** tests
  are still absent. The emulator job that would run them now exists — `android-emulator.yml`, by hand
  only, since 2026-10-09 — but it runs a smoke script against the installed APK
  (`android/scripts/emulator-smoke.py`), not `connectedDebugAndroidTest`, because there is nothing for
  the latter to run.
- **Don't chain a fourth stage.** GitHub caps how deep `workflow_run` chains can go (documented at
  three levels); this pipeline already uses two hops. A fourth stage should be a job with `needs:`
  inside an existing workflow, not another `workflow_run` link.
- **`concurrency.cancel-in-progress` is off for both deploys, and off for the release.** Cancelling
  a backend run mid-deploy can leave `fieldrepo` stopped between the service stop and the migrate,
  with no restart step left to run; cancelling a publish can leave an uploaded APK with no release
  row, or kill the proof step after the row was written. Overlapping runs queue instead. **The
  Android build and the Checks are the two that cancel** — neither mutates anything outside the
  runner, and a superseded commit's test result is noise.

---

## 6. Troubleshooting

**`Docs check` is red and I did not touch a document.** Read the `FAIL` lines in the log. The usual
one is `docs/REPO_FACTS.md is out of date`, which is not about prose at all: that file is *generated*
from the repository, so adding a route, a Prisma model or a test file moves it. Run
`node docs/tools/check-docs.mjs --write` and commit the diff. (It **is** a real gate now: that
problem was licensed when this workflow landed and is not any more, so it fails the job like any
other. The diff it produces is reviewable — a generated file changing is a fact about the tree, not a
number somebody retyped.)

**`Docs check` is red on a document somebody else added.** Correct behaviour, and the point of the
list: a new document with no "How this document is kept true" section is a new problem, not a
pre-existing one. Add the section, or — if it genuinely belongs to another workstream — that decision
belongs in `docs/tools/check-docs.mjs`'s own `OWNED_ELSEWHERE` set (`check-docs.mjs:43-52`), where
it becomes a warning, and **not** in the workflow's licensed list.

**`Backend tests` is red on a test that passes on my machine.** Three known causes, in order of
likelihood. **(1) The dependency set.** CI installs exactly `backend/requirements.lock`; a venv built
any other way holds whatever the index offered when it was built, which is how two
`test_public_census` tests once went red with no commit behind them. Reinstall from the lock (§4).
**(2) The interpreter.** CI runs CPython 3.15.3, the exact release the EC2 box runs. `requires-python`
says `>=3.14` only so Dependabot's pip scan runs (0.0.8); test on 3.15. **(3) Cross-module pollution.** The job runs
the whole suite; run the named module by itself before you believe the attribution, and believe the
verdict either way.

**`Backend tests` is red at `pip check`.** `backend/pyproject.toml` asks for a newer version of
something than `backend/requirements.lock` pins — usually a Dependabot pull request that raised a
floor, which it cannot follow by recompiling the lock. Recompile it (§1, *The backend dependency
lock*) in the same pull request.

**Stage 1 is red on "Install the pinned CPython, and build the venv from the lock beside the live
one".** Nothing the API can see has changed: that step runs before the code sync, the API is still
serving from its old venv, and `fieldrepo-queue` was started again on the way out. Read the error in
the log. **`REFUSED: … hashed to …, and the pin says …`** means the interpreter download did not
match its pinned SHA-256: nothing was unpacked and nothing was stopped. Do not paste the new hash in;
check it against that python-build-standalone release's `SHA256SUMS` first
([backend/DEPLOY_AWS.md](../backend/DEPLOY_AWS.md) §9, *Moving the pin*). A **curl** error is
GitHub's release download failing, and a re-run is the fix. A **pip** error is a lock that does not
install, or PyPI unreachable: fix the cause and re-run; the half-built venv has no `.complete` and is
rebuilt. Two refusals stop the step on purpose and need a person: `/opt/cpython/<version>+<build>`
existing but not being the pinned build, and a venv marked complete whose python is not the pinned
interpreter — DEPLOY_AWS.md §9 has the layout both are checked against. apt is touched only to
install `libatomic1` when it is missing.

**`Backend tests` is red with dozens of collection errors.** Almost always the environment, not the
code: `Settings` refuses to build without its six required values (§1, *The checks*) and every module
that imports `app.core.config` then fails to import. If it happens in CI, the `env:` block of that
job has lost a value. If it happens locally, you are missing `backend/.env` or the variables in §4.

**A run is green but the job you expected is missing.** `checks.yml` has no `paths:` filter and never
skips, so a missing job means the workflow did not run at all — check that the file exists on the
branch you pushed, and that the run is not queued behind the `concurrency` group.

**Stage 2 never starts.** `workflow_run` fires only for workflow files on the **default branch**,
and only for runs whose head branch is `main` (the trigger is filtered to `branches: [main]`). Check
that both files are merged. Also check stage 1 actually *ran* — with change detection it may show a
skipped `deploy` job, which is normal and still triggers stage 2.

**Stage 2 says "Backend deploy concluded 'failure' — refusing to publish the frontend".** Working as
designed. Fix the backend deploy, re-run it, and stage 2 will follow automatically. If you must ship
the frontend anyway, dispatch it manually (§4) and know that the site may call endpoints that are
not there yet.

**Stage 1 or 2 is red on "Wait for Checks on this commit".** Working as designed since 2026-10-09.
Read the error, because there are three:

- *Checks failed* — a gating job is red on that commit. The job summary links the Checks run. Fix the
  commit; the next push ships it.
- *Checks … was CANCELLED, not failed* — the Checks run was cancelled while that commit was still
  `main`'s tip, and nothing re-ran it within the budget. Re-run that Checks run (or dispatch Checks
  on `main`), then re-run the deploy. A gating job that hits its own `timeout-minutes` also ends as
  cancelled, so look at the job before assuming a person cancelled it.
- *Timed out* — no verdict at all within the budget.
- *No pull request run could be confirmed* — the push run skipped its suites on a proof this wait
  could not confirm. Dispatch Checks on `main`, which runs every job, then re-run the deploy.

In an emergency, dispatch stage 2 with `force=true`, which skips the wait (§4); a manual dispatch of
stage 1 always skips it.

**A deploy run is green with a "Superseded by a newer commit on main" notice and nothing shipped.**
Working as designed since 2026-10-09. `checks.yml` cancels a run in progress when a newer push to
`main` starts its own, and the wait used to report that as *Checks failed*, a red run with a false
diagnosis on any two merges a few minutes apart. It now reads `main`'s tip: when `main` has moved past
the commit, the newer commit's own run ships both, so this one ends green, writes `superseded=true`,
and its `deploy` job is skipped. Look at the newer run. The wait also prefers a run for the SHA that
was not cancelled, so a dispatch of Checks on `main`, which cancels the push run beside it, is graded
by its own result. Both stages' waits do this since 2026-10-09.

**Stage 2 warns "Production did not move onto this deployment".** Almost always the project was in
Vercel's rolled-back state (§1, the three assertions): after an Instant Rollback, `--prod` deployments
are staged and never receive the domain. The step promoted the new deployment, which moves the domain
and turns auto-assignment back on, and the run carried on only because production then resolved to
it. Nothing to do, but find out who rolled back and why: the push after a rollback is meant to be the
fix or a revert. (Its sibling warning, "Could not read which deployment production serves", means the
Vercel API did not answer; the same promote-and-read-again follows.)

**Stage 2 is red on "Prove production is serving this deployment…".** The deployment was uploaded and
is **not** live. Either `vercel promote` was refused (the error names the deployment production still
serves: promote the new one by hand with **Undo Rollback** on the production tile, or `vercel promote
<url>`), or the Vercel API never said which deployment the domain resolves to (check that
`VERCEL_TOKEN` can still read the project, then re-run).

**Stage 2 is red on "Assert the bundle the CDN is serving is the one that was verified".** That build
is already live, so restore the site first: `vercel alias set <last-good-deployment-url>
field-repository.vercel.app`, with the URL from **Project → Deployments** or
`vercel ls field-repository --prod`. Instant Rollback works too, but it turns off auto-assignment of
production domains until a deployment is promoted; the next run's promote step turns it back on. Then
make the next push to `main` the fix or a revert, and do not re-run the failed workflow: every run
compares `main` with what production serves, so a re-run or any other push publishes the same
frontend again (and now promotes it).

**Stage 2 is red on "Refuse to publish to any project but field-repository".** `VERCEL_PROJECT_ID`
resolves to some other Vercel project. Nothing was uploaded. Compare the secret with §2's row; if it
names `designer-repository`, it is the sister repository's, and publishing would have replaced that
product's live site.

**Stage 2 warns about the Node major.** One field decides it: `engines.node` in
`frontend/package.json`, which `checks.yml`, the build's "Set up Node" step and Vercel's function
runtime all read (since 2026-10-09; [DEPLOYMENT_VERCEL.md](DEPLOYMENT_VERCEL.md) §1 has the
precedence). Each warning names the side to raise, and it is always the older one, never the newer
one lowered:

- **"Vercel offers a newer Node major than this repository builds on"**: the project's Node.js Version
  is ahead of the field. Raise `engines.node`, and `NODE_VERSION` in `frontend/Dockerfile`, which
  refuses to build when it disagrees with the field. CI and production follow on the next run.
- **"The project's Node.js Version is behind the Node production runs"**: the field already overrides
  it, so production is fine. Raise the dashboard setting so it says what runs.
- **"engines.node and the Node this build ran on disagree"**: the field is not an exact
  major such as `24.x`, so setup-node and Vercel can resolve it differently. Make it one.
- **"Functions were stamped with a different Node runtime from engines.node"** (after the build): Vercel
  did not apply the field, and production runs the runtime the warning lists. Read the build log's
  Node.js lines before changing anything.

Until 2026-10-09 the first case was reported as "Production runs a different Node major from CI",
with the advice to set the project to the build's major: the newer side lowered to meet the older.

**`Error: Not authorized` / `Forbidden` from the Vercel CLI.** `VERCEL_TOKEN` expired, was revoked,
or is scoped to a personal account instead of the team that owns the project. Re-issue it (§2).

**`Vercel project Root Directory is '', expected 'frontend'`.** Someone cleared Root Directory in
the dashboard. The workflow fails fast on this on purpose, because the alternative is a confusing
`No Next.js version detected` sixty lines into a build. Restore it: Project → Settings → General →
Root Directory = `frontend`. Every Vercel CLI command in the workflow runs from the **repository
root** precisely because that setting is what points the build at `frontend/`; do not "fix" a
root-directory error by adding `working-directory: frontend`, which makes the CLI look for
`frontend/frontend`.

**`Invalid vercel.json - should NOT have additional property '//'`.** JSON has no comments, and the
Vercel CLI validates the file strictly — but only on `deploy`, not on `build`. A `//` key therefore
survives the whole build and fails at the very last step, after several minutes. Keep
`frontend/vercel.json` to schema keys only and put the prose here.

**Why `frontend/vercel.json` sets `ignoreCommand: "exit 0"`.** It stops Vercel's own Git
integration from building this project. Two publishers for one site is the bug: a Git build starts
the moment `main` moves, which is *before* the backend has deployed and migrated, so the live site
spends that window calling endpoints that answer 404. GitHub Actions is the single publisher and it
waits for the backend. The Ignored Build Step is a Git-integration feature only — `vercel build` and
`vercel deploy --prebuilt` from CI never run it, so this cannot block the pipeline. Git-triggered
deployments are *also* disabled at the project level (`gitProviderOptions.createDeployments`), so
this is belt and braces.

**`npm ci can only install packages when … in sync`.** `frontend/package-lock.json` is stale. Run
`npm install` in `frontend/` and commit the lockfile (DEPLOYMENT_VERCEL.md §7.5).

**Two production deployments per push.** Vercel's Git integration has been re-linked. It was removed
outright (§2); if two deployments appear again, that is what happened. Unlink it, or at minimum
restore the Ignored Build Step — see §3.2.

**The deploy is green and the live site cannot log anyone in.** This should now be impossible: the
three assertions in §1 fail the run instead. If it happens anyway, the assertions have a hole and
that hole is the bug — do not just fix the variable. Start at
[DEPLOYMENT_VERCEL.md §2.2](DEPLOYMENT_VERCEL.md).

**Android build fails on the SDK.** The workflow installs `platforms;android-37.2` and
`build-tools;37.0.0` explicitly because runner images drift (API 37's platform packages carry the
minor level in their name: `android-37.0`, `android-37.1`, `android-37.2`). If `compileSdk` in
`android/app/build.gradle.kts` moves, update that step in `android-build.yml`, `publish-android.yml`
(its `BUILD_TOOLS_VERSION` too, which is also where `apksigner` and `aapt2` come from) and
`android-emulator.yml` together. The JDK pin is a separate question since 2026-10-09: it is the JDK
that **runs** Gradle (27, Amazon Corretto, §1.12), not the bytecode level, which stays Java 17 in
`compileOptions` — so a JDK bump changes no output, and a bytecode bump needs Android to document a
higher level first.

**A deploy fails on the health poll.** The release script starts the new release on the idle loopback
port (8000 or 8001), polls its `/health` for up to ten minutes and dumps `journalctl -u
fieldrepo-api@<port> -n 80` on failure; the old release keeps serving throughout
([backend/DEPLOY_AWS.md](../backend/DEPLOY_AWS.md) §13). Read that output first; the usual causes are a
bad `BACKEND_ENV` value and Supabase pooler connection exhaustion — both covered in
[QA_AUDIT.md](QA_AUDIT.md).

Note the path: **`/health`, not `/api/health`.** The health routes are declared on the app rather
than on the API router, so they sit outside the `/api` prefix and `/api/health` 404s. Any monitor
pointed at the `/api` form is measuring a 404, not the service.

---

## 7. Invariants the workflow files used to explain in comments

The workflows carry no comments since 4 Nov 2026. These are the reasons that were written in them and
that a change must not undo. Each names the file it governs.

| Rule | Why | File |
|---|---|---|
| Editing `deploy-backend.yml` redeploys the backend | `changes` counts the workflow itself as a backend change, so even a cosmetic edit restarts the API. Batch cosmetic edits with a real backend change. | `deploy-backend.yml` |
| No `paths:` filter on the deploy chain | `workflow_run` fires only when the upstream workflow runs; a paths filter would leave a frontend-only push with no backend run and so no frontend deploy. The `changes` job filters instead, and a skipped `deploy` still ends the run green. | `deploy-backend.yml` |
| `cancel-in-progress` is off for the deploy | Overlapping runs queue. Cancelling mid-release can land in the one fallback that stops the live API; queueing is slow and safe. | `deploy-backend.yml` |
| "Deployed" means the `deploy` **job** concluded `success` | A run whose `deploy` was skipped still concludes `success`. Using it as the baseline would put the baseline on a commit the box never saw. The current run is excluded by id, so a re-run cannot diff against itself. | `deploy-backend.yml`, `changes` |
| The push range and the last-deployed range are **unioned**, never substituted | Adding files can only turn an area from false to true, so the union can never skip a deploy. A baseline missing from the checkout (a force-push, history rewritten) means "deploy". | `deploy-backend.yml`, `changes` |
| Herestrings, not pipes, into `grep -q` | `grep -q` exits at its first match; the writer then dies of SIGPIPE, `pipefail` makes the pipeline fail, and an area that changed reads as unchanged. The sister repository fixed the same line. | `deploy-backend.yml`, `deploy-frontend.yml` |
| `checks.yml` is looked up by file name | A display-name lookup breaks silently the day somebody renames the workflow: an empty answer looks like "not started yet". | both `wait-for-checks` |
| `actions: read` is required | Without it the run and job lookups get a 404 that looks exactly like "nothing has run yet": the wait sits out its budget and fails. | both deploy workflows |
| Secrets travel on ssh's stdin, never as arguments | An argument is visible in `ps` on the box and lands in the runner's shell history. A `bash -s` heredoc already owns stdin, so a secret goes first to a mode-600 file the script deletes, even on failure. | `deploy-backend.yml` |
| `DATABASE_URL`, CORS, the mail sender and the sign-in ids are pinned authoritatively | `BACKEND_ENV` is a write-only secret that can only be replaced whole. The first deploy after the 13 Sep 2026 database move would have restored the old Tokyo DSN with every check green. The pin deletes the inherited line and writes the one source of truth, which is also what `backup-db.yml` dumps. | `deploy-backend.yml` |
| `TRUSTED_PROXY_HOPS=2` only when the origin lock holds | With two hops the rate limits key on the viewer CloudFront saw, which is safe only if nobody can reach nginx directly. The runner tries ports 80 and 443 on the box itself; anything but refused, timed out or 403 pins 1 and warns. | `deploy-backend.yml` |
| No two-step key that was in use may go missing | The current key comes from the Actions secret, else `BACKEND_ENV`, else the box's old `.env`; every other key seen is carried into the previous-keys list. A key id seen with two different keys fails the deploy, and a dry run of `scripts.reencrypt_two_factor_secrets` after the switch fails it if any secret cannot be opened. | `deploy-backend.yml` |
| `AADHAAR_FINGERPRINT_KEY` must equal the box's | Every stored fingerprint, and duplicate matching with the designer portal, depends on it. A different non-empty secret fails the deploy; an empty one keeps the box's key. | `deploy-backend.yml` |
| A release venv is never moved | pip writes its absolute path into every script's shebang, and the Prisma generator runs one. The venv is built at its final path and reached through the `.venv` symlink. | `deploy-backend.yml`, `blue_green.sh` |
| Port 22 closes whatever happened | The close step is `if: always()`; a /32 left open would belong to whoever gets that runner address next. | `deploy-backend.yml` |
| ElevenLabs is asked from the box, never from CI | Each portal's key is IP-locked to its own server. The deploy runs curl over ssh with the key in a header file and prints status codes only. | `deploy-backend.yml` |

---

## How this document is kept true

Everything here describes the YAML files under `.github/workflows/` (twenty-seven on 2026-12-26), so almost all of it is mechanically checkable — and the
parts that are not are exactly the parts that were wrong before.

| Claim class | Kept true by |
|---|---|
| The workflows, their triggers and their step order | `.github/workflows/*.yml`. `grep -n "^name:\|^on:\|    - name:" .github/workflows/deploy-frontend.yml` renders the shape of a workflow in one command. The §1 table is a *list*, not a count, for the same reason the workflow headers are: a new file falsifies a count silently. |
| The secrets **table** (names and purposes) | `grep -ho 'secrets\.[A-Z_]*' .github/workflows/*.yml \| sort -u` lists every secret the workflows read. Anything in that output missing from §2 is undocumented. |
| Which secrets **exist** | **Not checkable from a checkout, and deliberately not stated.** `gh secret list`, or the Actions settings page. A previous version asserted an inventory here and it went stale within days. |
| The three job names in §1 and §3.5 | `grep -n "    name:" .github/workflows/checks.yml`. These are the strings branch protection matches; if they stop agreeing with this document, the required checks are silently matching nothing. |
| What the checks actually run | The `run:` lines of `.github/workflows/checks.yml`. §4 repeats each command so it can be pasted — if a job's command and §4's disagree, §4 is the one that is wrong. |
| The two licensed-failure lists | The heredocs inside `checks.yml` (`expected-failures.txt`, `known-doc-problems.txt`) are the authority; §1's tables describe them. **Both may only shrink.** Re-run the two commands in §4 to see the real current sets — and note that the workflow itself warns on every run about any entry that no longer describes anything, so the lists cannot rot quietly the way this prose can. |
| The §5 non-gates | The absence of a job. A row leaves that list when a workflow gains the step — so re-read §5 against the workflow files, not against memory. Three rows left it on 2026-09-14. |
| The measured figures in §1 (`1019 passed`, `104 specs`, `4 problems`) | Dated, and measured on a laptop rather than a runner. Totals move the day anybody adds a test or a document; re-run the §4 commands and re-date them, or delete them. The only numbers the workflow itself enforces are floors, not targets. |
| Vercel project settings (Root Directory, Git link, `createDeployments`, Node.js Version) | **UNVERIFIED from here** — dashboard state. §3 and §6 say what they must be. At deploy time the workflow **asserts** Root Directory and the project's name (since 2026-10-09, only `field-repository` may be published to), and **warns** on a Node.js Version that differs from `engines.node` in `frontend/package.json`, then prints the runtime the built functions carry; the Git link and `createDeployments` are checked by nothing. |
| The deploy wait | `scripts/ci/wait_for_checks.sh`, run by `wait-for-checks` in both deploy workflows and by the `Changed areas` job of a push run, and identical in designer-portal (`peer_checkout.sh` compares it). `GATING_JOBS` in each caller must hold the same three names as `checks.yml`'s jobs (`grep -n "GATING_JOBS" .github/workflows/*.yml`). A renamed job makes both waits time out, with every poll naming the job it is still waiting for. `scripts/ci/test_wait_for_checks.sh` runs it against stubbed runs and pull requests in the Deploy scripts job. |
| The carried results (§1.13) | `scripts/ci/carry_results.py` holds the table and the rules, and `scripts/ci/test_carry_results.py` runs in the Deploy scripts job: it tries each rule against a small repository and stubbed runs, and checks that every job in the table exists under that name, is wired to the decision and does not read the other portal. When a job starts to read a new place, take that place out of its `unread` list. |
| The production domain serving the new deployment | Asserted after every publish, not measured here: the deploy job reads which deployment `field-repository.vercel.app` resolves to, promotes the upload out of a rollback, and fails if production is still elsewhere (§1, the three assertions). That a rollback turns auto-assignment off is Vercel's documented behaviour, linked there; that `field-repository.vercel.app` is a project domain rather than a hand-set alias was measured on 2026-10-09 (**Project → Settings → Domains**). |
| The action pins (§5) | `grep -nE "^\s*(- )?uses:" .github/workflows/*.yml` — every hit must read `owner/repo@<40-hex SHA> # vX.Y.Z`. To check one against its comment, or to redo one by hand: `gh api repos/<owner>/<repo>/git/ref/tags/<vX.Y.Z> --jq .object`. A `commit` object's `sha` is the pin; a `tag` object is an annotated tag, so read the commit it points at with `gh api repos/<owner>/<repo>/git/tags/<sha> --jq .object`. Only the SHA runs and only the comment gets read, so a comment that names a different release from its SHA is the bug. |
| The backend dependency lock (§1) | `backend/requirements.lock` is generated: its header is the command, with the Python version (3.15) and the platform it was resolved for. Re-run the command in §1 and diff — an empty diff on the same day means it is current. `grep -n "requirements.lock" .github/workflows/checks.yml .github/workflows/deploy-backend.yml backend/Dockerfile` finds every place that installs it. |
| The web app's two TypeScripts (§1) | From `frontend/`: `npx tsc --version` must print 7.x, `npx tsc6 --version` 6.x, and `node -p "require('typescript').version"` 6.x. The day typescript-eslint's peer range admits 7 (`npm view typescript-eslint peerDependencies`), the subsection's last paragraph is the removal recipe. |
| ESLint 10 and its three out-of-range plugins (§1) | The lint step fails loudly if the shim goes (`Error while loading rule`). `npm view eslint-plugin-react peerDependencies` (and the same for eslint-plugin-import and eslint-plugin-jsx-a11y) says when the `ERESOLVE` warnings should stop. |
| npm 12 and the install-script policy (§1) | The web job's "Install npm 12" step prints `npm --version` (12.x), and its Install step prints no `install scripts blocked` lines. From `frontend/`, with npm 12, `npm install-scripts ls` must print "No packages with unreviewed install scripts". The day the Node in `engines.node` bundles npm 12 (its release notes say so), delete the "Install npm 12" step from `checks.yml` and from `deploy-frontend.yml`. |
| The runner images | `grep -n "runs-on" .github/workflows/*.yml`: no job names `ubuntu-latest`. Backend and database tests, request-body validation, `targeted-tests.yml`, Deploy scripts, every Design fidelity job except `Changed areas` and backup-db's `pg_dump to S3` name `ubuntu-26.04`; every other job names `ubuntu-24.04` (since 2026-12-12). The jobs a picker routes read `fromJSON(needs.<picker>.outputs.routes)`, which names `iit-fast` only for the jobs given one of the owner's idle runners; everything else falls back to the job's hosted image. Delete `EMULATOR_RUNNER` and every job runs hosted. |
| The interpreter CI tests and the box runs (§1, §3) | No test since 2026-12-12; by hand: `python-version` in `checks.yml` must be the CPython version `deploy-backend.yml` and `infra/terraform/user_data.sh` pin, and those two must pin the same python-build-standalone asset and SHA-256, verified before it is unpacked, with its standard library byte-compiled before the build takes its name. Where each pin came from, and how to move it: [backend/DEPLOY_AWS.md](../backend/DEPLOY_AWS.md) §9. |
| Branch protection: whether the checks are required | **UNVERIFIED from here** — console state, and the single most load-bearing unverifiable claim on this page. Nothing in `.github/` can assert it. **Settings → Branches**, or `gh api repos/:owner/:repo/branches/main/protection`; on 2026-12-26 it required `Checks gate`, `Design fidelity gate` and `Android gate`. |
| Everything about cutting a release | [RELEASING.md](RELEASING.md), which owns it. This document states only where `publish-android.yml` sits in the pipeline and which secrets it reads; if the two disagree about anything else, RELEASING.md wins. |

**Review triggers:** any change under `.github/workflows/`, `frontend/vercel.json`, or
`infra/terraform/user_data.sh` (which defines the services stage 1 restarts). Also: any change to the
two licensed-failure lists in `checks.yml`, because shrinking one is exactly the event that makes
§1's tables wrong.

**The failure mode to watch for in this document specifically:** it accumulates entries about
console state — a Vercel toggle, a secret, an Ignored Build Step — that nobody can verify from the
repository and everybody assumes is still true. Each such claim is marked **UNVERIFIED**. When one
turns out to be wrong, do not just correct the value: ask whether the claim belongs here at all, or
whether the pipeline should be asserting it at runtime the way §1's three environment assertions now
do.
