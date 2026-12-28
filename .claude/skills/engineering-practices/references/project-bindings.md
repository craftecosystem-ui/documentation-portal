# Project bindings: documentation-portal

The project-specific file of the practice skills (`engineering-practices`, `backend-practices`,
`frontend-practices`, `android-practices`, `testing-practices`). The rules live in the skills and
do not change with the project; the facts below do. Review this file whenever the layout, the
tooling or a workflow changes, and update the date. The sibling file in designer-portal has
the same sections; keep them aligned and let them differ only where the code differs.

Last reviewed: 2026-12-12.

| For | Read |
|---|---|
| The system map, the request path and the offline outbox | `docs/ARCHITECTURE.md` |
| Pipelines, jobs, secrets by name, troubleshooting | `docs/CI.md` |
| Releases and the data steps each one takes | `docs/RELEASE.md` |
| Publishing the Android app | `docs/RELEASING.md` |
| Every document, and where each reader starts | `docs/README.md` |

## What this repository is

Field Repository (`documentation-portal`, FieldRepository): researchers document crafts in the
field (artisans, products, processes, tools, questionnaire interviews and their media) and review
what was recorded, offline on Android. One FastAPI backend serves a Next.js web client and a
Kotlin and Compose Android client. Its sibling is designer-portal (DesignWorkshop). The two will
merge.

## Layout

```
backend/app/api/          router.py and routes/<resource>.py: the HTTP entry points
backend/app/core/         settings, database, security, the role ladder (roles.py) and request
                          dependencies (deps.py)
backend/app/schemas/      Pydantic request and response models
backend/app/services/     domain services, one topic per module; subpackages datareport/,
                          data_explorer/, field_voices/
backend/app/questionnaire/   the questionnaire engine (shared tree, a copy)
backend/app/transcription/   the transcription package (shared tree, a copy)
backend/app/ai_features/  provider registry, runtime and settings for the AI features
backend/app/scale/        cache, rate limit, keyset paging, single flight, replica routing
backend/app/data/         vendored datasets and vocabularies
backend/app/scripts/      modules run as `python -m app.scripts.<name>`
backend/app/main.py       the ASGI app
backend/app/worker.py     the queue worker process
backend/app/prisma_cli.py the Prisma command line with the lazy types installed
backend/prisma/           schema.prisma, migrations/, migrations_pending/
backend/scripts/          operator scripts: seeds, backfills
backend/deploy/           blue_green.sh and its test
backend/tests/            pytest; database-backed modules skip without a local Postgres
frontend/app/             Next.js App Router routes; (protected)/ is the signed-in app
frontend/components/      ui/ is the generic kit; one folder per area beside it
frontend/lib/             the API client, session, permissions, offline outbox, formatters, types
frontend/e2e/             Playwright: *-unit.spec.ts and browser specs
android/app/              the Android app, package com.fieldrepository.app
android/core-*/           the trace engine's Kotlin modules (shared tree)
trace-engine/             the trace engine's spec, presets, conformance and bench sets
shared/                   contracts, vectors and manifests both clients and both portals read
scripts/                  sync checks, generators, CI helpers (ci/), repo tools (tools/), ops (ops/)
infra/                    Terraform and the box's first-boot script
docs/                     living documents; tools/check-docs.mjs checks them
.github/workflows/        CI and deploy
```

## Shared homes

| Need | Home |
|---|---|
| Settings and environment | `backend/app/core/config.py` |
| Database client and pool | `backend/app/core/db.py` |
| Tokens, hashing | `backend/app/core/security.py` |
| The current user | `backend/app/core/deps.py` |
| Ranks and role sets | `backend/app/core/roles.py` |
| Base model for every body | `APIModel` in `backend/app/schemas/common.py` |
| Gathered reads | `gather_reads` in `backend/app/services/concurrency.py` |
| Object storage | `backend/app/services/s3.py` |
| Managed keys | `backend/app/services/managed_secrets.py` |
| Generated names | `backend/app/services/naming.py`, `frontend/lib/naming.ts`, and the `naming` skill |
| The web API client | `frontend/lib/api.ts` |
| Web permissions mirror | `frontend/lib/permissions.ts` |
| Web formatters | `frontend/lib/format.ts` |
| Offline outbox | `frontend/lib/offline.ts`, and `Offline.kt` under the Android `data` package |
| Enums and vocabularies both sides read | `shared/enums.json`, `backend/app/shared_vocab.py` |

## Shared trees

These are byte-identical in both portals. They are edited in designer-portal and copied here by
its sync scripts; a manifest in `shared/` pins each copy. Never edit a copy here.

| Tree | Checked here by | Manifest |
|---|---|---|
| Questionnaire engine: backend, web, contracts | the parity tests in `Questionnaire parity (both portals)`, against designer-portal's checkout | `shared/questionnaire.sha256` |
| Questionnaire and recording on Android | the same job | `shared/android-questionnaire.sha256` |
| Transcription backend | the same job | `shared/transcription.sha256` |
| Transcript viewer on the web | `scripts/sync_transcript_web.py --check` | `shared/transcript-web.sha256` |
| Transcript viewer on Android | the parity tests, against designer-portal's checkout | `shared/android-transcript.sha256` |
| Data explorer on the web | `scripts/sync_data_explorer.py --check` | `shared/data-explorer-web.sha256` |
| Data explorer on Android | the parity tests, against designer-portal's checkout | `shared/android-explorer.sha256` |
| Data report | `scripts/sync_data_report.py --check` | `shared/data-report.sha256` |
| Field voices (the same script in both portals; agree the editing side before changing it) | `scripts/sync_field_voices.py --check` | `shared/field-voices.sha256` |
| Trace engine: web, Kotlin, spec, conformance | `scripts/sync_trace_engine.py --check` | `shared/trace-engine.sha256` |

Change designer-portal, run its sync script with `--to` this checkout, commit both. Portal-only
behaviour lives beside a shared tree, never inside it. `shared/questionnaire-features.json` lists
every cross-client questionnaire feature. `docs/ARCHITECTURE.md` (code shared with the designer
portal) draws the whole arrangement.

## Generated files: regenerate, never edit

| File | Command |
|---|---|
| `docs/REPO_FACTS.md` | `node docs/tools/check-docs.mjs --write`, after `git add` |
| The Prisma client | `python -m prisma generate --schema prisma/schema.prisma`, from `backend/` |
| `backend/app/shared_vocab.py`, `frontend/lib/shared/enums.ts`, the questionnaire strings on both clients, `SharedEnums.kt` and `shared/manifest.json` | `python scripts/generate_shared.py`, from the sources under `shared/` (`--check` to verify) |
| The questionnaire web types under `frontend/lib/questionnaire` | `python scripts/generate_questionnaire_web.py` |
| `backend/requirements.lock` | the procedure in `docs/CI.md`, the backend dependency lock |
| `docs/readme-kit/assets` | `node docs/readme-kit/tools/build.mjs` |
| The `shared/*.sha256` manifests | designer-portal's sync script that owns each one |
| `frontend/lib/trace/engine/spec.generated.ts` | `scripts/tools/trace_engine_spec.py` |
| `android/app/src/main/assets/district-centres.json` | `python scripts/tools/district_centres.py`, from `backend/app/services/address.py` and the district centroids (`--check` to verify) |

## Budgets

Guidance, not enforced by a tool. A unit over budget is split when it is next changed; a file
already over budget does not grow.

| Unit | Budget |
|---|---|
| Python file | about 400 lines |
| Kotlin file | about 400 lines |
| function, method or composable | about 40 lines |
| parameters | 5, options named |
| nesting depth | 3 |
| React component file | about 150 lines |

## Versions

The latest stable release of everything. Where each is pinned:

| What | Where |
|---|---|
| Python on CI and on the box | `python-version` in `.github/workflows/checks.yml`; the python-build-standalone URL in `.github/workflows/deploy-backend.yml` and `infra/terraform/user_data.sh` |
| Backend packages | `backend/pyproject.toml`, locked in `backend/requirements.lock` |
| Node and web packages | `engines` and the dependencies in `frontend/package.json`, locked in `frontend/package-lock.json` |
| Gradle plugins, Kotlin | `android/build.gradle.kts` |
| Android SDK levels and libraries | `android/app/build.gradle.kts` |
| GitHub Actions | pinned to a commit SHA in each workflow |

## Commands

Static checks only on a development machine. Suites, builds, the database and the emulator run
on GitHub Actions.

| Purpose | Command |
|---|---|
| No comments | `python scripts/tools/strip_comments.py --check` |
| Backend lint | `ruff check .` from `backend/` |
| Web types | `npx tsc --noEmit` and `npx tsc6 --noEmit` from `frontend/` |
| Web lint | `npx eslint . --max-warnings=0` from `frontend/` |
| Documents, paths and generated counts | `node docs/tools/check-docs.mjs` |
| Shared trees unchanged | `python scripts/sync_trace_engine.py --check`, and the same flag on the other sync scripts |

## CI

| Workflow | Runs | Jobs to know |
|---|---|---|
| `.github/workflows/checks.yml` (Checks) | every pull request and push to `main` | gating: `Backend tests`, `Web typecheck, lint and unit specs`, `Docs check`. Also `Backend database tests` (2 shards), `Comment stripper`, `Shared-file manifests`, `Questionnaire parity (both portals)`, `Every client request body validates against its backend model`, the browser jobs |
| `.github/workflows/android-build.yml` (Android build) | pull requests touching `android/`, and after the frontend deploy | compile, JVM unit tests of `:app` and the five `:core-*` modules, lint, debug APK |
| `.github/workflows/android-emulator.yml` (Android emulator smoke) | by dispatch | targeted classes, the debug APK and its device tests on an emulator, record saves against a CI backend, the take-interview flow on a phone and a tablet |
| `.github/workflows/design-fidelity.yml` (Design fidelity) | pull requests, dispatch | boards against the web and Android builds |
| `.github/workflows/targeted-tests.yml` (Targeted backend tests) | hotfix branches, dispatch | the files listed in `backend/tests/targeted.txt`, against a database |
| `.github/workflows/e2e-live.yml`, `.github/workflows/release-gate.yml` | by dispatch | the browser suite on a live stack; read-only checks against production |
| `.github/workflows/readme-check.yml` (README check) | changes to `README.md`, `docs/` Markdown, `.claude/skills/` | Markdown, images and mermaid render on GitHub |
| `.github/workflows/deploy-backend.yml`, `.github/workflows/deploy-frontend.yml`, `.github/workflows/publish-android.yml` | push to `main`, a version tag | blue/green to EC2, then Vercel, then the signed APK |

`Failing-first proofs` in Checks runs only the entries listed in `backend/tests/failing_first.json`.
It demands no test for a change; an entry is removed once its release is on `main`.

## Version control and release

- `main` is the only long-lived branch and is what ships. Each batch of work goes on one short-lived
  branch of the same name in both portals, with a pull request into `main`; `main` is fast-forwarded
  to it and the branch is deleted straight after.
- Commit messages are one plain sentence saying what the code now does. Author and committer
  `ankits1802 <ankits1802@gmail.com>`. No trailers.
- A push to `main` deploys: Checks, then the backend blue/green, then the web client, then the
  Android build. Both portals' `main` branches land within about ten minutes of each other,
  because each repository's Checks compares its shared files with the other's.
- Migrations run while the previous release is still serving. A migration adds; a later release
  drops.
- One release per batch, one deployment per platform.

## Living documents

| Document | Must stay true about |
|---|---|
| `docs/ARCHITECTURE.md` | the system map, request path, authentication, capture, the outbox, deployment shapes |
| `docs/DATA_MODEL.md` | what is stored and how it relates |
| `docs/PERMISSIONS.md` | who may do what, and the review states |
| `docs/SECURITY.md` | transport, secrets, personal data, open risks |
| `docs/ENVIRONMENT.md` | every environment variable, and where production runs |
| `docs/CI.md` | pipelines, jobs, secrets by name |
| `docs/RELEASE.md` | releases and their data steps |
| `docs/RELEASING.md` | cutting and publishing an Android release |
| `docs/OPEN_FINDINGS.md` | the debt register: known defects and what would clear each |
| the document that owns the topic | decisions: there are no separate decision files here |
| `docs/REPO_FACTS.md` | generated counts; never edited by hand |
| `docs/README.md` | the index of every document |

Every document under `docs/` ends with a section saying how it is kept true.

## Where the code does not yet meet the rules

Known gaps on 2026-12-12. New code follows the rule; it does not
copy the gap. Android's are in `../../android-practices/references/project-android.md`.

| Rule | State |
|---|---|
| Size budgets | 70 of 386 Python files under `backend/app` exceed 400 lines (the largest is 2,837); 170 of 387 `.tsx` files under `frontend/components` and `frontend/app` exceed 150 |
| Budgets are checked by a tool | no tool checks size, nesting, parameters or import direction |
| Routes are thin | routes hold queries and rules: `backend/app/api/routes/data_browser.py` is 2,837 lines, `questionnaire.py` 2,750 |
| Gathered reads go through `gather_reads` | 7 bare `asyncio.gather` calls under `backend/app`, outside the helper and the scale self-check |
| Only `core/config.py` reads the environment | 6 other files under `backend/app` read it |
| Catch the narrowest exception | 250 `except Exception` under `backend/app` |
| Rank helpers have one home | `has_rank` and `is_admin` are defined again in three service and port modules |
| Requests go through `lib/api.ts` | 8 files under `frontend/components` and `frontend/app` call `fetch` directly, some of them for static assets or presigned URLs |
| Python version stated once | `requires-python` says 3.14 or later; CI and the box run 3.15 |
| Reasons have a home | there is no `docs/INVARIANTS.md` here, as designer-portal has; reasons are spread over `docs/ARCHITECTURE.md` and `field-repo-frontend` |
| Decisions are recorded | no decision files under `docs/`, as designer-portal has |
| The same skills in both portals | no `motion` or `gsap` skill here |
| Tests only where necessary | 315 entries under `backend/tests`, 220 under `frontend/e2e` (163 unit specs; 140 spec files call `readFileSync`), 255 Kotlin JVM test files |

## How this file is kept true

| What | Kept true by |
|---|---|
| Paths named here | they are checked against the tree when this file is reviewed; a path that no longer exists is a defect |
| The commands | the jobs in `.github/workflows/checks.yml` run the same commands |
| The shared trees | the `Shared-file manifests` and parity jobs in Checks |
| The living documents | `node docs/tools/check-docs.mjs`, and each document's own closing section |

Re-read it when a package, a sync script, a workflow or a job name changes, or the owner adds a rule.
