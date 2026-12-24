# Backend code quality audit: documentation-portal

Audit of `backend/` and `scripts/` on 2026-12-12. It was measured against the engineering-practices and backend-practices rules, the naming convention, and the security-audit skill in its guidance mode. That covered route authorisation, secrets and configuration, raw SQL and error handling; it was not the skill's full audit workflow.

- **Base.** Every `file:line` below is taken at `integration/release-fr` 4d62e888, before the fixes on `quality/backend`.
- **Companion.** The same audit for designer-portal is in that repository at `docs/quality/backend.md`.

## How it was measured

| Check | Tool | Notes |
|---|---|---|
| Lint | ruff 0.17.7 | Run twice: with this repository's own `backend/pyproject.toml`, and with designer-portal's lint selection for comparison. |
| Types | mypy 2.4.1 | At the time of this audit neither portal configured a type checker, so this was an ad hoc lenient run: `ignore_missing_imports`, prisma not followed, Windows platform. `backend/pyproject.toml` now carries the configuration (see H2). |
| Dead code | vulture 2.16, then a whole-word `git grep` of each name | The grep covered `backend`, `scripts`, `frontend`, `android`, `shared`, `infra`, `docker` and `.github`, in both portals' worktrees. |
| Structure | an AST pass over `backend/app` | Measured file and function sizes, positional parameters, nesting, broad `except` handlers, awaited database calls inside loops, `find_many` without `take`, and the route decorators with their dependencies. |
| Raw SQL | ruff S608 | |
| Duplication across portals | file-by-file comparison with designer-portal | Excludes the manifest-pinned files. |

Two caveats apply to these measurements:

- **The CodeGraph index was not used for proof.** It follows `main`, which is 180 commits behind this base, so every "zero references" claim rests on the grep instead.
- **No test suites ran.** pytest needs a database. The new `tests/test_env_file.py` is the exception: it needs no database and passed locally with `--noconftest` (deleted in the second test prune, 2026-12-24).

### Verifying each fix

After every fix commit, the following were checked:

- `ruff check . --select F` reports no new finding.
- `python -m compileall app` still compiles.
- The mypy output was diffed against the baseline, which counted 292 errors in 104 files. Each fix only removed errors and none added one. The total is now 291.

## Fixed on `quality/backend`

| Commit | Kind | What |
|---|---|---|
| f43a20f0 | Dead code | 33 functions, methods, classes and constants with no reference in either portal are deleted, together with the imports only they used. The list is below. |
| 3bcfe4af | Consistency | `ai_features/settings.py` reads the `.env` file and the environment through `app/core/env_file.py`, the helper designer-portal now uses for its two identical copies. The behaviour is the same. |
| a889fbc0 | Unused import | `api/routes/questionnaire.py:34` imported `is_admin` and never called it. |
| 8d7d927d | Test | `core/env_file` gets a test whose expected values are written by hand. |
| 249ec0f8 | Type annotations | `worker.run_search_index_pass`, `run_scheduled_reports` and `run_reports_lane` (`settings: Any`, as the rest of the worker types it) and `schemas/records.validate_measurement_methods` are annotated. See L14. |

The 33 deleted symbols:

| Module | Deleted |
|---|---|
| `schemas/common.py` | `ExtraMetadataMixin` |
| `ai_features/providers/rembg_local.py` | `reset_session_cache` |
| `core/deps.py` | `assert_admin_or_owner`, and `assert_owner_or_admin`, which only that alias called in this portal. |
| `services/access.py` | `assert_can_comment`. Its check is inlined in `data_access.add_comment`. |
| `services/ai.py` | `_speaker_turns`, `_speaker_count`, `_elevenlabs_fields`, `_elevenlabs_text`, `_deepgram_text`, `_rate_limited_result` |
| `services/app_settings.py` | `order_violations` |
| `services/artisan_duplicates.py` | `score_or_floor` |
| `services/artisan_identity.py` | `resolve_pehchan_fields` |
| `services/consent_gate.py` | `DocumentationConsentGate` |
| `services/geography.py` | `known_states`, `seat_coverage`, `DistrictAnchors.vote_count` |
| `services/media_naming.py` | `clip_words`, `hyphenate`, `display_stem`, `MARK_CATEGORIES` |
| `services/naming.py` | `session_filename` |
| `services/questionnaire_library.py` | `_write_structure`, `_create_form` |
| `services/record_fields.py` | `record_table` |
| `services/records.py` | `relation_filter`, and `transcript_withheld`, a stub that always returned `False`. |
| `services/standard_values.py` | `gender_labels`, `material_family_codes` |
| `services/text_format.py` | `title_case_rule` |
| `services/two_factor.py` | `clear_failures`. Superseded by `settle_success`. |
| `services/workshop_access.py` | `workshop_assignee_ids` |

`naming.py`, `media_naming.py` and `standard_values.py` were byte-identical to designer-portal's copies. The same deletions were made there, and they are still identical.

## Findings, ranked

Severity:

- **High:** wrong behaviour in production now, or a gap that hides such bugs.
- **Medium:** an integrity, authorisation or maintainability risk that needs a decision.
- **Low:** clean-up.

### High

**H1. Fixed: the backend is linted.**

- **Gate since 2026-12-13:** `checks.yml`'s backend job runs `Lint the backend with ruff`, copied from designer-portal's. Before that no workflow ran ruff on this backend.
- **No real configuration:** `backend/pyproject.toml` sets only `line-length` and `target-version` under `[tool.ruff]`, with no `[tool.ruff.lint]` selection. Under ruff 0.17.7's defaults that reports 920 findings.
- **Under designer-portal's selection:** the same code has 427 findings.

| Rule | Findings | Note |
|---|---|---|
| I001 | 149 | |
| RUF100 | 38 | |
| UP037 | 30 | |
| DTZ001 | 27 | naive datetimes |
| UP035 | 15 | |
| FURB157 | 14 | |
| UP017 | 13 | |
| PLW0108 | 12 | |
| BLE001 | 10 | |
| RUF005 | 10 | |
| PLW2901 | 10 | |

- **Findings that point at real defects:**
  - `tests/test_record_update_precondition.py:52-53` (B015) compares `assert_expected_updated_at(...) is None` without `assert`. The test still proves the call does not raise, but it checks nothing else.
  - `api/routes/data_browser.py:112` (F401) imports `XLSX_MIME` and never uses it. It is left alone because the performance lane owns that file.
  - `services/workshop_auto_map.py:34` and `services/artisan_merge.py:894` (S112) `continue` past a broad exception.
- **Fixed (d4aacf61):** `backend/pyproject.toml` now carries designer-portal's `[tool.ruff.lint]` block. ruff's safe fixes (no `--unsafe-fixes`) are applied to 74 files in `app/` and `scripts/`. Those fixes are 158 findings, mostly sorted imports (50), unused `noqa` markers (38), unquoted annotations (18) and `typing` imports moved to `collections.abc` (14). Every changed module imports cleanly, except `app.main`, which fails the same way before and after because the local environment lacks XlsxWriter.
- **Left alone:** manifest-pinned files (none had findings), `api/routes/data_browser.py`, which the performance lane owns, and `tests/`, which the test-pruning lane owns.
- **Then open:** 291 findings: 239 in `tests/`, 48 in `app/` and 4 in `scripts/`. By 2026-12-13, 208 remained.
- **Fixed (`quality/fr-ruff`, 2026-12-13):** the 208 are at zero, with no per-file ignores and no rule removed. ruff's safe fixes cleared 116. The rest were rewritten by hand, the same way designer-portal had already rewritten the same code where it shares it. Eleven lines carry a `noqa`: ten `BLE001` on deliberate catch-all fallbacks, and one `FURB162` in `scripts/questionnaire_purge.py`, which reads an operator's CSV whose date format nothing here controls. The two shared files touched, `app/services/cross_portal.py` and `tests/test_naming.py`, changed the same way in designer-portal, which dropped its per-file ignores for them.

**H2. Fixed: mypy checks `backend/app` with no errors.**

- **Configuration:** `[tool.mypy]` in `backend/pyproject.toml`, the same in both portals. mypy 2.4.1 targets Python 3.15 on Linux and checks `app`. It starts from the lenient audit settings (`ignore_missing_imports`, `follow_imports = "silent"`) and adds `warn_unused_ignores`, `warn_redundant_casts` and the pydantic plugin. Prisma is skipped (`follow_imports = "skip"`), so the result does not depend on whether the client has been generated. mypy is in the `dev` extra and in `requirements.lock`.
- **Measured:** The audit's ad hoc run (Windows, Python 3.14) reported 292 errors in 104 files. The same run for Linux and Python 3.15 reports 292. With the configuration and before any fix: 247 errors in 90 files, and 241 with the pydantic plugin, which removes only the `Settings()` environment fields. After: 0 errors in 387 source files.
- **Left out, typed after their owners land** (`ignore_errors`): `app.api.routes.data_browser`, `app.api.routes.data_explorer`, `app.services.data_explorer` and its modules, `app.services.craft_master`, `app.services.field_voices.gone` and `app.services.transcript_pipeline`. These are the files the data-tree rewrite and the data explorer work own.
- **How the errors were fixed:** with annotations, narrowing and precise return types, not with `Any` or casts. `gather_reads` has overloads in the same way as `asyncio.gather`, so each of up to eleven reads keeps its own type. The shared questionnaire, transcription, data report and field voices packages were fixed once and synced, and their manifests were regenerated.
- **`# type: ignore` left:** FastAPI's injected `request: Request = None` parameters keep `[assignment]`, because FastAPI refuses `Request | None` at route registration. `prisma_lazy_types.py` keeps `[arg-type]` and `[assignment]` on its loader, because typeshed's loader protocol still requires `load_module`, which the Python 3.15 loader stubs no longer have. Every other suppressed error was fixed where it arises.
- **Bugs found by the type check:** the scale self-check crashed instead of reporting a failed keyset check when a cursor did not round-trip. `app.core.deps` now re-exports `as_instant`, which `record_changes` imports from it once the shared backend files are synced.

### Medium

**M1. Open: unbounded queries on request paths.**

- Fixed on `fix/backend-rules`: `services/artisan_merge.py` (`merge_candidates`) loaded every artisan on each page request, then paired them in memory. `CANDIDATE_IDS_SQL` now keeps, in one set-based query, only the artisans that share a phone key or a name-and-place key with another, plus any whose name, place or phone holds non-ASCII text (whose keys SQL cannot fold as Python does), and the unchanged `find_candidates` pairs those. Every member of a pair passes the filter, so the pairs and their pages are the full scan's; `tests/test_artisan_merge_candidates_db.py` holds the query to the full scan on Postgres.
- Fixed on `fix/backend-rules`: `api/routes/feedback.py` (`list_feedback`) returned every feedback row unpaged. It now pages as designer-portal's does: 200 rows by default, `page` and `pageSize`, a bare array for released Android builds, and `X-Total-Count` (exposed to the browser) and `X-Truncated`. The web and Android lists say "Showing N of M." and offer Show more until the last row.
- Also unbounded:
  - `routes/artisans.py:571` and `routes/tasks.py:1071`: all questionnaires.
  - `routes/map_coverage.py:166`: all geo aliases.
  - `services/workshop_inference.py:201`: all workshops.
- **Scale:** in total, 277 `find_many` calls have no `take`, and 19 have neither `where` nor `take`.

**M2. Open: oversized units.**

| Measure | Budget | Over budget |
|---|---|---|
| File | 400 lines | 70 of 386 files; 13 are over 1,000 |
| Function | 40 lines | 310 functions; 46 are over 100 and 9 over 200 |
| Positional parameters | 5 | 71 functions, mostly FastAPI list routes with query parameters |
| Nesting | 3 | 107 functions |

Largest files:

| Lines | File |
|---|---|
| 2,838 | `api/routes/data_browser.py` |
| 2,751 | `api/routes/questionnaire.py` |
| 1,566 | `services/transcript_pipeline.py` |
| 1,413 | `api/routes/tasks.py` |
| 1,361 | `questionnaire/recordings.py` |
| 1,298 | `services/data_explorer/filters.py` |
| 1,241 | `services/artisan_merge.py` |

Longest functions:

| Lines | Function |
|---|---|
| 307 | `data_browser._report_records` (:1823) |
| 257 | `export.dataset_manifest` (:106) |
| 255 | `questionnaire_consolidation.consolidate_for_artisan` (:69) |
| 243 | `data_explorer/filters.facets` (:1010) |
| 238 | `questionnaire.apply_parsed_edit_in` (`routes/questionnaire.py:1940`) |
| 232 | `questionnaire_xlsx._read_questions` (:526) |

**M3. Partly fixed on `fix/android-findings`: about 7,500 lines were copied between the portals with nothing keeping them equal.**

- **Fixed (ba711a96):** `shared/backend-common.sha256` pins the 78 backend files that are now the same in both portals (15 near-identical ones converged first), with `scripts/sync_common.py --check`. Left out: `services/craft_master.py` (the performance lane is changing it), the data explorer, `backend/tests`, and files another manifest already pins.

- **Identical copies:** 55 files exist byte-identically in both portals, outside every `shared/*.sha256` manifest (7,524 lines). Among them:
  - `services/craft_master.py`
  - `services/naming.py`
  - `services/media_naming.py`
  - `services/standard_values.py`
  - `core/validation_errors.py`
  - `services/cross_portal.py`
  - `services/aadhaar_fingerprint.py`
- **Drifting copies:** 43 more files are at least 90% similar and have already drifted. Examples:
  - `routes/map_points.py`
  - `services/managed_secrets.py`
  - `services/s3.py`
  - `services/credential_links.py`
  - `services/oidc_sign_in.py`
  - `services/search_query.py`
- **Recommendation:** pin the identical files in a manifest with a parity test.

### Low

**L1. Open: dead code in files this lane may not edit.**

These names have no reference in either portal, but they sit in manifest-pinned shared files or in `data_browser.py`, which the performance lane owns.

| Location | Dead names |
|---|---|
| `questionnaire/errors.py` | `raise_http`, `QuestionnaireError` |
| `questionnaire/live.py` | `is_live` |
| `questionnaire/titles.py` | `preview_title` |
| `questionnaire/csv_cells.py` | `writerows` |
| `transcription/consent.py` | `ConsentGate` |
| `transcription/contract.py` | `SttProvider` |
| `transcription/languages.py` | `is_confirmed` |
| `transcript_pipeline.py` | `speaker_color` |
| `data_explorer/filters.py` | `record_status_where` |
| `data_explorer/zipstream.py` | `zip_bytes` |
| `data_browser.py` | `_visible_only` (:346), `_split_leaf` (:378), `_artisan_names` (:548) |

`questionnaire/shims_dr.py` is unused here by design. Designer-portal calls it.

**L2. Open: broad exception handlers.**

| Measure | Count |
|---|---|
| Broad handlers in `app/` | 258 |
| Of those, handlers that do not re-raise | 222 |
| Of those, handlers that also do not log | 74 |
| Handlers that swallow an error around a database write | 16 |

Silent handlers on write paths:

- `services/artisan_merge.py:1025`: `undo_merge` swallowed a failed interview set-key update. It reported the failure through its `kept` list but logged nothing. Fixed in 5843e0d2: it now also logs a warning naming the interview, as the module's other failure paths do. The success path is unchanged.
- `services/datareport/bundles.py:51`, a pinned file.

Silent handlers on read paths that change what users see:

- `services/completeness.py:310` drops session answers from completeness without a trace.
- `routes/media.py:904` (`pass`).
- `core/db.py:77`.

`transcription_enqueue.is_paused` (:26) answers "paused" on error. That is the correct direction, failing closed.

**L3. Open: database calls inside loops.**

- **Scale:** 220 awaited database operations run inside loops in `app/`, 108 of them reads.
- **On request paths:**
  - `routes/questionnaire.py:872` (`automatic_interview_title`) makes one `find_unique` per artisan in a group interview. One `find_many` would do.
  - `routes/questionnaire.py:2248-2249`: two counts per retired section during a form import.
  - `routes/review.py:385-415`: a loop over the fixed set of record sources. This one is not N+1.

**L4. Open: bare `asyncio.gather` calls.**

- **Scale:** 8 call sites outside `services/concurrency.gather_reads`.
- **All bounded:**
  - Fixed arity: `routes/access_roster.py:87`, `routes/search.py:263`, `scale/selfcheck.py:70`.
  - A semaphore: `routes/artisan_cards.py:100`, `routes/tasks.py:448`, `data_explorer/walk.py:193`.
  - A cap: `datareport/sheets/extras_peer.py:111`.
  - The claimed queue batch: `media_queue.py:1008`.

**L5. Open: `has_rank` and `is_admin` appear in several places.**

- **One definition:** `core/roles.py:41`, `:45`.
- **Delegating wrappers, not copies:** `questionnaire/ports.py:51`, `:55`, `services/questionnaire_ports.py:34`, `:40` and `services/transcript_portal.py:15`.
- **Across portals:** the bodies equal designer-portal's `core/deps.py`. `ROLE_RANK` differs by design: designer-portal has five more roles.
- **Result:** no consolidation needed.

**L6. Open: duplicated helpers inside this portal.**

10 groups of AST-identical function bodies, 68 duplicate lines:

| Copies | Duplicated helper |
|---|---|
| 3 | `_get` in `questionnaire/authoring.py:17`, `questionnaire/library.py:19` and `services/questionnaire_library.py:20` |
| 2 | `parse_hhmm` in `app_settings.py:127` and `transcription/schedule.py:28` |
| 2 | `_iso` in `transcript_insights.py:588` and `transcript_pipeline.py:587` |
| 2 | `_db` in `consent_gate.py:25` and `transcription_enqueue.py:15` |

**L7. Open: Content-Disposition is built by hand.**

- **Where:** `routes/artisan_cards.py:140`, `routes/data_browser.py:1666` and `routes/questionnaire.py:2390` write the header themselves.
- **The helper they skip:** `naming.content_disposition`, which also sends `filename*=UTF-8''`.

**L8. Open: the environment is read outside `core/config.py`.**

- **Files that read it directly (6):**
  - `ai_features/settings.py`, which now goes through `core/env_file.py`
  - `ai_features/providers/rembg_local.py:102`, which sets `U2NET_HOME`
  - `prisma_lazy_types.py:59`
  - `datareport/jobs.py:63`
  - `paid_ai_allowance.py:54`
  - `transcription/workdir.py:34`, `:41`
- **Remaining issue:** `env_file.env_file_candidates` still tries `Path(".env")`, relative to the working directory. Report-only.

**L9. Open: `requires-python` lags the runtime.**

- `backend/pyproject.toml:5` says `>=3.14`.
- Everything else is on 3.15:
  - the Dockerfile (`python:3.15.3-slim-trixie`)
  - the box
  - CI (`3.15` and `3.15.3`)
  - `requirements.lock`, compiled with 3.15
  - ruff's `target-version = "py315"`
- **Recommendation:** raise the floor with designer-portal.

**L10. Open: interpolated SQL (no injection found).**

- **Scale:** ruff S608 flags 113 places.
- **Sample checked:** identifiers come from allowlists or fixed literals, and values are bound:
  - `routes/review.py:244` (`direction` is `DESC` or `ASC`)
  - `questionnaire/filters.py:356`
  - `questionnaire/bindings.py`
- **Result:** no injection found.

**L11. Open: route authorisation is only partly proven.**

- **Routes with no user dependency:** 14 of 440. All are public or token-based by design:
  - login, Google sign-in, logout, set-password, forgot-password and the 2FA verify
  - report-share tokens and unsubscribe tokens
  - the dataset token mint
  - `public/census` and the APK download
- **Mutating routes that depend only on `get_current_user`:** 124. 62 of them call no recognisable guard in the handler.
- **That count is inflated.** The scan reads only `Depends(...)` in the signature. The `questionnaire_v2` routes declare their gate as `dependencies=V2` and are counted as unguarded.
- **Handlers read by hand, each with its guard:**

| Handler | Guard |
|---|---|
| `artisan_cards.reissue_card` (:188) | `record_edit_privilege`, checked inline |
| `cross_portal.set_consent` (:561) | `record_edit_privilege`, checked inline |
| `questionnaire.restore_questionnaire` (:2692) | `questionnaire_library.restore` refuses unless `may_restore`, which allows the author or content admins. |
| `data_access.update_comment` (:364) | Author only. |
- **Recommendation:** add a route-to-guard table test.

**L12. Open: thin tests on critical modules.**

These are the test files that import each module.

| Module | Test files | Module lines |
|---|---|---|
| `services/password_reset` | 1 | 99 |
| `services/two_factor` | 4 | 710 |
| `services/oidc_sign_in` | 2 | 411 |
| `services/user_ai_keys` | 2 | 239 |
| `services/cross_portal_peer` | 3 | 90 |

**L13. Open: routes that no client calls.**

- **Method:** each route's last literal path segment was searched for in the web client, the Android app, `scripts/`, the backend tests and the other portal. Each route below was then confirmed by a search for its full path. A URL built from a template can hide a caller, so this is a lower bound.
- **Routes with no caller in either portal:**

| Route | Where | Note |
|---|---|---|
| `GET` and `PUT /api/artisans/{artisan_id}/recording-consent` | `routes/recording_consent.py:38`, `:45` | The artisan form's consent switch (`RecordingConsentToggle.tsx`) uses the questionnaire consent routes instead. |
| `GET` and `PUT /api/media/{media_id}/recording-consent` | `routes/recording_consent.py:63`, `:71` | Only a migration script's docstring names them. |
| `GET /api/media/jobs` | `routes/media.py:790` | |
| `POST /api/media/jobs/process` | `routes/media.py:813` | |
| `GET /api/craft-codes/questions` | `routes/craft_codes.py:41` | |
| `GET /api/reference/standard-values` | `routes/reference.py:24` | |

- **Not dead:** `GET /api/cross-portal/peer/field-voices/images` has no caller here because KalaVigyan calls it.
- **Why it is open:** removing a route changes the API, so it is report-only.

**L14. Open: type annotations.**

- **Public functions missing an annotation, before the fixes:**
  - `main.lifespan` (:91): no return annotation.
  - `schemas/records.validate_measurement_methods` (:270): fixed.
  - `services/ai_providers.post_gemini` (:333): `post` is untyped.
  - `worker.run_search_index_pass` (:41), `run_scheduled_reports` (:53) and `run_reports_lane` (:60): fixed.
- **Locals mypy cannot type:**
  - `completeness._NOTHING` (:190).
  - `transcript_pipeline.py` (:567): pinned.
- **Fixed** in 249ec0f8.

**L15. Open: `scripts/` is not linted.**

- **Scale:** the top-level `scripts/` is outside any lint step. Under this repository's ruff configuration it has 34 findings, including:
  - PLW1510, `subprocess.run` without `check`: 7. Six of them are in `scripts/tools/trace_engine_pairing.py`.
  - BLE001: 4.
  - B023, a closure over a loop variable: 4, all in `scripts/tools/trace_engine_spec.py`.
  - ASYNC230, a blocking `open` in an async function: `scripts/ci/seed_qv2_stack.py:63` and `scripts/ci/seed_tool_stack.py:53`.
- **Ownership:** the `trace_engine_*` tools belong to the trace lane.

**L16. Fixed on `fix/backend-rules`: comment reads had no documented rule.**

- **The rule now:** `GET /api/data-access/comments` takes exactly the record's own read rule, recorded in `docs/PERMISSIONS.md` beside the delete table. Every signed-in account reads the eight record types comments attach to, so their comments stay open to every signed-in account.
- **The one gap closed:** an interview's own read refuses a deleted or merged interview to everyone but content admins, while its comments still listed. `list_comments` now reads an interview through the same loader, `records.require_live_interview`, moved out of `routes/questionnaire.py` so both use one rule. `tests/test_comment_reads_follow_the_record.py` fails without it.

### Checked and clean

- **Unused modules:** none. Every module under `app/` that nothing imports is one of three things: a file of the shared questionnaire package that designer-portal imports (`questionnaire/shims_dr.py`), a `datareport/sheets` module that `sheets/__init__.load` imports through `pkgutil`, or a `python -m` entry point (`scale/selfcheck`, `scripts/refresh_field_voices`, `scripts/sync_craft_master`).
- **Secrets:** the required secrets in `Settings` (`config.py:308`) have no defaults.
- **Naming:** generated file names go through `naming.py` and `media_naming.py`. The only file names built inline are internal resource paths, such as the `datareport` i18n, schema and snapshot files.

## Not changed here, and why

- **Out of bounds for this lane:**
  - manifest-pinned shared files
  - `data_browser.py` and the data explorer, owned by the performance lane
  - the trace engine
  - workflows
- **Tied to adopting a lint gate:** the CI step for H1, which the coordinator adds. The safe autofixes landed afterwards on `fix/backend-findings`.
- **Behaviour changes:** M1, L7 and L16.
- **Refactors too large for a quality pass:** M2 and M3.
- **REPO_FACTS.md:** it is stale after this branch adds `docs/quality/backend.md`, `app/core/env_file.py` and a test file. The coordinator regenerates it.
