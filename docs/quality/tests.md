# Web test pruning, 2026-12-13

On 2026-12-12 the owner decided the suite should be cut hard, to the tests that are absolutely required.
This file records what that did to documentation-portal's web specs (`frontend/e2e`): what went, what stayed and
why, and what is left to do. designer-portal has its own copy for its own specs. Backend and Android tests
were pruned separately and are not counted here. Every deleted test is listed with its reason in
[tests-deleted.md](tests-deleted.md).

## The rule that decided each test

A test stays only if its failure would mean a real user-visible bug, data loss, or a security or
privacy hole that no other remaining test would catch. In practice a test stayed when it guards:

1. security, sign-in, sessions, permissions, roles, privacy, two-step sign-in, or the Aadhaar
   switches being off by default;
2. data integrity: writes, edits, deletes, sync and the offline queue, imports and exports,
   uploads and media keys;
3. a contract between the client and the backend: request and response shapes, shared vector and
   contract files, and the files the two portals keep identical;
4. the trace engine, which was left to its owners in this pass (below);
5. one happy path and the key failure path of a critical journey;
6. a regression for a bug that reached production, once, when nothing else covers it;
7. an owner rule that is checked statically (no comments, naming, banned controls and APIs);
8. an approved design fidelity board.

Everything else went: tests that read source code as text and look for substrings, tests of copy,
CSS classes, colours, layout, animation and icons, tests of trivial helpers and of library
behaviour, exhaustive variants (one to three representative cases stay), the same behaviour tested
at several layers, browser specs that no workflow runs and that are not the only representative of
a journey, and duplicates.

## The numbers

| | Before | After |
| --- | --- | --- |
| Spec files in `frontend/e2e` | 217 | 162 |
| `*-unit.spec.ts` files | 163 | 133 |
| `test(` call sites | 2136 | 623 |
| Lines of spec code | 40,818 | 17,639 |
| Tests listed by `npx playwright test --list` | 2803 | 1063 |
| Tests in the `npm run test:unit` selection | 1934 | 636 |
| Spec files that read files from disk | 136 | 54 |
| `waitForTimeout` calls in `frontend/e2e` | 77 | 20 |

Before is the base `4d62e888`; after is this branch. "Listed" counts every generated case, so a
loop over three widths counts three times.

Of the spec files that existed at the base, 55 were deleted, 125
were trimmed and 37 were kept whole. 

### What the deleted tests were

- **Source text.** 338 tests read a component, page or library file as a string and
  checked it for a substring or a pattern. They broke on a harmless refactor and passed when the
  behaviour was broken, so they all went, except the static guards listed below.
- **Copy, layout and display.** Wording, class names, colours, spacing, sort order on screen,
  counters, pickers, focus and motion.
- **Variants and duplicates.** Exhaustive loops cut to one to three cases, viewport loops cut where
  the check is not responsive, and the same rule tested at several layers cut to the cheapest test
  that still catches the bug.
- **Browser specs that ran nowhere.** Specs that need a signed-in stack on a laptop and that no
  workflow runs, unless they were the only representative of a journey. Some of them already
  asserted copy the screens no longer show, so they could not have passed.

## Static guards kept, to become one lint rule or script

These read source as text on purpose: each is the only guard of an owner rule, a security or
privacy rule, or the identity of a file shared with the other portal. They stay until each is
turned into an eslint rule or a single script; none of them should grow.

| Spec | Guard, and what it should become |
| --- | --- |
| `account-password-unit.spec.ts` | no copy admits a gap (forgot-password, set-password, ChangePasswordCard, users page): owner rule, fold into one no-gap-admission lint rule; restored from origin/integration/release-fr at this pass release owner request |
| `cookie-session-proxy-unit.spec.ts` | no client code stores, reads or sends the session token: same lint rule as DR (one per portal) |
| `coverage-unit.spec.ts` | the coverage view never reaches a mapping library or a tile server: folded on 2026-12-24 into a no-restricted-syntax rule over components/map/coverage and shapeGeometry.ts in frontend/eslint.config.mjs (its <select> ban is the form-primitives rule); the spec is gone |
| `craft-no-free-text-unit.spec.ts` | no form has a free-text craft input: folded on 2026-12-24 into a no-restricted-syntax rule (name="craftName" / "newCraftName") over app/ and components/ in frontend/eslint.config.mjs |
| `craft-no-free-text-unit.spec.ts` | the shared craft files match the pinned digests both portals carry: cross-portal parity, fold into one parity script |
| `craft-shared-parity-unit.spec.ts` | CraftPicker.kt and CraftCatalogueCache.kt are the same in both apps apart from the package: deleted on 2026-12-24, both files are pinned package-normalised by shared/android-common.sha256 |
| `data-explorer-web-imports-unit.spec.ts` | "a shared file imports only what both portals carry" (source scan of the shared tree's imports against shared/data-explorer-web-imports.json): convert to one script with the sync check later |
| `data-explorer-web-imports-unit.spec.ts` | "the manifest describes the files on disk" and "both portals carry the same data explorer" (hash and peer parity of shared/data-explorer-web.sha256): fold into scripts/sync_data_explorer.py --check later |
| `field-voices-unit.spec.ts` | "the control is on every page a withdrawal is made from" (FieldVoicesPanel admin gate and its mounts, read as source; only guard, no behavioural test mounts the panel): convert to one script later |
| `form-primitives-rule-unit.spec.ts` | "no plain <select>" and "no native date input": folded on 2026-12-24 into no-restricted-syntax in frontend/eslint.config.mjs, as in DR; the spec is gone |
| `oidc-sign-in-unit.spec.ts` | the OIDC callback route sets no-store and no-referrer: same lint as DR (one per portal) |
| `questionnaire-contract-unit.spec.ts` | two tests read lib/questionnaire/api.ts and lib/api.ts as text to prove every contract route and error code has a client call and the build headers are set; better as one contract script |
| `questionnaire-library-unit.spec.ts` | @qf:B32 and @qf:A2 are carried only by tests that read the library page as text (admin-only default switch, workbook upload); replace with a library-stack case and drop them |
| `questionnaire-sessions-list-unit.spec.ts` | @qf:B36 is asserted by reading app/(protected)/questionnaire/page.tsx; replace with a browser check of /questionnaire with v2 on and off, then drop it |
| `questionnaire-web-imports-unit.spec.ts` | the shared-tree import rule; better as one script beside scripts/sync_questionnaire.py |
| `record-parity-fields-unit.spec.ts` | artisanBody sends craftStartDate as textValue(...) \|\| null (an emptied date clears the column): only guard of the clear; replace with a behavioural artisanBody test or a script check |
| `record-parity-fields-unit.spec.ts` | experienceMonths is never written with \|\| null in artisanBody or ArtisanForm, so 0 months is not saved as not stated: only guard; replace with a behavioural artisanBody case for "0" or a script check |
| `scan-parity-unit.spec.ts` | same two byte-equality parity checks as DR; fold into the shared-manifest parity script |
| `transcript-web-imports-unit.spec.ts` | "a shared file imports only what both portals carry" (source scan of the shared tree's imports against shared/transcript-web-imports.json): convert to one script with the sync check later |
| `transcript-web-imports-unit.spec.ts` | "the manifest describes the files on disk" and "both portals carry the same viewer" (hash and peer parity of shared/transcript-web.sha256): fold into scripts/sync_transcript_web.py --check later |

## Left alone in this pass

- **The trace engine.** `trace-bench-unit.spec.ts`, `trace-colour-unit.spec.ts`, `trace-conformance-unit.spec.ts`, `trace-engine-presets-unit.spec.ts`, `trace-engine-unit.spec.ts`, `trace-exports-unit.spec.ts`, `trace-models-bench-unit.spec.ts`, `trace-models-conformance-unit.spec.ts`, `trace-models-delivery-unit.spec.ts`, `trace-models-runtime-unit.spec.ts`, `trace-resources-unit.spec.ts` are listed in `shared/trace-engine.sha256` or pin the
  engine's parity and noise behaviour, and the engine's owners are changing them now. They were not
  touched. `trace-bench-unit.spec.ts` alone takes 262 s of the `Unit specs` step;
  see the plan.
- **Production checks.** `frontend/release-gate/` (signed-in dashboard, search reach) is owner
  mandated and untouched.
- **Design fidelity boards.** The `fidelity-*` specs keep their approved boards and widths.

## Questionnaire feature markers

`backend/tests/test_questionnaire_feature_parity.py` needs each feature in
`shared/questionnaire-features.json` to carry an `@qf:<ID>` marker on a test. The owner relaxed it
during this pass to one tagged test on any client. The web specs of the two portals together still
carry all 112 features, so no feature depends on the Android tests. Where both portals
carried the same marker on a copy of the same shared code, the copy in documentation-portal went.

## Specs that run against a local stack

`Browser specs against a local stack` in `.github/workflows/checks.yml` runs these in the full tier.
It brings up a Postgres service, the API with `scripts/seed_admin.py`'s admin, two artisans sharing
a craft with a stored coordinate, one artisan with none, and a one-question questionnaire workbook,
then builds the web against that API. Before 2026-12-13 no job ran them:

- `back-control` (a dirty record form asks before Back discards it);
- `carry-context` (the privacy test only);
- `cookie-session-smoke`;
- `location-legacy-and-theme` (editing a pre-rule record does not stamp the editor's position on it,
  and a stored coordinate cannot be emptied);
- `location-offline-state` (a required State stays answerable offline).

The first run found rot, fixed in the specs, never in the app:

- the new-artisan form now opens behind the lookup's "Record a new artisan";
- the session lives in a cookie, so carry-context reads artisans through it rather than a stored token.

`location-mandatory` was deleted rather than kept because its remaining test expected a validation
message the form no longer gives. The rule that a new record needs a coordinate now has no web test;
a unit test of the form's save gate should replace it.

## CI time

Measured on the last green `Checks` run before this pass (run 49004234641, 2026-12-12): the `Unit specs` step of
"Web typecheck, lint and unit specs" took 365 s for 1912 tests on one
worker. Matching that log test by test against what is left:

- the tests this pass removed took about 14 s of it;
- the tests that stay take about 351 s, of which the trace engine's specs take
  310 s (262 s in `trace-bench-unit` alone);
- so the unit step goes from about 365 s to about 351 s. The unit tests
  were cheap one by one; the step is the trace bench.

The browser jobs lose far more. Estimated from the share of listed tests that went, against the
"Run the spec" step of the same run:

| Job | Step before | Tests listed before → after | Estimated saving |
| --- | --- | --- | --- |
| Data explorer in a browser | 263 s | 152 → 12 | about 242 s |
| Back to the list in a browser (list-back-nav, page-width, record-edit-refusal) | 142 s | 94 → 39 | about 83 s |
| Transcript viewer in a browser | 73 s | 62 → 8 | about 64 s |
| Questionnaire screens in a browser | 86 s | 61 → 22 | about 55 s |

That is about 7.6 minutes of runner time per `Checks` run. Wall-clock time moves
less, because the jobs run side by side and the longest web job is the unit step, which the trace
bench holds up.

## Other findings

- **Sleeps.** `waitForTimeout` calls fell from 77 to 20; the rest are
  in the fidelity specs (waiting for fonts and motion to settle before a screenshot) and in the
  few signed-in browser specs that remain.
- **A spec that starts its own browser.** `fidelity-build-learned-models.spec.ts` launches its own
  Chromium instead of using the Playwright fixture; it is a fidelity board, so it stays, but it
  should move to the fixture.
- **Slowest unit test.** In `data-explorer-engine-unit.spec.ts`, "a large file that drops resumes
  with a Range request and lands whole" takes about 21 s of the file's 23 s, comparing a 20 MB
  `Uint8Array` with `toEqual` element by element. A byte comparison as strict (`Buffer.compare`)
  would take under a second. Locally it failed twice in three runs with `write UNKNOWN` and passed
  on the third; the base version also passed locally, so this is the test's memory load, not this pass.
- **One worker.** `playwright.config.ts` runs one worker unless `E2E_WORKERS` is set, and the
  `Unit specs` step does not set it. The unit specs share no state, so four workers would cut the
  non-trace part of the step to about a quarter.
- **Most loaded browser specs.** `fidelity-build-web` (18 `page.goto`), `fidelity-build-errors`
  (14), then the questionnaire journey specs. Failing-first proofs are a backend job and are not
  in this pass.

## Coverage given up that rules 1 to 3 might still want

These went because nothing ran them, or because the server enforces the same rule, but they touch
security, privacy or data integrity. The owner decides whether each needs a new test:

- **A new record needs a coordinate.** `location-mandatory` asserted a validation message the form
  no longer gives and went; the rule needs a unit test of the form's save gate.
- **The upload quality gate's refusals.** Only its "never refuses a good photo" tests remain.
- **Trace option names.** The panel's option table was checked against the engine's sanitiser; a
  misspelt option would now pass silently.
- **Record kinds against the handset.** `record-switcher-unit` compared the switcher's kinds with
  Android; it went as wording.
- **Record body fields.** `record-parity-fields-unit` kept two body checks (`craftStartDate` cleared
  to null, `experienceMonths` keeping 0 apart from null); the rest of its source checks went, and
  `web-request-fixtures-unit` drives the bodies against the shared fixtures.

## For the release owner

- `.github/workflows/checks.yml` still names deleted specs: `data-explorer-sort`, `data-explorer-filters` and
  `data-explorer-ticks` in the data explorer job (line 431), and `questionnaire-bottom-actions` and
  `questionnaire-r006-web` in the questionnaire job (line 483). Playwright ignores a named file that
  does not exist when another file in the same command matches, so neither job fails, but the
  names should go.
- Docs that cited a deleted spec by path now name it as removed on 2026-12-13. Prose that describes
  what a deleted spec checked, and the archive docs, still read as before.
- Land both portals' `quality/tests` together: documentation-portal no longer carries the
  `@qf` markers that designer-portal's specs carry, and the shared data explorer, transcript and
  field voices specs are byte-identical across the two.
- The `shared/*.sha256` manifests are generated. If one conflicts on merge, re-run the sync script
  that owns it (`scripts/sync_data_explorer.py`, `sync_transcript_web.py`, `sync_field_voices.py`)
  with `--to` the other portal rather than editing the file.
- Every unit spec that is left, except the trace engine's, passed locally after the last merge.
  The trimmed browser specs were checked by `tsc`, eslint and `playwright test --list` only; their
  first run is CI.
- `docs/REPO_FACTS.md` needs regenerating after the merge.

## Plan, in order

1. Move `trace-bench-unit.spec.ts` out of `npm run test:unit` into its own job or the bench
   workflow (with the trace engine's owners). That is 262 s off the longest web job.
2. Set `E2E_WORKERS=4` on the `Unit specs` step, and replace the 20 MB `toEqual` in
   `data-explorer-engine-unit` with a byte comparison.
3. Turn the static guards above into eslint rules or one script, then delete their specs.
4. Decide the browser specs that no job runs (listed above): give each a CI job or delete it.
5. Fix the workflow lines and other references listed for the release owner.

## Every spec, with its verdict

"Kept under rule" names the numbered reasons above. Files from the first, mechanical pass that
removed only source-text tests say how many went; the second pass's reason follows.

| Spec | Action | Test call sites | Kept under rule | Why |
| --- | --- | --- | --- | --- |
| `access-roster-unit.spec.ts` | trimmed | 14 → 2 | 1 | kept the two sign-in refusal readings that matter (pending recognised by its code; a wrong password never drawn as waiting), consistent with DR access-refusal-unit |
| `account-password-unit.spec.ts` | trimmed | 17 → 10 | 1,3,7 | 1 source-text tests removed; kept link-token removal, the gated 401 and confirm-sign-in headers, change-password rules, row-offer matrix, add-person ceiling and body, access-roster create body, two-step code header, master-admin peer row, the App Link assetlinks contract with Android; restored the no-gap-admission guard the mechanical pass removed; stripped source-text expects from four kept tests |
| `admin-comment-delete.spec.ts` | deleted | 2 → 0 | - | non-CI browser spec (live stack) of where comment Delete and the Danger zone are drawn per role; the delete gates are pinned by content-admin-unit and enforced by the server; consistent with DR ministry-admin-delete |
| `api-error-text-unit.spec.ts` | trimmed | 8 → 3 | 3 | same edit as DR (byte-identical copy): kept the error-envelope contract (top-level message, string and coded detail, per-field map in both shapes) |
| `artisan-card-qr.spec.ts` | kept | 1 → 1 | 1,5 | CI (checks.yml): the card QR renders as an image from both the stored and the standalone server SVG (the image-not-innerHTML path the panel relies on) |
| `artisan-card-unit.spec.ts` | trimmed | 10 → 5 | 1,3 | 1 source-text tests removed; kept the shared-vector contract tests (alphabet and short codes, parse, full payload carries no Aadhaar digits), the Aadhaar mask and QR-as-image, and the sheet request body |
| `artisan-form-contract-unit.spec.ts` | kept | 3 → 3 | 3 | shared artisan form contract; byte-identical with DR (backend test_artisan_form_contract compares it); left untouched |
| `artisan-questionnaire-record-unit.spec.ts` | deleted | 2 → 0 | - | 1 source-text tests removed; session ordering and badge display; designer-portal questionnaire-dr-web carries @qf:B26 and @qf:C6 |
| `back-control.spec.ts` | trimmed | 3 → 1 | 2 | same edit as DR (the files differ only in the sign-in helper) |
| `badges-unit.spec.ts` | kept | 8 → 8 | 1,3 | module-level mutable state (let owners, shared badge store) makes the file all-or-nothing; it carries the account-switch privacy test and the shared badges-contract.json key check |
| `button-row-unit.spec.ts` | deleted | 9 → 0 | - | button-row CSS classes, child counting and rendered widths: layout only |
| `carry-context.spec.ts` | trimmed | 6 → 1 | 1 | same keep as DR (the FR lib binds the stored context to the user id the same way): only the privacy check that no identity number is stored and no other account is served the context |
| `clean-photo-naming-unit.spec.ts` | trimmed | 3 → 1 | 2,7 | the file the cleaned-copy upload sends is a JPEG named through the naming helper (FR's upload test does not check the name); the name-variant tests go |
| `clean-photo-unit.spec.ts` | trimmed | 10 → 2 | 2,3 | 2 source-text tests removed; the cleaned copy's upload and outbox bodies (derivedFromId, derivation) and where a learned model record sits stay; offer gates, labels, list order and source-text import-graph checks go |
| `content-admin-unit.spec.ts` | trimmed | 10 → 3 | 1 | kept the content-admin set, and the questionnaire delete and edit gates (author or content admin); consistent with DR |
| `cookie-session-proxy-rewrite-unit.spec.ts` | trimmed | 4 → 3 | 1 | same verdicts as DR |
| `cookie-session-proxy-unit.spec.ts` | trimmed | 19 → 14 | 1 | same verdicts as DR |
| `cookie-session-smoke.spec.ts` | trimmed | 2 → 1 | 1,5 | byte-identical to DR, same edit copied |
| `coverage-parity-unit.spec.ts` | trimmed | 3 → 2 | 3 | byte-identical copy of the DR edit (cp); kept the shared quantile and fill tables Android also runs; dropped the Android-copy byte check that backend test_shared_map_files::test_the_web_and_android_read_one_parity_fixture already makes |
| `coverage-unit.spec.ts` | trimmed | 11 → 1 | 7 | 1 source-text tests removed; kept only the no-tile-server / no-mapping-library guard (no third-party request from the coverage view); dropped geometry decoding, bin and FY labels, URL state, metric helper and picker option building (bins and fills are covered by coverage-parity-unit) |
| `craft-catalogue-unit.spec.ts` | trimmed | 7 → 3 | 2,3,5 | kept craft search (folding and ranking; a craft must be found to create a record), free-text resolution to exactly one craft, and refusal of a malformed catalogue body |
| `craft-codes-unit.spec.ts` | deleted | 3 → 0 | - | option labels, heading copy and source text; the server gates /craft-codes/unmapped |
| `craft-no-free-text-unit.spec.ts` | trimmed | 9 → 3 | 2,3,7 | 4 source-text tests removed; restored the free-text craft sweep of components/forms; kept the review-edit no-typed-craft check (real reviewEditableFields plus the Android ReviewField field-list read, a cross-client value contract) and the pinned-digest parity; dropped the import allow-list and the sibling byte-compare |
| `craft-shared-parity-unit.spec.ts` | trimmed | 3 → 1 | 3,7 | kept the Android craft picker/cache parity across the two apps (the only cross-portal guard of those Kotlin files) |
| `cross-portal-unit.spec.ts` | trimmed | 4 → 1 | 1 | kept that the consent names every field a lookup sends (privacy), matching the DR consent test |
| `data-explorer-engine-unit.spec.ts` | trimmed | 27 → 18 | 1,2,3 | export integrity of the zip/folder engine: byte-exact archives, BOM, zip64, failed list, Range resume, no half files, streaming, conversion names (only carrier of @qf:X11), cancel, folder resume, memory limit, unique names, the selection request body, one fetch per file, pause/resume (KEEP 2, 3), and cached tables keyed per viewer (KEEP 1) |
| `data-explorer-filters-unit.spec.ts` | trimmed | 13 → 2 | 3 | filter params, facet order and values against the shared contract, and the CSV query the server receives (KEEP 3); copy, layout widths, text-body parsing and picker logic went |
| `data-explorer-filters.spec.ts` | deleted | 13 → 0 | - | filter pickers, empty states, Bengali column widths, pane overlap and saved-view filters at three widths: UI behaviour; the filter params contract and CSV query stay in data-explorer-filters-unit (@qf:X13 still carried there and in data-explorer-redesign-unit) |
| `data-explorer-preview-unit.spec.ts` | trimmed | 24 → 1 | 6 | one regression: transcript counts read as loading, never 0, and a cut list says so (shipped bug, fixed in 0.0.15; its browser twin in data-explorer.spec is deleted); clocks, find, waveform, speakers, shortcuts and formatters went |
| `data-explorer-redesign-unit.spec.ts` | trimmed | 30 → 7 | 2,3,6 | a 200 that is not a workbook is never saved, report/file Range resume (KEEP 2), report options as query params and the extras untick (KEEP 3), the in-flight address regression (KEEP 6), and the only carriers of @qf:X14 and X16 |
| `data-explorer-sort-unit.spec.ts` | trimmed | 8 → 2 | 3 | sort keys, labels, directions and per-route defaults against the shared contract, and the sort param the server receives (default never sent) (KEEP 3); parsing, menu order, remembered choice and the fake's own order went |
| `data-explorer-sort.spec.ts` | deleted | 4 → 0 | - | server sort order, long-name truncation and sort panel placement at three widths: UI ordering and layout; the sort contract stays in data-explorer-sort-unit |
| `data-explorer-ticks.spec.ts` | deleted | 4 → 0 | - | tick-mark shape screenshots (lucide Check, no font glyph) at two widths: visual constants, not KEEP 1-8 |
| `data-explorer-web-contract-unit.spec.ts` | trimmed | 4 → 2 | 3 | the e2e fakes match the shared overview schema and browse sends the server's type tokens (KEEP 3); the checker self-test and count wording went |
| `data-explorer-web-imports-unit.spec.ts` | trimmed | 6 → 4 | 3 | import rule, module list, manifest and peer parity of the byte-identical shared data explorer tree (KEEP 3); file-list and service-worker substring checks went |
| `data-explorer.spec.ts` | trimmed | 83 → 12 | 1,2,5,6 | folder zip with its failed file, single-file failure and retry, transcript zip export, report export happy and failure path, share link made and turned off, search reaching the last record, the typed-search regression, and the only carriers of @qf:X4 X5 X6 X7 X8 X9 X12; layout, theme, keyboard, preview, tables, filters, saved views, pause and navigation tests went |
| `data-go-links-unit.spec.ts` | trimmed | 3 → 2 | 1 | route gating of /data/go and /data (KEEP 1) and the open-redirect guard safeInternalHref (KEEP 1); the 403/404 panel wording went |
| `data-hygiene-unit.spec.ts` | trimmed | 7 → 1 | 2 | kept that an artisan merge starts from the server's default pick for every differing field (the picks are what the merge writes) |
| `data-search-panel-unit.spec.ts` | deleted | 11 → 0 | - | search panel helpers (clock, labels, paging labels, URL state, sort keys) are UI; the search journey incl. paging, Show all and the legacy fallback is covered by CI data-explorer.spec.ts and release-gate search-reach |
| `date-picker-float.spec.ts` | deleted | 13 → 0 | - | non-CI browser spec: calendar popover placement, keyboard, theming and motion |
| `dimension-units-unit.spec.ts` | trimmed | 12 → 7 | 2 | kept the conversion table and the not-a-number loop cut to 3 representative inputs each, the Decimal(10,2) ceiling and the three propagate rules (an emptied box clears its partner so no stale value is saved) |
| `dropdown-option-labels.spec.ts` | deleted | 3 → 0 | - | non-CI browser spec: option label wording |
| `duplicates-form-unit.spec.ts` | trimmed | 9 → 2 | 3 | 2 source-text tests removed; kept duplicateAcknowledged body shape (unique, capped, [] not absent) and telling the 409 hold apart from the identity clash |
| `edge-sign-in-redirect-unit.spec.ts` | trimmed | 5 → 3 | 1 | same verdicts as DR |
| `error-boundaries-unit.spec.ts` | trimmed | 10 → 1 | 1 | judged on its own (it differed from DR only in the error-kind test); same outcome, and the trimmed file is now byte-identical to the DR one |
| `eslint-rules-run-unit.spec.ts` | kept | 1 → 1 | 7 | proves every plugin the lint config loads still reports, so the lint rules that carry the owner's static guards actually run |
| `feature-entry-points.spec.ts` | deleted | 3 → 0 | - | non-CI browser spec of dashboard tiles and nav links: navigation, not a critical journey |
| `fidelity-boards.spec.ts` | kept | 1 → 1 | 8 | renders every approved board in docs/design-fidelity/boards/canvas.json at its own size (owner-mandated design fidelity); one loop, no duplicates |
| `fidelity-build-clean-photo.spec.ts` | kept | 1 → 1 | 8 | design fidelity board screenshots (owner-mandated) |
| `fidelity-build-errors.spec.ts` | kept | 11 → 11 | 8,1,5 | design fidelity board screenshots plus the error-page behaviour (401 ends the session and returns to the record, 503 retry, offline reload); byte-identical to the designer-portal copy |
| `fidelity-build-learned-models.spec.ts` | kept | 2 → 2 | 8 | design fidelity board screenshots (owner-mandated) |
| `fidelity-build-trace.spec.ts` | kept | 1 → 1 | 8 | design fidelity board screenshots (owner-mandated) |
| `fidelity-build-web.spec.ts` | kept | 17 → 17 | 8 | impl captures of the approved data explorer boards at their widths in light and dark; each test writes a distinct board/variant file, none duplicated |
| `fidelity-build.spec.ts` | kept | 1 → 1 | 8 | impl captures for WebAudio, AndroidAudio, AndroidAudioPlayer, WebPreview, AndroidPreview boards; every scene writes a distinct board/variant file |
| `fidelity-interview.spec.ts` | kept | 1 → 1 | 8 | design fidelity board screenshots (owner-mandated) |
| `fidelity-pairs.spec.ts` | kept | 1 → 1 | 8 | pairs every impl capture with its approved board.png for review |
| `field-voices-unit.spec.ts` | trimmed | 5 → 4 | 1,3 | consent withdrawal bases, subject mapping, path and body to the withdrawal route (KEEP 1, 3), and the restored guard that every withdrawal page mounts the admin-gated control (KEEP 1); status line and string length checks went |
| `form-primitives-rule-unit.spec.ts` | trimmed | 6 → 2 | 7 | kept the two banned-control guards, as in DR |
| `google-identity-intent-unit.spec.ts` | deleted | 4 → 0 | - | byte-identical to DR, same reason |
| `google-signin-devices.spec.ts` | kept | 1 → 1 | 5 | the CI-run Google sign-in journey (google-signin-devices.yml) |
| `grid-measurement-proposal-unit.spec.ts` | trimmed | 15 → 3 | 2 | 6 source-text tests removed; nothing is written without acceptance, a half reading writes only its dimension, and the written value is two decimals; status sentences and copy go |
| `island-nav-unit.spec.ts` | trimmed | 30 → 2 | 1 | same two role-visibility tests as DR (the only FR test of isNavItemVisible); the trimmed file is byte-identical to DR |
| `landing-institutions-unit.spec.ts` | deleted | 9 → 0 | - | every test read source as text |
| `learned-model-offer-unit.spec.ts` | trimmed | 8 → 1 | 2 | 1 source-text tests removed; the saved trace provenance must not claim a learned model that did not run; offer gating and labels go, and the pinned digest/size check is trace-models-delivery-unit's |
| `list-all-pages-unit.spec.ts` | trimmed | 3 → 2 | 6 | byte-identical to DR before and after (edited DR, copied over) |
| `list-back-nav.spec.ts` | kept | 3 → 3 | 5,6 | byte-identical to DR before and after (edited DR, copied over); call sites unchanged, 33 generated runs become 8 |
| `list-memory-url-unit.spec.ts` | deleted | 5 → 0 | - | byte-identical to the DR copy; the behaviour is driven end to end by the CI spec list-back-nav |
| `local-media-download-unit.spec.ts` | trimmed | 4 → 1 | 7 | kept the conventional dated name for an unnamed file; the name and mime tables and stamp padding went |
| `location-legacy-and-theme.spec.ts` | trimmed | 3 → 2 | 2 | no shared mutable state in FR; kept the two legacy-record integrity tests, FR copy matches the source |
| `location-mandatory.spec.ts` | deleted | 3 → 0 | - | run by no workflow, and its one remaining test expected a validation message the form no longer gives, so it guarded nothing |
| `location-offline-state.spec.ts` | trimmed | 3 → 2 | 2 | same keep as DR; FR copy assertions match the current source |
| `location-pincode.spec.ts` | deleted | 3 → 0 | - | non-CI browser spec (rule 8): stated-address prefill offers a person accepts on screen; FR copy is current but no workflow runs it |
| `location-two-groups.spec.ts` | deleted | 8 → 0 | - | non-CI browser spec (rule 8): stated-address prefill offers a person accepts on screen; FR copy is current but no workflow runs it |
| `map-coverage.spec.ts` | trimmed | 6 → 1 | 2,3 | kept the administrator alias write (POST body rawState/rawDistrict/stateLgd/districtLgd and the row leaving the list); dropped view switching and caption copy, filters, district panel, gaps counts and four width/theme screenshot variants (page-width covers sideways scroll) |
| `markdown-remote-image-unit.spec.ts` | trimmed | 4 → 2 | 1 | kept that stored text never fetches a remote image (inline or reference style); rendering details went |
| `me-probe-unit.spec.ts` | trimmed | 5 → 2 | 1 | 1 source-text tests removed; byte-identical to DR, same edit copied |
| `media-cdn-host-unit.spec.ts` | trimmed | 5 → 1 | 2 | 2 source-text tests removed; kept reading a CloudFront signature's expiry; a variant and a source-text CSP check went |
| `media-transcribe-choice-unit.spec.ts` | kept | 6 → 6 | 2 | the transcription request each upload and queued upload carries (KEEP 2); F4 and F7 lost their component source checks; only carrier of @qf:F2, F3, F4, F6 and F7 in both portals |
| `media-url-refresh-unit.spec.ts` | trimmed | 34 → 7 | 2 | 5 source-text tests removed; kept expiry detection, the 403 refresh, the loop guard and terminator, the single re-read, the budget stop and the end-to-end expired-url path; the 22 edge variants went |
| `naming-unit.spec.ts` | trimmed | 13 → 8 | 3 | byte-identical copy of the DR edit (cp); kept the shared session-title contract table, every naming-golden table check, and the estimated-time rule (SESSION_DATE/UPLOAD_TIME sources and the timeKnown overload are their own branches, not all in the table); dropped fixture sanity checks, the naming phone display formatter and leaf cases the golden rows cover |
| `nav-responsive-unit.spec.ts` | deleted | 15 → 0 | - | source-text checks of nav layout classes, sheet titles and header markup |
| `nav-responsive.spec.ts` | deleted | 9 → 0 | - | non-CI browser spec: nav layout per viewport |
| `nav-sheet-scroll.spec.ts` | deleted | 4 → 0 | - | non-CI browser spec: nav sheet scrolling and focus |
| `notifications-unit.spec.ts` | trimmed | 6 → 2 | 1,3 | 1 source-text tests removed; kept the four notification routes (shared contract) and safeLink (a notification link never leaves the app); dropped bell label, relative-time wording and list-state helpers |
| `offline-possible-duplicate-unit.spec.ts` | trimmed | 6 → 3 | 2 | 2 source-text tests removed; kept the outbox rewrites: Same person attaches media to the existing artisan, Different person re-sends with every candidate acknowledged, and an old queued body gains the field |
| `oidc-sign-in-unit.spec.ts` | trimmed | 15 → 8 | 1,3 | 1 source-text tests removed; same verdicts as DR (FR has no pw-state test) |
| `outbox-account-bound-unit.spec.ts` | kept | 3 → 2 | 1 | 1 source-text tests removed; byte-identical to DR: the outbox is sent only by the queuing account and the next account sees only its own entries (privacy) |
| `page-width.spec.ts` | kept | 1 → 1 | 6 | byte-identical to DR before and after (edited DR, copied over); 60 generated runs become 30 |
| `pagination-unit.spec.ts` | deleted | 3 → 0 | - | byte-identical to the DR copy; pager copy only |
| `pending-access-count-unit.spec.ts` | deleted | 2 → 0 | - | source text of where the pending-access badge hook reads and is mounted |
| `photo-measure-unit.spec.ts` | trimmed | 39 → 10 | 2,3 | one case each for scale and rectified lengths, the refusals that would otherwise give a wrong number, rounding, unit conversion and the method marker; solver internals and variants go |
| `photo-scale-unit.spec.ts` | trimmed | 13 → 7 | 2 | the scale, its composition into working pixels, the per-photo memory that must not lend one photo's scale to another, and the SVG that carries it stay; label copy and step internals go |
| `primitives-unit.spec.ts` | trimmed | 15 → 4 | 1 | kept the six-digit 2FA code entry (complete-code check, typing, paste) and twoFactorView (only a verified code shows two-step as on); the only FR tests of lib/otp and lib/twoFactor |
| `progress-indicator-unit.spec.ts` | deleted | 4 → 0 | - | byte-identical to the DR copy; progress bar colours and size from source |
| `provider-order.spec.ts` | deleted | 3 → 0 | - | non-CI browser spec of the transcription provider ordering panel: admin settings UI, not a critical journey; the server gates the provider-order write |
| `provider-reauth-unit.spec.ts` | trimmed | 7 → 4 | 1,3 | kept the under-five-minute proof freshness, the OIDC confirmation body, the re-auth callback returning to Settings, and a refused code carrying the proof without extending it; stripped the source-text expects from the last |
| `questionnaire-already-recorded-unit.spec.ts` | trimmed | 5 → 1 | 3 | kept the already-recorded check rendered from the contract's response, the only carrier of @qf:B11; prompt options and wording went |
| `questionnaire-artisan-scope-unit.spec.ts` | trimmed | 36 → 5 | 3 | 1 source-text tests removed; kept the roster request scope (plural workshopIds, never the singular, everybody when unscoped) and the interview set key; picker, probe timing, wording and source-text tests went |
| `questionnaire-bottom-actions.spec.ts` | deleted | 1 → 0 | - | layout check that a primary action clears the bottom bar at several viewports; layout is not in KEEP 1-8 |
| `questionnaire-capture.spec.ts` | deleted | 5 → 0 | - | the legacy capture screen against a live stack, run by no workflow; the v2 capture is covered by questionnaire-fr-web and questionnaire-interview-live |
| `questionnaire-chips-unit.spec.ts` | trimmed | 5 → 1 | 3 | kept the canonical filter query read and written against the shared vectors; chip labels, days and toggles went |
| `questionnaire-contract-unit.spec.ts` | trimmed | 4 → 3 | 3 | kept the contract version, error codes, the client call for every contract route and the @qf:B17 headers; the grid display test went |
| `questionnaire-dark-contrast-unit.spec.ts` | deleted | 3 → 0 | - | 2 source-text tests removed; the only test left checked the contrast checker itself; the check it served was source text and went in the first pass |
| `questionnaire-default-workshop-unit.spec.ts` | trimmed | 7 → 2 | 1 | kept the default pick (@qf:B30 carrier) and the rule that a workshop the user may not record in is never the default; date edge variants went |
| `questionnaire-dictation-unit.spec.ts` | deleted | 12 → 0 | - | 9 source-text tests removed; every test read page and component source as text (exact import lines, call sites); it broke when an unused import was removed, which is what a change detector does |
| `questionnaire-edit-unit.spec.ts` | trimmed | 14 → 2 | 2,3 | 8 source-text tests removed; kept the edit body never restamping the capture time and never sending a null location; the four tests that read the page as text went |
| `questionnaire-fix-tray-unit.spec.ts` | kept | 1 → 1 | 2 | the fix tray acting on this device's queue (@qf:B39 carrier); its source-text lines went |
| `questionnaire-fr-web.spec.ts` | trimmed | 39 → 20 | 1,2,5 | kept one browser test per feature marker the registry needs, the answer lock, consent before Start and the fill-from-recording permission; duplicates, layout at 360 px, redirects and preview/drafting UI went |
| `questionnaire-identical-file-unit.spec.ts` | trimmed | 3 → 1 | 2 | kept the streaming SHA-256 of a picked file, which now carries @qf:B14; the copy test and the source-text test that carried the marker went |
| `questionnaire-inbox-unit.spec.ts` | trimmed | 13 → 4 | 2,3 | 1 source-text tests removed; kept inbox rows from the backend (@qf:B25 carrier), Approve and Return posting to the review route, P8 asking only for answers a take would change, and File it sending the contract's targets; copy, request sharing and source text went |
| `questionnaire-interview-live.spec.ts` | trimmed | 22 → 7 | 2,5 | kept the live journey: create by section, offline Record by reaching the server, multi-file upload with duplicate skip, finish, a take landing after the user leaves, Change sections on a stale version and the outbox headers; UI detail tests went |
| `questionnaire-library-stack.spec.ts` | kept | 12 → 12 | 1,2,3,5 | the forms library against a real stack in CI, and the only carrier of six feature markers |
| `questionnaire-library-unit.spec.ts` | trimmed | 20 → 4 | 1,2 | 5 source-text tests removed; kept per-account offline form copies, offline form writes sent in order with remapped ids, and the only carriers of @qf:B32 and @qf:A2 (source-text, see LINT); tabs, kinds, bundles and copy went, most also covered by questionnaire-library-stack against a real stack |
| `questionnaire-live-fixes-unit.spec.ts` | trimmed | 6 → 2 | 2 | 3 source-text tests removed; kept that only the files that failed are kept for retry; the message copy went |
| `questionnaire-media-unit.spec.ts` | deleted | 3 → 0 | - | every test read source as text |
| `questionnaire-outbox-report-unit.spec.ts` | trimmed | 3 → 1 | 3 | kept the install id that the outbox headers carry; the header wiring was checked as source text and went, as did the admin diagnostics display |
| `questionnaire-prompts-unit.spec.ts` | trimmed | 3 → 1 | 2 | 1 source-text tests removed; kept the prompt dismissals that keep a take (no data lost on Finish); the exact-copy test went |
| `questionnaire-prompts-visual.spec.ts` | deleted | 1 → 0 | - | screenshots of every prompt at 360 px in two themes, run by no workflow: visual only |
| `questionnaire-queue-owner-unit.spec.ts` | kept | 5 → 4 | 1,2 | 1 source-text tests removed; queued sessions stay with the account that queued them |
| `questionnaire-queue-refused-unit.spec.ts` | kept | 3 → 3 | 2 | offline queue refusal and retry semantics |
| `questionnaire-queue-unit.spec.ts` | trimmed | 13 → 11 | 2 | 1 source-text tests removed; the offline queue: order, idempotency, multipart resume, client keys, conflicts and retry; the concurrency-tuning test went |
| `questionnaire-r006-web.spec.ts` | deleted | 3 → 0 | - | byte-identical to the designer-portal copy, which tests the same shared questionnaire code and keeps @qf:E7, E8 and E9 |
| `questionnaire-record-by-sync-unit.spec.ts` | trimmed | 5 → 4 | 2 | kept the offline Record by conflict, retry and duplicate-upload guards; the review totals test went |
| `questionnaire-recorder-unit.spec.ts` | trimmed | 4 → 3 | 2 | kept chunk reassembly and draft recovery; the second-recorder prompt went |
| `questionnaire-release-gaps-unit.spec.ts` | trimmed | 6 → 1 | 2 | 1 source-text tests removed; kept Fill from profile never overwriting a typed answer; pill, date and wording tests went |
| `questionnaire-review-unit.spec.ts` | trimmed | 3 → 1 | 3 | the @qf:B27 copy test goes again: designer-portal's questionnaire-dr-web carries that marker with a browser test |
| `questionnaire-saved-media-unit.spec.ts` | deleted | 23 → 0 | - | 20 source-text tests removed; every test read component source as text |
| `questionnaire-session-place.spec.ts` | trimmed | 3 → 2 | 5 | kept the session create and edit journey with its place and crafts; the picker listing test went |
| `questionnaire-session-redesign-unit.spec.ts` | trimmed | 10 → 3 | 2 | kept duplicate-upload skipping and the offline Record by queue and 409 replay; layout, counters and menu order went |
| `questionnaire-sessions-list-unit.spec.ts` | deleted | 3 → 0 | - | its last test read the questionnaire page as text to carry @qf:B36; designer-portal questionnaire-dr-web carries that marker with a browser test now |
| `questionnaire-start-sheet-unit.spec.ts` | trimmed | 7 → 2 | 3 | the @qf:B2 copy test goes again: designer-portal's questionnaire-dr-web carries that marker |
| `questionnaire-takes-in-place-unit.spec.ts` | trimmed | 9 → 1 | 2 | 3 source-text tests removed; kept the uploaded take keeping its media key until reload; preview and listing UI went |
| `questionnaire-takes-unit.spec.ts` | deleted | 3 → 0 | - | take-row wording, grid glyph words and a source-text check that the client builds no download name; the server names downloads |
| `questionnaire-transcript-status-unit.spec.ts` | trimmed | 5 → 1 | 1 | 1 source-text tests removed; the @qf:B34 display test goes again: designer-portal's questionnaire-dr-v2-stack carries that marker against a real stack |
| `questionnaire-upload-feedback-unit.spec.ts` | trimmed | 9 → 2 | 2,3 | kept section targets written for a whole-session take and the stale-version PATCH; wording, ordering and confirmation UI went |
| `questionnaire-v2-audit-unit.spec.ts` | trimmed | 16 → 7 | 2,3 | 3 source-text tests removed; kept request headers, offline snapshot and outbox reads, Answered by never dropping an artisan, the outbox conflict cases and extension-less uploads; badges, read view, title preview and source-text tests went |
| `questionnaire-v2-backend.spec.ts` | deleted | 1 → 0 | - | needs a live backend and runs in no workflow; questionnaire-v2-stack.spec.ts covers the same shapes against a real stack in CI |
| `questionnaire-v2-stack.spec.ts` | kept | 6 → 6 | 2,3,5 | the questionnaire against a real stack in CI: headers, multipart, participants, concurrent takes, conflicts, offline coverage |
| `questionnaire-web-imports-unit.spec.ts` | kept | 3 → 3 | 3 | import rule of the byte-identical shared questionnaire tree |
| `questionnaire-web-shell-unit.spec.ts` | trimmed | 8 → 1 | 3 | kept the create body carrying Record by; form layout, list rows and menu placement went |
| `questionnaire-workbook-unit.spec.ts` | deleted | 11 → 0 | - | 6 source-text tests removed; every test read the library and workbook pages as text (guards, admin chrome, offered actions, copy); the server decides who may use a workbook |
| `record-client-key-unit.spec.ts` | trimmed | 10 → 8 | 2,3 | 1 source-text tests removed; kept which creates carry a clientKey and the exact path match (prefix, trailing slash, query), unique keys per save that fit the column, the first POST keyed, PATCH and keyless endpoints never keyed, and a supplied key never overruled |
| `record-completeness-focus.spec.ts` | deleted | 1 → 0 | - | focus on a completeness pill click (UI); non-CI browser spec |
| `record-completeness-unit.spec.ts` | trimmed | 10 → 1 | 3 | kept the web evaluator against the shared vectors |
| `record-danger-zone-unit.spec.ts` | trimmed | 5 → 2 | 1 | 1 source-text tests removed; kept who may see the delete card: every content admin and MINISTRY_ADMIN, no other role, nobody signed out |
| `record-edit-diff-unit.spec.ts` | trimmed | 13 → 9 | 1,2 | 2 source-text tests removed; kept the edit diff (only changed and filled fields, clears, exif, create sends all), the edit-level mode, interview and measurement-method diffs and fill-only refresh |
| `record-edit-refusal.spec.ts` | kept | 1 → 1 | 2,5 | CI (checks.yml): the edit-a-record failure path; byte-identical with DR |
| `record-form-dictation-unit.spec.ts` | trimmed | 27 → 6 | 2,3 | 11 source-text tests removed; kept how rich text is stored (prose byte for byte, formatted as JSON round trip, encoded block kinds, prose decoding, the multi-note join and the EXIF append) |
| `record-parity-fields-unit.spec.ts` | trimmed | 16 → 2 | 2,7 | kept only the two payload-builder guards no behavioural test covers (craftStartDate cleared with an explicit null; experienceMonths keeps 0 apart from null), reduced to their recordPayloads.ts/ArtisanForm statements; web-request-fixtures-unit feeds only "5" and "" and a filled craftStartDate |
| `record-photo-measure-scale.spec.ts` | kept | 2 → 2 | 6 | CI (checks.yml): regression for the shipped crash on placing the second scale mark (a42b87ee), by tap and by arrow key; the tap loop's 1280px viewport variant removed (same non-responsive check), call sites unchanged |
| `record-photo-measure-unit.spec.ts` | trimmed | 32 → 9 | 2,3 | 1 source-text tests removed; kept the measured value written to the column (metric sheet, end-to-end 12 in, mm reference into inches, rounding to Decimal(10,2)) and the measurementMethods body (travels, dropped on type-over or clear, unknown column never sent, absent when nothing accepted) |
| `record-pickers-unit.spec.ts` | trimmed | 29 → 7 | 2 | kept which artisan links a craft change drops (core single and multi cases, an off-page or unfiled artisan keeps its link, ticking drops nobody) and that a narrower answer never drops the edited record's option |
| `record-switcher-unit.spec.ts` | deleted | 33 → 0 | - | 3 source-text tests removed; the record switcher's labels, routes, notices, debounce, handset copy parity and source text (navigation UI; ids are server cuids so the encoding test guards nothing real) |
| `record-view-unit.spec.ts` | trimmed | 35 → 5 | 1 | 8 source-text tests removed; kept canUpdateRecord per tier (signed out, craft/workshop Professor and up, other records any sign-in, media never) and Aadhaar/Pehchan never printed |
| `recording-consent-unit.spec.ts` | deleted | 3 → 0 | - | what was left after its wording and source-text checks went was one copy assertion; the consent rule itself is asserted by questionnaire-transcript-status-unit |
| `remote-record-unit.spec.ts` | trimmed | 7 → 1 | 1 | 2 source-text tests removed; kept safeOpenUrl (javascript:, data: and relative URLs never become a link) |
| `report-schedules-unit.spec.ts` | deleted | 9 → 0 | - | schedule labels, picker options, relative-time and size wording, an add-button cap the server enforces, and a path builder: copy and UI (byte-identical to the DR copy, deleted in both) |
| `report-share-unit.spec.ts` | trimmed | 14 → 1 | 1 | the filters a public share link is made with reach the create body, so the link never shows more than was chosen (KEEP 1); formatters, chart scales, expiry and Hindi copy and the opened-list paging went; make and turn off stay proved by the data-explorer.spec live-link test |
| `requestable-workshops-unit.spec.ts` | trimmed | 7 → 2 | 3 | the requestable-workshops envelope decodes and every page is walked by nextOffset so the oldest workshop can be requested (same decision as the DR copy) |
| `review-feedback-loop-unit.spec.ts` | trimmed | 21 → 3 | 2,3 | 6 source-text tests removed; kept the review decision written (a fixable reason sends back, others reject), the decision request body and the review-queue query string; dropped labels, client validation, receipts, census captions, completion cycle and source-text wiring checks |
| `review-media-cascade-unit.spec.ts` | deleted | 5 → 0 | - | 2 source-text tests removed; receipt and label wording |
| `save-url-scheme-unit.spec.ts` | kept | 2 → 2 | 1 | javascript:, data: and vbscript: media URLs never reach a clicked anchor while https and blob still download; a small security table, kept whole |
| `scan-dispatch-unit.spec.ts` | trimmed | 4 → 1 | 1,3 | byte-identical copy of the DR edit (cp); kept the shared scan-dispatch table (fixture also read by Android; asserts secrets and Aadhaar digits never echo); dropped three single cases of classification and the offline outcome |
| `scan-parity-unit.spec.ts` | kept | 2 → 2 | 3 | byte-identical to DR; cross-client and cross-portal parity of the scan dispatch files |
| `scan-session-join-unit.spec.ts` | trimmed | 5 → 2 | 2,3 | 1 source-text tests removed; kept POST /sessions/join with the normalised code (only carrier of @qf:B4) and the QR join-by-key that never creates a session; dropped refusal wording and the no-camera UI/source-text check |
| `scan-session-join.spec.ts` | trimmed | 2 → 1 | 5 | kept the typed-code join through the /scan page on the live stack (default spec of e2e-live.yml); dropped the no-camera UI fallback |
| `search-peer-capability-unit.spec.ts` | trimmed | 2 → 1 | 3 | same edit as DR (byte-identical copy): kept the server availability flag contract |
| `searchable-select.spec.ts` | deleted | 8 → 0 | - | non-CI browser spec of the dropdown control (focus, filtering, layout, screenshots): UI behaviour |
| `shared-list-unit.spec.ts` | trimmed | 6 → 2 | 1,2 | kept that user B never receives user A's cached or in-flight workshop list, and that any successful write forgets the shared list |
| `shared-strings-unit.spec.ts` | trimmed | 4 → 1 | 3 | only carrier of @qf:B37 (backend/tests/test_questionnaire_feature_parity.py needs every feature id as a marker); kept that test alone |
| `sharing-multiselect.spec.ts` | deleted | 7 → 0 | - | non-CI browser spec of the multi-person share picker |
| `signed-out-routes-unit.spec.ts` | trimmed | 4 → 1 | 1 | 1 source-text tests removed; byte-identical to DR, same edit copied |
| `spoken-language-unit.spec.ts` | trimmed | 6 → 1 | 3 | kept that an upload carries the chosen language in its metadata, only for audio or video; picker order and wording went |
| `spoken-language.spec.ts` | deleted | 6 → 0 | - | browser spec run only by the old release-0.0.4 targeted workflow; transcript language display and picker UI; the upload metadata stays in spoken-language-unit |
| `standard-values-parity-unit.spec.ts` | trimmed | 6 → 5 | 2,3 | byte-identical copy of the DR edit (cp); kept the shared phone, list, material and language-name vectors, and both dropdown readers that keep a stored value on edit (language legacy value first; tradition retired code read as its successor, else ToolForm would save it blank); dropped the byte-equality check backend test_the_web_copy_is_the_same_bytes already makes |
| `straight-tick-unit.spec.ts` | deleted | 2 → 0 | - | curved-tick icon ban (source scan) and coverage cell tick: icon/visual rule, not a security or naming guard |
| `task-authority-unit.spec.ts` | trimmed | 22 → 2 | 1,2 | kept the override gate over every tier (ADMIN and MASTER_ADMIN only) and that a withdrawn task offers no move (the server lets an admin write any status) |
| `task-pending-records-unit.spec.ts` | deleted | 4 → 0 | - | 1 source-text tests removed; request batching of the pending-record counts on task cards (one request per tick, chunks, legacy fallback): display performance; the chunk test never pins the server's 50 limit, so it cannot catch the contract bug |
| `task-progress-unit.spec.ts` | trimmed | 45 → 1 | 2 | 6 source-text tests removed; kept the rule that no offered move submits work for somebody or cancels a task (the server lets an admin write any status) |
| `tool-artisan-surfaces-unit.spec.ts` | trimmed | 6 → 1 | 2 | 2 source-text tests removed; kept that the tool edit form keeps every linked artisan on offer (else a save drops the link) |
| `tool-scope-parity-unit.spec.ts` | trimmed | 3 → 1 | 3 | kept the shared tool-scope vectors loop (web leg of the web/backend/Android contract) |
| `trace-compare-unit.spec.ts` | deleted | 61 → 0 | - | comparison view zoom/pan, resampling, status sentences and copy; UI not in KEEP 1-8 |
| `trace-export-formats-unit.spec.ts` | trimmed | 26 → 2 | 2 | the geometry and styles fed to the PDF/EPS/DXF writers stay; the writers' own output is trace-exports-unit's ('every PDF, EPS and DXF export is well formed'), and the format table and copy go |
| `trace-frame-geometry-unit.spec.ts` | deleted | 18 → 0 | - | 4 source-text tests removed; crop-box drag geometry, presets and source-text import-graph checks; UI not in KEEP 1-8 (imageEdit's clamp and crop stay in trace-frame-sharpen-unit) |
| `trace-frame-panel.spec.ts` | deleted | 8 → 0 | - | browser harness no workflow runs (not in any CI list); frame-tool UI is not a critical journey |
| `trace-frame-sharpen-unit.spec.ts` | trimmed | 15 → 11 | 4 | tests of frontend/lib/trace/imageEdit.ts, a file in shared/trace-engine.sha256 that no engine-pass spec exercises; left for the trace engine owners, only the FramePanel source read, the edit-sentence copy and the bound constants go |
| `trace-options-unit.spec.ts` | trimmed | 47 → 4 | 1,2 | 1 source-text tests removed; the attached/downloaded SVG's path data, document, provenance escaping and the no-identifying-data rule stay; the parameter table, preset notices, readout and file-name variants go |
| `trace-stages-unit.spec.ts` | deleted | 16 → 0 | - | progress bar weights and sentence; UI not in KEEP 1-8 (the stage list is pinned by trace-conformance-unit) |
| `transcript-contract-unit.spec.ts` | trimmed | 15 → 9 | 1,3 | transcript view shape, copy/export vectors, status enum with permission-gated actions, link sanitiser, golden file names and the English contract (KEEP 1, 3); wording, formatters and karaoke went |
| `transcript-insights-unit.spec.ts` | deleted | 13 → 0 | - | 4 source-text tests removed; batching, polling and dialog details; @qf:H1 stays on the DR copy, so one web carrier remains |
| `transcript-preview-unit.spec.ts` | trimmed | 7 → 1 | 3 | the shared transcript contract's preview vectors, parsed from the server's Markdown (KEEP 3); speaker colours, palette, hash and snippet formatting went |
| `transcript-refine-unit.spec.ts` | trimmed | 3 → 1 | 1 | kept who may refine a stored transcript (uploader and content admins only), which carries @qf:R1 |
| `transcript-web-imports-unit.spec.ts` | trimmed | 5 → 4 | 3 | import rule, module list, manifest and peer parity of the byte-identical shared transcript tree (KEEP 3); the file-list check went |
| `transcript-web.spec.ts` | trimmed | 34 → 8 | 1,2,5 | inert hostile Markdown (KEEP 1, now desktop only), read-only reader gets no edit controls (KEEP 1), speaker, turn and English writes with their bodies (KEEP 2, 3), the Markdown download name, and the only carriers of @qf:F1 and F5; copy, clipboard, karaoke, marks, colours, reading mode and the other viewport variants went |
| `two-factor-unit.spec.ts` | trimmed | 5 → 3 | 1 | same verdicts as DR |
| `unified-search-unit.spec.ts` | trimmed | 12 → 3 | 3,5 | 3 source-text tests removed; kept the search type vocabulary read from cross_portal.py, the /search/unified request and its 404 legacy fallback, and the paging/scope query string; dropped result merge order, highlight slicing, routing heuristics, status copy and Android scoring parity (display) |
| `upload-landing-unit.spec.ts` | trimmed | 2 → 1 | 2 | kept that a completion finding no file in storage asks the client to upload again |
| `ux-audit-2026-10-16-unit.spec.ts` | deleted | 17 → 0 | - | 5 source-text tests removed; UX audit checks: asterisks, CSS recipes, dark inks, touch targets, aria-label source text, status labels and list copy; the workshop-running helper only picks a form default |
| `validation-copy-unit.spec.ts` | deleted | 3 → 0 | - | byte-identical to the DR copy; validator messages rewritten into plain copy |
| `web-capture-unit.spec.ts` | trimmed | 25 → 7 | 1,2,3 | 5 source-text tests removed; kept the shared transcript-to-answer vectors and the server's artisan field list (both read as data, KEEP 3), answers and address never written over typed values, retrying exactly the failed files, the Aadhaar lookup, and identity stripped from drafts; ordering, titles, badges, draft-key format and source-text tests went |
| `web-request-fixtures-unit.spec.ts` | kept | 3 → 3 | 3 | generator and pin of shared/web-request-fixtures.json, which the backend request-contract test validates; plus no blank text and no blank derivable name per record type |
| `weekly-digest-unit.spec.ts` | trimmed | 8 → 2 | 1,3 | 2 source-text tests removed; kept the digest routes (shared contract) and the tiles/rows test that nulls off-site links; dropped card copy, the optimistic toggle and the week wording |
| `workshop-window-unit.spec.ts` | trimmed | 13 → 2 | 3,6 | the shipped IST-midnight regression (a workshop opening today is in window at 00:05 IST) and the three window states read from the server's outOfWindow/isOver booleans |
| `write-body-unit.spec.ts` | trimmed | 5 → 4 | 2,3 | same edit as DR (byte-identical copy): kept blank-dropping on create, explicit blanks on update, derivable names never blank |
| `zz-map-scopes.spec.ts` | deleted | 6 → 0 | - | same as DR: non-CI map screenshots; map-coverage runs in CI |
| `zzz-consolidated-shot.spec.ts` | deleted | 2 → 0 | - | questionnaire screenshot sweep that no workflow runs and that is not an approved fidelity board; the boards stay in fidelity-interview and fidelity-build* |

## Second pass, 2026-12-24

A second, brutal pass over `frontend/e2e` under the same numbered rules as above. It went after the
browser specs that cost the most time (width, theme and route fan-outs, phone and desktop copies of one
check), client copies of rules the server enforces, tests that read source as text, copy and display
helpers, exhaustive loops, and specs that repeat designer-portal's byte for byte over a tree both
portals pin (`shared/questionnaire.sha256`, `shared/transcript-web.sha256`); designer-portal keeps the
one copy. The trace engine specs, `data-explorer-engine-unit.spec.ts`,
`cookie-session-proxy-unit.spec.ts` and every outbox, upload, sync, queue, merge, delete, abandon and
release-gate spec were left alone. Every `@qf:` feature still has a web carrier in one of the two
portals (112 of 112).

| | Spec files | `test(` cases |
| --- | --- | --- |
| Before (base of this pass) | 162 | 596 |
| After | 148 | 494 |

14 specs went whole and 40 were trimmed; 54 more were read and kept as they are.

| Spec | Verdict | Tests | Rule | Reason |
| --- | --- | --- | --- | --- |
| `content-admin-unit.spec.ts` | deleted | 3 → 0 | - | per-tier client mirror of CONTENT_ADMIN_ROLES and the questionnaire delete/edit gates; the server rules are held by test_content_admin_parity.py::test_the_server_set_is_the_three_admin_tiers_and_is_admin_is_not_widened, ::test_the_author_or_an_admin_deletes_and_restores_the_form_and_nobody_else, ::test_the_author_or_an_admin_edits_the_form_and_another_manager_is_refused, ::test_a_form_with_no_recorded_author_is_edited_by_a_content_admin_alone (lever 2, 1); first-pass admin-comment-delete row cites it |
| `coverage-unit.spec.ts` | deleted | 1 → 0 | 7 | same fold; its <select> check is the form-primitives rule, which covers the coverage files too |
| `craft-shared-parity-unit.spec.ts` | deleted | 1 → 0 | - | duplicate guard: CraftPicker.kt and CraftCatalogueCache.kt are both pinned (package-normalised) by shared/android-common.sha256, checked by the Shared-file manifests job (lever 3); listed in FR docs/quality/tests.md Static guards table, which needs its row dropped |
| `eslint-rules-run-unit.spec.ts` | deleted | 1 → 0 | - | lints a probe file to prove ESLint's own rules fire: framework behaviour; the failure it watched for (eslint-config-next dropping its ESLint 10 shim) crashes every lint loudly, as docs/CI.md says, and CI.md no longer names the spec |
| `form-primitives-rule-unit.spec.ts` | deleted | 2 → 0 | 7 | same fold into frontend/eslint.config.mjs |
| `questionnaire-release-gaps-unit.spec.ts` | deleted | 1 → 0 | - | byte-identical to designer-portal's copy (kept, @qf:Q3 still carried there) and every file it imports is pinned by shared/questionnaire.sha256 |
| `questionnaire-session-redesign-unit.spec.ts` | deleted | 3 → 0 | - | byte-identical to designer-portal's copy (kept, @qf:Q1 @qf:Q4) over components/questionnaire and lib/questionnaire, pinned by shared/questionnaire.sha256 (ApiError from lib/api only builds the 409 it replays) |
| `questionnaire-takes-in-place-unit.spec.ts` | deleted | 1 → 0 | - | byte-identical to designer-portal's copy (kept) over lib/questionnaire/takeInPlace, pinned by shared/questionnaire.sha256 |
| `questionnaire-web-shell-unit.spec.ts` | deleted | 1 → 0 | - | byte-identical to designer-portal's copy (kept, @qf:Q1) over components/questionnaire/SessionStartSheet, pinned by shared/questionnaire.sha256 |
| `record-danger-zone-unit.spec.ts` | deleted | 2 → 0 | - | same as DR: a one-line alias of isContentAdmin gating the delete card; deletes refused server-side by test_permission_matrix.py::test_no_role_below_the_content_admins_deletes, role set by test_content_admin_parity.py::test_the_server_set_is_the_three_admin_tiers_and_is_admin_is_not_widened |
| `report-share-unit.spec.ts` | deleted | 1 → 0 | - | same file, synced from designer-portal |
| `search-peer-capability-unit.spec.ts` | deleted | 1 → 0 | - | same as DR: a display decision gating the Both portals toggle, not security/data/contract |
| `spoken-language-unit.spec.ts` | deleted | 1 → 0 | - | duplicate of designer-portal's spoken-language-unit.spec.ts (byte-identical); lib/transcript/uploadChoice.ts, its only production import, is pinned by shared/transcript-web.sha256 (lever 3) |
| `task-progress-unit.spec.ts` | deleted | 1 → 0 | - | its one test (no offered move is SUBMITTED or CANCELLED) restates the return type: overrideTargets returns TaskOverrideTarget[], Extract<TaskStatus, OPEN\|IN_PROGRESS\|DONE> in components/tasks/types.ts, so tsc refuses either value (framework/type behaviour); who may approve or cancel is tested in backend test_task_review.py |
| `account-password-unit.spec.ts` | trimmed | 10 → 7 | 1,3,7 | kept link-token removal from the address (1), the gated-401 and confirm-sign-in headers (1,3), the add-person body plus existing-account header (3; carries a creatableRoles mirror and created-sentence copy it cannot shed), the access-roster create body (3), the two-step header (1,3), the assetlinks/App Link check (3; its fingerprint also checked live by monitor.yml after deploy) and the no-gap-admission source guard left for the lead (static guard restored at the release owner's request, 7); dropped the change-password rules (copy sentences, a bcrypt-72 constant held by test_auth_library_swap.py::test_bcrypt_refuses_more_than_72_bytes_and_the_count_is_in_bytes), the row-offer matrix with sign-in-summary copy (test_account_passwords.py::test_the_temporary_password_door_is_closed_to_your_own_account) and the master-admin peer row (test_account_security_review.py::test_a_master_admin_cannot_reset_another_master_admin; lever 2, 4) |
| `artisan-card-unit.spec.ts` | trimmed | 5 → 4 | 1,3 | lib/artisanCard.ts is byte-identical to DR's but not in any shared manifest, so FR keeps its own copy: kept the shared-vector contract tests (alphabet and short codes, parse, full payload with no 12-digit run; 3) and the Aadhaar last-four mask with the QR drawn as an image (1); dropped the sheetRequestBody test (a branchless object literal, lever 4) |
| `back-control.spec.ts` | trimmed | 1 → 1 | 2 | listed 2 -> 1: same cut as DR (New artisan only) |
| `badges-unit.spec.ts` | trimmed | 8 → 2 | 1,3 | same edit as DR (lib/badges.ts differs between the portals and is not pinned, so FR keeps its own copy): kept the account-switch privacy test (1) and the shared/badges-contract.json key check (3); dropped de-duplication, fresh-path, poll stop/restart, absent-on-500, unread patch and preferences fallback (lever 4) |
| `craft-no-free-text-unit.spec.ts` | trimmed | 3 → 2 | 3,7 | same fold (the lint now covers all of app/ and components/, wider than the old components/forms sweep); the review-edit and shared-digest tests stay |
| `data-explorer.spec.ts` | trimmed | 12 → 10 | 1,2,5,6 | shared copy synced from DR by scripts/sync_data_explorer.py |
| `data-go-links-unit.spec.ts` | trimmed | 2 → 1 | 1 | same file, synced |
| `dimension-units-unit.spec.ts` | trimmed | 7 → 7 | 2 | components/forms/dimensionUnits.ts differs between the portals and is not pinned, so FR keeps its own copy with the same trim as DR: kept the conversion table, the not-a-number cases, the column ceiling and the three propagate rules; cut the writes-nothing loop from 5 to 3 entries (dropped abc and 1e3, which the not-a-number describe already refuses; lever 1) |
| `fidelity-build-errors.spec.ts` | trimmed | 11 → 4 | 1,5,8 | same edit as DR (identical file) |
| `island-nav-unit.spec.ts` | trimmed | 2 → 1 | 1 | byte-identical to DR before and after (not pinned by a manifest; same edit copied): the volunteer gets no Admin group; the admin-view-off presentation test went |
| `list-all-pages-unit.spec.ts` | trimmed | 2 → 1 | 6 | byte-identical to DR before and after (not pinned; same edit copied): every row reaches the picker; the repeated-page loop guard went |
| `list-back-nav.spec.ts` | trimmed | 3 → 3 | 5,6 | same edit as DR (identical file): listed 8 -> 3 |
| `markdown-remote-image-unit.spec.ts` | trimmed | 2 → 1 | 1 | byte-identical to DR before and after (not pinned; same edit copied): no remote image fetched from stored text; the http variant went |
| `media-url-refresh-unit.spec.ts` | trimmed | 7 → 3 | 2 | byte-identical to DR before and after (not pinned; same edit copied): S3 expiry, the budget stop and the expired-url path stay; refreshVerdict internals and the repeated one-re-read test went; the same-url guard is unpinned, the budget stop bounds the loop |
| `notifications-unit.spec.ts` | trimmed | 2 → 1 | 1 | judged on its own (differs from DR in the sample path): safeLink stays; the hand-typed route constants went (FR test_notifications_api.py::test_the_list_is_the_callers_own_newest_first_with_the_unread_count covers the routes) |
| `page-width.spec.ts` | trimmed | 1 → 1 | 6 | same edit as DR (identical file): listed 30 (27 run) -> 5 |
| `photo-measure-unit.spec.ts` | trimmed | 10 → 6 | 2,3 | same code as DR (differs only in import path and two titles; not pinned): the same four tests went, the same six stay |
| `photo-scale-unit.spec.ts` | trimmed | 7 → 7 | 2 | judged on its own (different code from DR): all 7 tests stay (scale, working-pixel composition, rectification, per-photo scale memory, SVG with and without a scale); the no-scale refusal loop cut from 7 inputs to 3 boundaries (zero pixels, zero mm, NaN; lever 1) |
| `primitives-unit.spec.ts` | trimmed | 4 → 1 | 1 | kept twoFactorView (a pending enrolment never shows two-step as on, so nobody believes an unverified setup protects them); dropped the six-digit constant and isCompleteCode table, box-by-box typing and paste extraction: input mechanics whose failure blocks the code entry loudly, and the server verifies every code |
| `provider-reauth-unit.spec.ts` | trimmed | 4 → 2 | 1,3 | kept the re-auth callback returning to Settings in the fragment (never the sign-in page) and the carried proof (a refused code sends the server's stand-in token and never extends the proof's age); dropped the freshness timer, a client mirror of test_auth_limitations.py::test_a_provider_sign_in_that_is_stale_or_not_this_account_is_refused, and the OIDC proof fields, which are loginBody again (oidc-sign-in-unit 'the sign-in body carries the raw nonce and the verifier') |
| `questionnaire-artisan-scope-unit.spec.ts` | trimmed | 5 → 4 | 3 | "does not send the singular workshopId beside it" went: the PLURAL-scope test's toEqual on the whole params object already refuses a workshopId key |
| `questionnaire-fr-web.spec.ts` | trimmed | 20 → 2 | 3,5 | kept the two tests of what is FR's own (the start sheet's create body and the coverage read carrying workshopId through FR's questionnaire portal adapter); 18 went as duplicates of designer-portal's questionnaire-dr-web over the shared questionnaire components (pinned by shared/questionnaire.sha256): 11 byte-identical tests, the take-transcript test (a subset of DR's, which also holds the structure-read race), the read-view grid and answer-lock tests (identical but for marker order and the role), and the C9, E1-E6, E4, B24, C8 and B6/A17/B9 variants whose features DR's spec, DR's questionnaire-dr-web-unit or questionnaire-dr-v2-stack carry; the autodraft-hidden test went as in DR |
| `questionnaire-session-place.spec.ts` | trimmed | 2 → 1, then 7 | 2 | workflow-named: kept the session edit saving its place and location (PATCH body); closing an edit asks before it throws away what was typed; an address typed in an edit without coordinates is there when the edit is opened again; a state that does not fit the workshop is named and only a press changes it; the workshop's town goes with its address, a typed one stays, also in an edit; whatever a person wrote of an address stays when another workshop is chosen, and a point the device measured stays beside the workshop's address; the new-session place-and-crafts test went as a byte-identical duplicate of designer-portal's copy over the shared questionnaire components; the remaining test is also identical to DR's, so the file can go whole once its checks.yml line goes |
| `record-client-key-unit.spec.ts` | trimmed | 8 → 5 | 2,3 | kept the keyed-endpoint table (losing one would let a retried create write a duplicate row), every keyed create keyed with its own key per save, PATCH never keyed, unkeyed endpoints (incl. the POST under /workshops) never keyed through saveOrQueue, and a supplied key never overruled; dropped the exact-match helper boundaries (the prefix regression is caught by the saveOrQueue /workshops/unmapped/map case), the 200-mint randomUUID uniqueness/length check (library behaviour), and the single /tools POST already covered by the per-endpoint test; unkeyed-endpoint row list cut from 5 to 2 |
| `record-edit-diff-unit.spec.ts` | trimmed | 9 → 7 | 1,2 | same trims as DR (recordDiff.ts identical, not pinned by a manifest): kept the edit, clear, exif, create, interview and measurement-method diffs; dropped fillsOnly/viewOnly and keepFilledFields (server: test_record_edit_access.py::test_a_contributor_changing_a_filled_field_is_still_refused_in_plain_words, ::test_view_access_to_the_workshop_refuses_even_a_blank_fill) |
| `record-form-dictation-unit.spec.ts` | trimmed | 6 → 6 | 2,3 | same trim as DR (storedRichText.ts isPlainProse is the same; not pinned): block-kind table cut from 6 rows to align, table, image; the six storage tests stay |
| `record-photo-measure-scale.spec.ts` | trimmed | 2 → 1 | 2 | kept the keyboard placement that pins the exact scale (100 mm over the marks' distance); the two-tap test went: it placed the same two marks by pointer and only asserted a positive scale (the maths is photo-measure-unit and photo-scale-unit) |
| `record-photo-measure-unit.spec.ts` | trimmed | 9 → 6 | 2,3 | same trims as DR (copies stay byte-identical; recordMeasure.ts/photoMeasure.ts differ and are not pinned): kept 12 in, mm into inches, Decimal(10,2) rounding, marker travels, typed-over drops, no key when nothing accepted; dropped the pitch constants and the two refusals FR test_measurement_provenance.py also holds (::test_a_method_naming_a_column_that_is_not_a_documented_dimension_is_refused_by_name, ::test_a_method_for_a_dimension_this_request_is_not_sending_is_refused) |
| `record-pickers-unit.spec.ts` | trimmed | 7 → 5 | 2 | kept which artisan links a craft change drops (single and multi: the other craft's artisan is unlinked, an artisan off the loaded page keeps the link) and that a narrower answer never drops the edited record's option; dropped the unfiled-artisan case (a null craftId can never be in removedCraftIds, so it cannot fail) and ticking with nothing removed (the same empty-removal branch) |
| `record-view-unit.spec.ts` | trimmed | 6 → 2 | 1,3 | kept Aadhaar/Pehchan never printed and the shared/rich-text-vectors.json plain-text loop; dropped the four canUpdateRecord tier tests, a mirror of the PATCH gates in test_permission_matrix.py::test_a_researcher_cannot_create_or_update_a_craft_or_workshop and ::test_a_professor_creates_and_updates_but_may_not_delete |
| `requestable-workshops-unit.spec.ts` | trimmed | 2 → 1 | 2 | same trim as DR (requestableWorkshops.ts identical, not pinned): kept the page walk, dropped the envelope decode it already exercises |
| `review-feedback-loop-unit.spec.ts` | trimmed | 3 → 2 | 2,3 | kept the review decision request body (trimmed notes or null, reason code only when picked) and the review queue query, whose unfiltered default asks for exactly ?page=1&pageSize=20 (the same default-request standard as DR roster-filters); dropped refusalOutcome and the button labels: the server derives NEEDS_REVISION vs REJECTED from the reason (test_review_feedback_loop.py::test_a_fixable_reason_sends_the_record_back_instead_of_rejecting_it, ::test_a_final_reason_rejects_and_other_needs_words) and labels are copy |
| `save-url-scheme-unit.spec.ts` | trimmed | 2 → 2 | 1 | kept the media-URL scheme guard at its boundaries: a mixed-case, space-led javascript: URL and a data: HTML URL never reach a clicked anchor, and an https signed URL still downloads (so the guard is not vacuous); cut the generated cases from 6 to 3 by dropping the plain javascript: and vbscript: rows (same allowlist branch) and the blob: row (a broken blob download fails loudly) (exhaustive variants); the two test( templates stay |
| `signed-out-routes-unit.spec.ts` | trimmed | 1 → 1 | 1 | same trim as DR (session.ts identical, not pinned; copies stay byte-identical): route loops cut to the five boundary entries |
| `task-authority-unit.spec.ts` | trimmed | 2 → 1 | 1,2 | kept that a cancelled task offers no override move (the server lets an admin write any status, so the board is the only guard); dropped the isAdmin loop over every tier (levers 1 and 2): the server refuses non-admins in test_task_authority.py::test_a_non_admin_cannot_create_a_task_at_all_so_the_lifted_ban_reaches_nobody_below_admin and ::test_a_bystander_cannot_mark_somebody_elses_task_done |
| `transcript-web.spec.ts` | trimmed | 8 → 6 | 1,2,3 | shared copy synced from DR by scripts/sync_transcript_web.py |
| `web-request-fixtures-unit.spec.ts` | trimmed | 3 → 1 | 3 | kept the generator and pin of shared/web-request-fixtures.json (backend test_request_dto_contract.py validates it; RECORDS, wireBody and fixtures() untouched, so the fixture content is unchanged); dropped the per-record loop of no-blank-text-on-create and no-blank-derivable-name tests (2 per record type): every fixture body is built through writeBody in wireBody, so they restate write-body-unit once per record type over bodies the pin already freezes (levers 1 and 2) |
| `weekly-digest-unit.spec.ts` | trimmed | 2 → 1 | 1 | kept the tiles/rows test, which carries visibleLines nulling an off-site link; dropped the route-constant test: literals compared with literals, no shared file read, a wrong path is a loud 404, and the server routes are tested in backend test_notifications_api.py::test_an_account_that_gets_no_summary_cannot_switch_it and ::test_a_summary_is_read_by_its_owner_only (lever 4, trivial constants); lib/weeklyDigest.ts differs from DR's |
| `workshop-window-unit.spec.ts` | trimmed | 2 → 1 | 6 | kept the shipped IST-midnight regression (a workshop opening today is in window at 00:05 IST, no notice); dropped the three-states test: it maps the server's outOfWindow/isOver booleans to which notice WorkshopSelect draws (submission is gated by the server's canSubmit, not this state), and the server computes those booleans in backend test_workshop_window.py (levers 2 and 4, display) |
| `write-body-unit.spec.ts` | trimmed | 4 → 4 | 2,3 | same edit as DR (copies stay byte-identical; lib/writeBody.ts is identical but not pinned by a shared manifest, so FR keeps its own copy): method loop cut to POST/PATCH, PUT shares PATCH's branch (lever 1) |

### Guards that are now lint rules

`frontend/eslint.config.mjs` now holds the same three rules as designer-portal's. CI's lint step
(`npm run lint`) lints the whole frontend, and each rule was seen to fail on a planted violation
before its spec went (the craft-name selector was matched against its probe through esquery, the
engine `no-restricted-syntax` runs):

- a JSX `<select>` outside `components/ui/calendar.tsx`, and `type="date"`, under `app/` and
  `components/` (was `form-primitives-rule-unit.spec.ts`);
- any string, template or import naming maplibre, maptiler, mapbox, leaflet, googleapis or
  tile.openstreetmap in `components/map/coverage` and `components/map/shapeGeometry.ts` (was
  `coverage-unit.spec.ts`);
- a `name="craftName"` or `name="newCraftName"` attribute under `app/` and `components/` (was the
  first test of `craft-no-free-text-unit.spec.ts`, which swept only `components/forms`).

The other guards in the table above stay as specs; each checks an ordering, a cross-file fact or a
digest that a lint selector cannot express cheaply. `record-parity-fields-unit.spec.ts` was put back
after a deletion: it is the only check that an emptied craft start date is sent as null and that 0
months stays 0.

### Files outside the specs

- The data-explorer and transcript-web trees were synced from designer-portal (`report-share-unit`
  went in both, and the sync script no longer lists it); both manifests were rewritten by the sync
  scripts.
- `docs/CI.md` no longer names `eslint-rules-run-unit.spec.ts`; `docs/COVERAGE_MAP.md`,
  `docs/data-explorer/REPORT_PACK_AI_HINDI.md` and the frontend skill name the lint rules or nothing.

### Speed fixes in the same pass

- `trace-bench-unit.spec.ts` runs on request (and in `trace-bench.yml` when the engine changes): its
  bench tests skip unless `TRACE_BENCH` is set or
  `TRACE_BENCH_OUT` names an output, which `update_baseline.py` and the private corpus run both do.
  The conformance, parity and preset specs still run on every pull request. This was item 1 of the
  plan above.
- `data-explorer-engine-unit.spec.ts` compares the resumed 20 MB download with `Buffer.compare`
  instead of `toEqual`, which walked it element by element (item 2 of the plan).
- On Checks run 51562491415 (79494242) the `Unit specs` step took 38 s, against 269 s on the
  baseline run 51523080222.

### Coverage given up

- No web spec pins `isContentAdmin` or the delete card any more; the server's
  `test_permission_matrix.py` and `test_content_admin_parity.py` remain.
