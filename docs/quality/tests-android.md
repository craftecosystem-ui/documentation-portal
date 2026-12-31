# Android tests: the 2026-12-13 prune

On 2026-12-12 the owner decided the tests should be cut hard, to those that are absolutely required. This file records what that did to the Android tests of documentation-portal: unit, Robolectric, instrumented and the trace engine modules.

A test stays only if its failure would mean a user-visible bug, lost data or a security or privacy hole that no other remaining test would catch. The kept categories, numbered as in the reasons below:

- **K1** security, auth, roles, privacy, two-step sign-in, Aadhaar (flags off by default, never at rest in clear).
- **K2** data integrity: the offline queue and outbox, idempotency, drafts and journals, uploads, media keys, exports.
- **K3** client and server contracts: request and response shapes, and the `shared/` contract and vector files both clients read.
- **K4** the trace engine: one conformance set plus parity with the web engine, and nothing that repeats their expectations.
- **K5** critical journeys: one happy path and the key failure path each.
- **K6** a regression that shipped, where nothing else covers it.
- **K7** the owner's static rules (naming). `scripts/tools/strip_comments.py --check` already enforces no comments in CI.
- **K8** design-fidelity board screenshots for approved boards, without duplicate shots.

Everything else went: assertions on source text (a test that reads a `.kt`, `.xml`, `.ts`, `.tsx` or `.py` file as a string and checks substrings), copy and wording, colours, layout and type scale, framework behaviour, trivial mappings, exhaustive variants, mock-only tests, dead code, device probes that only log numbers, and duplicates.

## Counts

`@Test` annotations, counted anywhere on a line, in the base commit and after this branch.

| Area | Files before | Tests before | Files after | Tests after |
|---|---:|---:|---:|---:|
| app JVM unit (src/test) | 255 | 1907 | 185 | 548 |
| app instrumented (src/androidTest) | 78 | 414 | 43 | 158 |
| trace engine modules (core-*) | 60 | 815 | 22 | 55 |
| **all Android tests** | 393 | 3136 | 250 | 761 |

143 files were deleted and 194 trimmed. Every change removes lines, except `RecordSwitcherTest`'s web parity check, which now reads the web list where the web moved it; no kept expectation was changed.

## Source-text tests

Before the prune, 69 Android test files here read repository source (`.kt`, `.xml`, `.ts`, `.tsx`, `.py`) as text: 47 that read Kotlin, XML or web files directly and 22 more through `ui/RepoSources.kt` (`repoSource`, `repoFile`) or backend files. Almost all were change detectors and went.

These guards still read source text and stay, because each is the only guard of a security, privacy or data-integrity rule or a cross-portal parity pin. Each is a candidate for a lint or detekt rule later; none was converted here.

- `ui/ArtisanLookupTest.kt`: a stored Aadhaar number is never blanked on edit, read from `MainActivity.kt` (Aadhaar, data loss).
- `ui/InheritedPlaceTest.kt`: `LocationFields.kt` writes no `statedFrom`, as the web does not (contract parity).
- `explorer/ExplorerClientGuardsTest.kt`: other apps cannot bind the audio session, and media and bundle links ask first (security).
- `explorer/ExplorerNotificationIntentsTest.kt`: explicit, immutable pending intents and a non-exported file-action activity (security).
- `questionnaire/data/ConsentQueueOwnerTest.kt`: `flushConsents` holds another account's consents (privacy).
- `questionnaire/data/OutboxAadhaarAtRestTest.kt`: the outbox is excluded from every backup (Aadhaar at rest).
- `explorer/SharedExplorerTreeTest.kt` and `transcript/SharedTranscriptTreeTest.kt`: the shared-tree manifests and the copy in designer-portal.
- `data/StandardValuesParityTest.kt` and `transcript/SpokenLanguagesTest.kt`: the Kotlin lists equal the server's and the web's files.
- `ui/RecordSwitcherTest.kt`: the record kinds and their order equal the web's `RECORD_KINDS`, read from `frontend/lib/recordEditHref.ts`.

The owner's banned-API rules keep one guard each, cut to the ban itself; together they are the first candidates for a single lint rule:

- `ui/FormPrimitivesRuleTest.kt`: no bare Material `Switch`, no ON/OFF wording for a setting, every date field is the `CalendarField`.
- `ui/StaticControlsSourceTest.kt`: no animated Material radio button or switch outside `FieldRadioButton` and `FieldSwitch`.
- `ui/StaticCheckboxSourceTest.kt`: no animated Material checkbox outside `FieldCheckbox`.
- `ui/ProgressIndicatorSourceTest.kt`: no direct Material progress indicator outside `FieldProgress`.

`ui/RepoSources.kt` stays for `ArtisanLookupTest`, `InheritedPlaceTest`, `QuestionnaireFormWiringTest` and `RecordDictationParityTest`; `ui/QuestionnaireFormWiring.kt` went with the last test that used it.

## How the change was kept safe without an Android SDK

- Every edit but the `RecordSwitcherTest` path change is a deletion. A string-aware brace check passes on every remaining test file, no removed import or declaration is still referenced, and no annotation is left without its declaration.
- No deleted file defined a helper that a remaining test uses. `data/TestTokenStore.kt`, `forms/FakeServer.kt`, both `QFeature` annotations, `FakeExplorerApi`, `FakeSessionTransport`, `explorer/portal/DesignSearch.kt`, `explorer/portal/DesignTheme.kt` and the androidTest shot boards stay.
- Every module still has tests, so no Gradle test task runs on helper-only sources.
- No test class named by a workflow was deleted. Trimmed workflow-named classes keep at least one test: `DataMessageActivityTest`, `TopBarScanDeviceTest`, `ExplorerRealRetrofitTest`, `MaskedFieldsUiTest`, `RefusalSentenceTest`, `ToolSaveBodyTest`, `SpokenLanguagesTest`, `FilterSheetSwipeUiTest`, `HomeFabClearanceUiTest`, `SessionPlaceFieldUiTest`. `ConformanceTest` and `ParityTest` are kept whole. The shot classes `design-fidelity.yml` reads (`CleanPhotoShotsTest`, `LearnedModelsShotsTest`, `TraceExportScaleShotsTest`, `InterviewShotsTest`, `TakesInPlaceShotsTest`, `UploadFeedbackShotsTest`) are whole.

## Shared trees and manifests

The explorer, questionnaire, recording and transcript trees (unit and instrumented) and the five `core-*` modules are the same code in both portals. They were pruned once in designer-portal and copied here by its `scripts/explorer_android.py`, `scripts/questionnaire_android.py`, `scripts/transcript_android.py` and `scripts/sync_trace_engine.py`, which rewrote `shared/android-explorer.sha256`, `shared/android-questionnaire.sha256`, `shared/android-transcript.sha256` and `shared/trace-engine.sha256` in both repositories. Their reasons below are the same as in designer-portal's `docs/quality/tests-android.md`.

## Files that listed tests

- `android/scripts/recording-device-tests.sh` no longer runs the deleted `RecordingKillDeviceTest`; `docs/questionnaire/ANDROID.md` says so and points at `RecoveryScannerTest`, which covers a take cut short by a kill on the JVM.
- `docs/CI.md`, `shared/questionnaire-form-contract.json` and an assertion message in `backend/tests/test_questionnaire_form_contract.py` no longer present the deleted `WalkthroughStepsTest` as live.
- `android/scripts/stack-proof.sh` still runs `ToolSaveStackDeviceTest`, which stays whole: `android-emulator.yml`'s stack job saves tools from the device against both real backends through it.
- Narrative docs still name some deleted tests as history and were left as written: `ANDROID_BACKGROUND_DOWNLOADS.md`, `COVERAGE_MAP.md`, `QA_AUDIT.md`, `RELEASING.md`, `UX_AUDIT_2026-10-16.md`, `TRACE_ENGINE.md` (hashed by the trace engine sync) and `.claude/skills/field-repo-frontend/SKILL.md`.
- No workflow names a deleted test class.

## What now has no Android test

Deleted on purpose because the rules do not keep them, listed so nobody assumes otherwise:

- Copy, labels, colours and type scale across the app, and dark and large-font duplicates of light board shots.
- `CleartextApiBaseTest`: `publish-android.yml` still greps the release APK for an `http://` API base, but only at tag time.
- `TopSearchReturnUiTest` (Back returns to search results) and `AudioPlayerRecordingUiTest` (the player loads a new recording).
- The automatic page-corner guess in `core-imaging`, the engine's TIFF and BMP encoders and its project codec (not offered by either app), `Batch` and `runPreview` (no caller).

## App JVM unit tests

Paths are under `android/app/src/test/java/com/fieldrepository/app/`.

### Deleted (70)

- `CleartextApiBaseTest.kt` (3): Early copy of publish-android.yml's APK grep for http API bases, which stays the guard; reads the workflow text
- `data/LearnedModelsTest.kt` (10): Offer/step/label UI logic, a source-text mount check, and provenance for learned denoise, which is switched off. Model digest safety stays in ImageModelsTest.
- `data/MediaCdnHostTest.kt` (2): CloudFront test duplicates DR MediaCdnHostTest over the synced explorer ExplorerPaths; the pin check reads network_security_config.xml as text.
- `data/OutboxRevisionTest.kt` (2): A revision counter and a banner wake; held-entry persistence is covered by the queue and duplicate tests.
- `data/OutboxSyncPolicyTest.kt` (1): Four-case WorkManager policy mapping with no data path of its own.
- `data/ServerReachabilityTest.kt` (4): Counter rules already exercised through the public interceptor path in GatewayRetryTest; the last test is copy.
- `data/UserMessageTest.kt` (6): Message-wording tests; server sentence passthrough is already in RefusalSentenceTest.
- `explorer/ExplorerFileRowGroupsTest.kt` (4): Groups file tiles into rows by pane width; layout only
- `explorer/ExplorerLinkServeTest.kt` (9): Link pending/consumed lifecycle, failure wording, media-type guess and Retrofit identity; UI plumbing and framework behaviour
- `explorer/ExplorerNavTest.kt` (5): Link view/tab parsing, pane width, video frame fit and resumed tab; UI only
- `explorer/ExplorerPartialToneTest.kt` (1): Job status tone and colour mapping
- `explorer/ExplorerPeaksLoadTest.kt` (3): Waveform load fallback and cancellation rethrow; internal UI helper
- `explorer/ExplorerPreflightTest.kt` (7): Download estimate sheet, speed blending and player clock text; UI arithmetic and copy
- `explorer/ExplorerProgressTest.kt` (11): Speed, time-left and progress wording, recent-file list, notification text; the workbook sniff is covered by ExplorerEngineTest's report-error test
- `explorer/ExplorerReportDefaultsTest.kt` (2): Report extras tick defaults and the extras parameter; option plumbing, not the export path
- `explorer/ExplorerTranscriptRowsTest.kt` (5): Transcript status mapping and count labels
- `explorer/ExplorerViewingTest.kt` (8): Key-value text layout, table column widths, sheet chips and pane widths
- `explorer/ReportFiltersTest.kt` (3): Report filter chips, status labels and the empty-filter warning wording
- `explorer/StraightTickSourceTest.kt` (3): Greps sources for tick glyphs and icon names
- `legacyrecording/HeldRecorderTest.kt` (2): Reads MainActivity.kt as text; created-id update covered by data/LegacyQuestionnaireSaveTest
- `questionnaire/data/ListPagingTest.kt` (5): In-memory list page merging for the screens; UI state, not data
- `questionnaire/data/OutboxRevisionTest.kt` (2): Revision counter for screen refresh and a waiting count for the banner; UI plumbing
- `questionnaire/data/RecordingSortTest.kt` (2): Recordings sort parameter and order; sort cosmetics
- `questionnaire/SharedQuestionnaireTreeTest.kt` (4): Shared copy equality and templates are copy; enums and the tree manifest are enforced in CI by scripts/sync_questionnaire.py --check
- `questionnaire/ui/ArtisanRecordParityTest.kt` (1): Artisan timeline row wording against the design example
- `questionnaire/ui/ConflictAndCountsTest.kt` (5): Save pill tone, conflict row routing, review summary wording and status pill counts
- `questionnaire/ui/CoverageDotTest.kt` (5): Coverage dot tap targets, chooser label and preview fallback
- `questionnaire/ui/CoverageLoadTest.kt` (3): Coverage screen load state, error text and cancellation propagation
- `questionnaire/ui/QuestionnairePromptsTest.kt` (8): Prompt titles, bodies, buttons and coverage lines; one source scan for dismiss buttons
- `questionnaire/ui/ReleaseGapsTest.kt` (4): Names line, question count, day wording, status pill counts and review summary
- `questionnaire/ui/ScreenMemoryTest.kt` (3): Screen state memory on back navigation
- `questionnaire/ui/SectionFocusTest.kt` (3): Section focus key handling on the read view
- `questionnaire/ui/SessionCraftsScopeTest.kt` (3): Craft list merging and picker scope are UI; the session edit patch is covered by SessionV2FeaturesTest
- `questionnaire/ui/SessionOriginTest.kt` (2): Back navigation origin tracking
- `questionnaire/ui/SessionPlacePinTest.kt` (4): Place words and pin text are UI; the session edit patch is covered by SessionV2FeaturesTest
- `questionnaire/ui/SessionPlaceTest.kt` (2): Place wording and a source scan for PlaceFromDevice callers
- `questionnaire/ui/SessionScreenModelsTest.kt` (8): Section tiles, progress tallies, review lists, save pill and recorder labels
- `questionnaire/ui/SessionsListRulesTest.kt` (4): Session list row text, status pills, open-today and continue target
- `questionnaire/ui/TakesInPlaceTest.kt` (11): In-place take list titles, ordering, open keys and preview entries
- `ui/ActionRowTest.kt` (5): button-pair width maths on a 360dp phone; layout constants
- `ui/ArtisanFirstPickerTest.kt` (3): option label copy plus MainActivity.kt substring checks
- `ui/CraftPickerSourceTest.kt` (3): MainActivity.kt/SearchScreen.kt substring checks for craft pickers
- `ui/InterviewEditSectionsTest.kt` (5): parses MainActivity.kt with kotlinWithoutComments/balancedFrom; UI wiring, not K1
- `ui/IslandBottomNavTest.kt` (22): bottom-bar slot split, label sizes and widths; layout constants
- `ui/KeepShootingCameraTest.kt` (5): camera-loop UI flow, a copy sentence and MainActivity.kt substring counts
- `ui/LazyPagesSourceTest.kt` (4): MainActivity.kt lazy-list structure checks
- `ui/MapZoomTest.kt` (8): pinch/zoom gesture maths; not K1-K5 (docs/COVERAGE_MAP.md names it)
- `ui/NextStepsTest.kt` (7): next-step panel choices/labels and MainActivity.kt substring count
- `ui/PlaceSearchMessageTest.kt` (8): place-search status sentences
- `ui/PlacesStateFilterTest.kt` (2): state list/filter of map points; no branching worth a test
- `ui/PlayerRenderersTest.kt` (2): reflects ExoPlayer DefaultRenderersFactory flags; library configuration
- `ui/ProcessStepsFasterTest.kt` (6): MainActivity.kt/FieldRepositoryApi.kt substrings; remaining asserts are trivial encoding and photo ordering
- `ui/QuestionnaireFormWiring.kt` (0): Helper (kotlinWithoutComments, balancedFrom) left with no users once the source-text tests that called it were deleted
- `ui/QuestionnaireInboxAndAnswerTest.kt` (4): answerForIds in AnswerRulesTest, withAnswered in RecordingRulesTest; inbox rows and missing-file line are copy
- `ui/QuickJumpKeyboardTest.kt` (2): DataBrowserScreen.kt/DataUnifiedSearch.kt keyboard/focus substrings
- `ui/SearchRecordRoutingTest.kt` (4): MainActivity.kt mapper substrings and wire-string constants
- `ui/SmokeFixesFollowUpTest.kt` (6): banner clearance layout, upload-button copy and MainActivity.kt/ui substrings
- `ui/SmokeFixesTest.kt` (16): banner reserve dp, contrast, copy, admin-view pref and MainActivity.kt substrings
- `ui/trace/TraceEnginePresetsTest.kt` (16): style/subject registers, idempotence and identity duplicate protected core-pipeline PresetsGoldenTest; rest is copy
- `ui/trace/TracePageStraightenTest.kt` (8): app-level page detect/straighten image geometry and readout copy; not K1-K3 or a K5 journey
- `ui/trace/TraceSurfaceTest.kt` (48): stage/progress sentences, crop box maths, difference plates, export-plan and card copy; UI only
- `ui/TranscriptStatusTest.kt` (5): paused/no-retry line duplicates ReadViewRulesTest; rest copy plus a source-scan test (B34 still on QuestionnaireRoutesTest, ReadViewRulesTest)
- `ui/TypeScaleGuardTest.kt` (3): type-scale source scan (docs/design-fidelity notes and UX_AUDIT name it)
- `ui/UserMessageSourceTest.kt` (1): source scan for raw throwable messages; a UI wording rule
- `ui/UserSignInStatusTest.kt` (6): sign-in status label wording and date formatting
- `ui/WalkthroughDecksTest.kt` (8): walkthrough deck registry and content; not a K journey
- `ui/WalkthroughFacetsTest.kt` (13): walkthrough card text facets and length limits
- `ui/WalkthroughHeroNoteTest.kt` (2): WalkthroughJourney.kt substring checks
- `ui/WalkthroughStepsTest.kt` (16): parses frontend steps.ts for copy parity; step text limits (named in docs/CI.md and form-contract prose only)
- `ui/WalkthroughSurfaceTest.kt` (15): MainActivity.kt/Walkthrough*.kt substring and wiring checks

### Trimmed (156)

- `data/AadhaarAtRestTest.kt` (8 to 7, K1): Went: sealPayload round trip, already proven through the queue-file test. Kept: number never at rest in queue/draft files, withheld and retype paths.
- `data/AppNotificationsTest.kt` (14 to 3, K2): Kept: offline read-mark replay, in-flight race, server id ceiling. Went: source-text, copy, formatter, alert/link UI variants.
- `data/ArtisanCardCodeTest.kt` (6 to 4, K3): Kept: shared artisan-card-vectors parity and pending-card swap in queued bodies. Went: copy, and register match already covered by ArtisanCardResolveTest.
- `data/ArtisanCardResolveTest.kt` (7 to 5, K2): Kept: offline register, pending, server answers, outbox swap, refusal hold. Went: bad-check variant and a UI waiting hint.
- `data/BackendContractTest.kt` (10 to 4, K2): Kept: version headers, closed multipart, UPLOAD_MISSING re-upload and 404 map. Went: AppVersionCodeTest dup, presign body (contract fixtures), UI, source-text.
- `data/CleanPhotoOutboxTest.kt` (2 to 1, K2): Old-queue decode duplicates OfflineQueueFileTest. Kept: a queued cleaned copy round-trips and carries its original to the complete body.
- `data/CleanPhotoTest.kt` (12 to 4, K3): Kept: derivation wire names, offline queue target, keep-offline rule, naming. Went: engine/framework, outbox dup, DTO defaults, labels and UI.
- `data/CoverageMathTest.kt` (5 to 2, K3): Kept: coverage-parity.json fixture tests (same file as the web e2e fixture). Went: labels, clustering UI; query covered by CoverageSummaryTest.
- `data/CoverageSummaryTest.kt` (5 to 3, K3): Kept: server answer decode and the request path/params through Retrofit. Went: empty-state and district fold display variants.
- `data/CraftCatalogueTest.kt` (9 to 5, K3): Kept: web search parity, exact-match resolve, offline cache, 304, fixture byte parity. Went: fixture counts, search variants, constants.
- `data/CrossPortalHandsetTest.kt` (7 to 3, K1): Kept: consent names every field the lookup shares, accepted answer text, wire decode. Went: copy, DTO default, source-text of .tsx.
- `data/DraftStoreTest.kt` (9 to 7, K2): Kept: value round trip, per-account isolation, parent scoping, delete, damage, sweep refs, path escape. Went: encode refusals, newest-offered UX.
- `data/EveryRecordReachableTest.kt` (4 to 3, K6): Internal myRecordsWalk helper already exercised by the my-records test. Kept: pickers walk to the last record, sharing asks only for mine.
- `data/ExportScaleTest.kt` (10 to 3, K2): Kept: export scale follows decode and crop, rectification voids it, reduced-copy measure. Went: label copy, input variants, internal step helpers.
- `data/ImageModelsTest.kt` (12 to 5, K1): Kept: digest pinning, path traversal refusal, listing decode/verdict, verified-only promote. Went: constants, device-tier UX, resume and sha helper.
- `data/LegacyOutboxDrainTest.kt` (4 to 1, K2): Drain order duplicates SyncPassResilienceTest; decode duplicates OfflineQueueFileTest. Kept: refused/other entries never hold the v2 queue.
- `data/LegacyQuestionnaireSaveTest.kt` (3 to 2, K2): Went: source-text of MainActivity. Kept: re-save updates instead of re-creating; a retry sends only failed clips.
- `data/MeasurementMarkersTest.kt` (21 to 6, K2): Kept: marked, typed-over unmarked, vision verbatim, unknown column refused, outbox survival, unmarked replay. Went: variants, constants, trivial wire.
- `data/NamingTest.kt` (13 to 12, K7): NamingTest is the owner's naming guard; only the phone display formatter (not naming) went. Since then the formatter and one more came back: a capture's working name never becomes its name. All golden and contract naming tests kept.
- `data/OfflineQueueFileTest.kt` (9 to 8, K2): Old-entry decode duplicates the pre-2026-10-16 queue test. Kept: round trips, damage set aside, atomic write, sequences, owner filter.
- `data/OfflineReadCacheTest.kt` (6 to 4, K1): Kept: offline reads served, auth and downloads never cached, sign-out clears, never-cached secret paths. Went: trivial and framework.
- `data/StoredQuestionnaireTest.kt` (4, K3): The questionnaire read through the real client with the store of answers in between: a session made or finished and a recording sent after the last reading stand in the lists without a net, a changed session opens as it now is, and what the server no longer has does not come back.
- `data/OidcSignInTest.kt` (9 to 5, K1): Kept: https-only redirect, endpoints, nonce digest, state randomness, login body. Went: config gating, copy, manifest/gradle source-text.
- `data/OutboxFixTest.kt` (10 to 4, K2): Kept: 422 loc and clash field parsing, typed write-back, only unsent bodies fixable. Went: UI ordering, nested variant, decode dups, copy.
- `data/OutboxPossibleDuplicateTest.kt` (6 to 4, K2): Kept: hold read by code, same-person attach, different-person resend, ack wire shape. Went: sheet ordering UI and tray copy.
- `data/OutboxReplayBytesTest.kt` (7 to 3, K2): Parametrised variants cut to 3 representatives: artisan (location), product (decimals), questionnaire interview (nested answers).
- `data/PasswordChangeRequiredTest.kt` (15 to 6, K1): Kept: interceptor check and session verdicts (gate, expired, refused, keep) plus session-ended rules. Went: predicate dups, copy, counters.
- `data/PhotoMeasureTest.kt` (42 to 8, K2): Kept: scale and rectified lengths, collinear/crossing/NaN refusals, rounding into a column, browser tie rounding, units. Went: internal maths, variants.
- `data/PickerLookupBenchmarkTest.kt` (2 to 1, K3): Went: a timing benchmark that prints numbers. Kept: the typed search term, page and craftIds reach the server.
- `data/PlaceSearchBiasTest.kt` (6 to 1, K3): Exhaustive input variants. Kept the one test that proves a bad centre leaves no proximity parameter in the MapTiler URL.
- `data/PlaceSearchParityTest.kt` (8 to 2, K3): Kept: request URL and parsed-hit parity with the web fixture. Went: constant, copy, camera and map-script UI, config gate.
- `data/PreviewCacheTest.kt` (8 to 3, K1): Kept: per-account isolation, sign-out clears, late write after sign-out dropped. Went: cache eviction mechanics and a constant.
- `data/ProviderReauthTest.kt` (6 to 4, K1): Kept: proof freshness under the server's 5 minutes and the Google/OIDC/stand-in request bodies. Went: trivial mapping and copy.
- `data/QuestionnaireArtisanOfferTest.kt` (15 to 2, K6): Kept: the picker walks every page in order, scoped on every request. Went: budget variants, constants, out-of-workshop notice UI and copy.
- `data/QuestionnaireMergeTest.kt` (8 to 3, K2): Kept: merge route order (reversed deletes the wrong sitting), artisan-set 409 holder, merge conflict questions. Went: variants and duplicate.
- `data/QuestionnaireScopeTest.kt` (10 to 3, K3): Variants cut to 3: scope on the interviews request, no scope sends no parameter, sibling lookup by artisan only.
- `data/RecordCompletenessTest.kt` (11 to 3, K3): Kept: shared vectors, bundled asset equals shared file, API block decode. Went: copy, variants, cache and UI helpers, Retrofit query wiring.
- `data/RecordEditAccessTest.kt` (6 to 2, K1): Kept: fill-empty access locks filled fields; only refusals keep the form open. Went: refusal copy and trivial DTO defaults.
- `data/RecordEditDiffTest.kt` (10 to 8, K2): Went: link-set variant (covered by the reflow test's array case) and a lock test duplicated in RecordEditAccessTest. Kept the patch-body diff tests.
- `data/RecordingConsentCopyTest.kt` (3 to 1, K1): Kept: a recorded refusal turns recording consent off. Went: status-line copy.
- `data/RefusalSentenceTest.kt` (13 to 4, K3): Workflow-named; 4 kept: old and new 422 shapes, string/object detail with code, outbox refusal reason and fields. Went: copy variants and duplicates.
- `data/RequestGateTest.kt` (5 to 3, K2): Kept: submission re-check bypasses the cache, a write refetches the record, backoff resumes when online. Went: request-budget perf checks.
- `data/ScanDispatchTest.kt` (4 to 3, K1): Went: a constant. Kept: fixture dispatch (no secret or Aadhaar echoed), fixture byte parity with the web, a failed lookup is offline not a crash.
- `data/StagedObjectsTest.kt` (4 to 3, K2): Went: source-text regex over MainActivity and FieldRepository. Kept: delete at most once, kept upload handed back, discarded never returned.
- `data/StandardValuesParityTest.kt` (5 to 3, K3): Kept: lists equal backend standard_values.json, shared phone and list vectors. Went: dropdown labels and edit-field formatting.
- `data/ToolArtisansHeadFirstTest.kt` (4 to 1, K2): Kept: the assigned list keeps the head artisan, so an edit never drops it. Went: labels (shared vectors cover names) and chip order UI.
- `data/ToolSaveBodyTest.kt` (10 to 3, K6): Workflow-named; kept the 0.0.2 blank-craftName 422 regression for tool body, tool wire and product. Went: variants of the same rule.
- `data/ToolScopeParityTest.kt` (3 to 1, K3): Kept: shared/tool-scope-vectors.json parity. Went: label copy and source-text of MainActivity.
- `data/TranscriptInsightBatcherTest.kt` (5 to 2, K3): Kept: batched answers map to the right cards; ids are split at the server's 50 ceiling. Went: panel visibility UI.
- `data/TranscriptInsightEditingTest.kt` (7 to 3, K2): Kept: patch body with version, discardEdits always sent, confirm before discarding edits. Went: form limits, copy, UI gates (server enforces).
- `data/TranscriptInsightsDtoTest.kt` (4 to 1, K3): Kept: the full server answer decodes, unknown fields ignored. Went: defaults, visibility UI, hide-on-error UI.
- `data/TranscriptRefineWireTest.kt` (3 to 1, K3): Request body and route covered by RequestContractFixturesTest. Kept: the refined and unavailable answers decode.
- `data/TwoFactorTest.kt` (7 to 4, K1): Kept: code kind, QR parse, otpauth open guard, challenge vs session decode. Went: QR failure variants, share copy, .py source-text.
- `data/UnifiedSearchParsingTest.kt` (4 to 3, K5): Went: an edge case. Kept: search answer decode and order, local vs remote open, remote record decode.
- `data/UploadTranscribeOutboxTest.kt` (4 to 1, K2): Source-text checks went; kept the transcribe choice surviving the outbox
- `data/WeeklyDigestPreferenceTest.kt` (5 to 1, K3): Kept: the server answer decodes. Went: switch UI, copy, toggle revert, body (contract fixtures) plus source-text.
- `data/WorkshopMappingCountsTest.kt` (4 to 1, K3): Kept: the current server payload decodes into its totals. Went: count fallbacks, copy, old-server compat (portals deploy together).
- `explorer/ExplorerAudioRestartTest.kt` (4 to 1, K6): Shipped fix (audio service revived after process death, 0.0.15): kept the stop-on-empty-restart check; dropped the constant, variants and source-text check
- `explorer/ExplorerEngineTest.kt` (17 to 11, K2): Kept zip completeness, byte resume, conversion fallbacks, disk-space refusal, cancel cleanup and report saves; dropped variants, a heap probe and trivia
- `explorer/ExplorerFiltersTest.kt` (16 to 4, K3): Kept query parameter names, the data-explorer contract check, saved-view/web-link parity and the filtered manifest URL; dropped chips, labels and UI state
- `explorer/ExplorerLinksTest.kt` (6 to 1, K1): Kept the rejection of foreign hosts, plain http and other pages; dropped link field parsing
- `explorer/ExplorerOverviewReviewTest.kt` (3 to 1, K3): Kept the backend overview response decode; dropped review wording and the legacy count shape
- `explorer/ExplorerPartsTest.kt` (13 to 5, K1): Kept sign-out wipe, per-user cache, filename traversal strip, unique zip names and report decode; dropped formatting and helpers the engine covers
- `explorer/ExplorerResumeTest.kt` (9 to 5, K2): Kept pause/resume, stale-file refetch, zip validity, zip64 and torn checkpoint; dropped the duplicate bundle resume and the per-job file log
- `explorer/ExplorerRowMetaTest.kt` (6 to 1, K3): Kept the tree entry decode with nullable counts; dropped row wording
- `explorer/ExplorerSortTest.kt` (13 to 1, K3): Kept the tree and transcript-list response decode; dropped sort parsing, labels, memory keys and reload cosmetics
- `explorer/ExplorerStateTest.kt` (25 to 1, K5): Kept folder paging to the last page (browse journey); dropped navigation, back stack, cache display, selection and locate UI state
- `explorer/ExplorerTablesStateTest.kt` (11 to 1, K5): Kept table paging to the last row; dropped debounce, memory, retry and sheet-picking UI state
- `forms/FormsLibraryTest.kt` (10 to 9, K1): Kept role gates, bodies, form resolution, per-account cache; dropped kind labels/grouping, last fr-android A8 carrier, per rule change
- `legacyrecording/LegacyTakeTest.kt` (12 to 9, K2): Kept take finalise, no-overwrite and mic-lock behaviour; mock-only pause test and two source-text tests went
- `ManifestStreamTest.kt` (9 to 3, K2): Kept ndjson detection, streaming decode and one bad line not losing the download; header parsing and local Json config tests went
- `questionnaire/data/AppVersionCodeTest.kt` (2 to 1, K3): Kept the versionCode header the server gates on; dropped the update banner comparison
- `questionnaire/data/ClientClockTest.kt` (2 to 1, K2): Kept the server clock offset and capture-time source sent with every take; dropped the sub-second and bad-header edge cases
- `questionnaire/data/ConsentQueueOwnerTest.kt` (3 to 2, K1): Kept the cross-account hold and its sole wiring check in flushConsents; dropped the reflection check on a field name
- `questionnaire/data/ConsentQueueRulesTest.kt` (3 to 2, K2): Kept which failures keep a queued consent and which drop it; dropped the join-code message rule
- `questionnaire/data/CoverageCacheTest.kt` (7 to 2, K3): Kept offline coverage equal to the server response and delta sync surviving restart; dropped repeat-prompt rule variants
- `questionnaire/data/GuestRespondentTest.kt` (4 to 3, K2): Kept offline guest sessions landing with server ids, step order and the wait for an unlanded form; dropped the id helper test
- `questionnaire/data/OutboxFixTrayTest.kt` (6 to 4, K2): Kept refused take resend/discard, keep-mine conflict, v2-off 404 wait, refused step not re-sent until Send again; dropped two overlapping tray variants
- `questionnaire/data/OutboxKeepsOpenSessionTest.kt` (5 to 3, K2): Kept open-session queueing to Finish, missing-unit recovery and one bad unit not stopping the pass; dropped cleanup and progress
- `questionnaire/data/OutboxOrderTest.kt` (10 to 7, K2): Kept ordered replay, failure isolation, multipart resume, finish last, account isolation, both Record-by conflict paths; dropped tuning and overlaps
- `questionnaire/data/OutboxReportTest.kt` (4 to 1, K3): Kept the end-to-end outbox headers on every request; dropped the counting and header-map unit tests it covers
- `questionnaire/data/QrJoinTest.kt` (4 to 2, K3): Kept the join payload shape and two phones resolving to one session; dropped the ZXing round trip and code normalising
- `questionnaire/data/QuestionnairePagesTest.kt` (3 to 1, K5): Kept walking every page to the last session; dropped loop guard and short-page variants
- `questionnaire/data/RecordByRaceTest.kt` (5 to 2, K2): Kept the two in-flight races that lost a change or a guest; dropped conflict variants covered by OutboxOrderTest
- `questionnaire/data/RecordingFiltersTest.kt` (11 to 2, K3): Three now: a session just made stands in the Sessions list without a net, waiting or sent, and an edited one stands there as edited. Kept the shared-vector canonical query and per-account offline rows; dropped chip wording, chip taps and list UI
- `questionnaire/data/SyncPassResilienceTest.kt` (4 to 2, K2): Kept the stuck legacy entry no longer blocking v2 and P13 never discarding a queued take; dropped queue turn order and audio focus mapping
- `questionnaire/data/TypedAnswersTest.kt` (4 to 2, K2): Kept offline saves not clashing with each other and baseVersion on every save; dropped answer display and the P8 prompt rule
- `questionnaire/data/UploadUrlExpiryTest.kt` (4 to 3, K2): Kept expired-signature re-sign, closed-intent skip and multipart restart; dropped the signing-order detail
- `questionnaire/portal/QuestionnaireOutboxAadhaarTest.kt` (3 to 2, K1): Kept Aadhaar sealed in the queued body and reopened for sending; backup-rules check duplicates questionnaire/data/OutboxAadhaarAtRestTest
- `questionnaire/QuestionnaireStringKeysTest.kt` (4 to 1, K6): Kept a release build showing words for a missing key instead of crashing; dropped source scans for string keys and copy
- `questionnaire/ui/AnswerRulesTest.kt` (12 to 4, K2): Kept server-locked answer held in tray, drop-conflicts keeping landed items, richText wire shape, prefill never over typed; dropped UI and pass-throughs
- `questionnaire/ui/CoverageMarksTest.kt` (5 to 1, K3): Kept the server coverage grid decode; dropped glyphs and mark wording
- `questionnaire/ui/InboxActionsTest.kt` (7 to 3, K3): Kept the decide and file-media request bodies and the two inbox routes; dropped row-building UI rules
- `questionnaire/ui/ReadViewRulesTest.kt` (5 to 1, K5): Kept approve held back until the session can be approved (admin approve failure path); dropped history, event and status wording
- `questionnaire/ui/SessionStaleRetryTest.kt` (7 to 3, K2): Kept stale-save merge without overwriting the server, same-field conflict sends nothing, other errors surface; dropped variants
- `questionnaire/ui/SessionV2FeaturesTest.kt` (8 to 4, K2): Five now: two sessions with the same person do not read alike in the list. Kept edit patch, editing a queued create, CSV name traversal strip and CSV route; dropped menu, counts and a duplicate of ApiClientEncodingTest
- `speech/SpeechDeleteUiTest.kt` (1, emulator, by `scripts/ci/speech_device.sh`): two kept recordings and two quick taps on Delete, and none is gone without an answer; after the answer exactly the one the question names is gone.
- `speech/SpeechHeardTest.kt`: a dictation with speech left after its last written word keeps its text, is said to be incomplete and keeps its recording, shown with hand-made readings and with the measured loudness and word times of three public sentences (FLEURS, CC BY 4.0) that the speech pack stopped in; so is every dictation in which the engine failed after some words, whatever the loudness; a breath, a knock or a quiet room at the end brings no word.
- `questionnaire/ui/StartSheetRulesTest.kt` (10 to 2, K3): Kept safe config defaults when the server is silent and the per-portal workshop field in the create body; dropped start sheet UI rules. Sixteen now: a place that is too long with its address (201 characters) is named when starting and never cut, one of 200 is saved whole; an address typed in an edit without coordinates is saved with the place, also in a session that waits on the phone, is not added twice, and with coordinates is saved as before; one test over a table of cases shows that whatever a person touched of an address (place, state, district, village, pincode, coordinates, alone and together, before and after the workshop, in a kept draft, also one without marks or opened on another day) is never changed by choosing a workshop, that taking the workshop's address replaces all of it and keeps only a point the phone measured, with its source; the town of a workshop never stands beside the address of another place, in the page, the saved place, the title, a reopened draft and an edited session, and a typed town is never touched; an address that does not fit the workshop is named, a fitting or missing one brings no word, both answers do what they say and a kept answer is not asked again; a workshop's place, state and district go with it, an address chosen by hand is saved with the place when there are no coordinates, and a start that cannot be pressed says what is missing
- `questionnaire/ui/UploadFeedbackModelsTest.kt` (10 to 1, K1): Kept who may change a take's sections (server flag, uploader, admin); dropped upload feedback UI and the older-server role variant
- `recording/MicLockTest.kt` (3 to 1, K5): Kept one recorder holding the microphone; dropped failure-cause wording
- `recording/RecordingRulesTest.kt` (5 to 4, K2): Kept take target/roster, PRESENT-not-removed, phone hash equals server hash, admin-only replace; recovery duplicate of RecoveryScannerTest
- `recording/RecoveryScannerTest.kt` (2 to 1, K2): Kept cut-short takes offered back, running/queued never offered; dropped the minutes estimate
- `RecordPickersTest.kt` (23 to 6, K2): Kept link-loss guards for craft changes and option merging; variants, sorting, display names and list-cut copy went
- `ScreenRestoreTest.kt` (4 to 2, K6): 0.0.15 fixed screens lost on process death; kept every-screen round trip and unreadable-token fallback, dropped variant and packing tests
- `SharedStringsTest.kt` (6 to 1, K3): Kept hand-kept Kotlin copy == shared/strings/questionnaire.json (SharedQuestionnaireTreeTest is deleted); xml covered by test_shared_parity
- `transcript/SharedTranscriptTreeTest.kt` (3 to 2, K3): Kept the shared-tree manifest and the DR/FR parity check (sole guards; transcript_android.py --check is not in CI); dropped the copy table equality
- `transcript/SpokenLanguagesTest.kt` (7 to 4, K3): Protected class. Kept web list parity, upload metadata, view/retranscribe wire and the outbox round trip; dropped ordering, search and suggestion UI
- `transcript/TranscribeOnlyTest.kt` (3 to 1, K3): Kept the transcribe-only switch decode and request body; dropped the view decode variant and wording
- `transcript/TranscriptContractTest.kt` (23 to 9, K3): Companion json/repoRoot/example used by 9 transcript tests stays. Kept contract decodes and fixture outputs; dropped wording and format variants
- `transcript/TranscriptDataTest.kt` (4 to 2, K3): Kept the contract's filter query names and the withheld/full data recording decode; dropped the preview decode and chip wording
- `transcript/TranscriptLogicTest.kt` (11 to 2, K1): Kept HTML never interpreted in markdown and the traversal-safe download name; dropped karaoke class, markdown styling and batching
- `transcript/TranscriptNamesTest.kt` (2 to 1, K7): Kept transcript file names against shared/naming-golden.json (NamingTest does not cover TranscriptNames); dropped a variant
- `transcript/TranscriptPreviewTest.kt` (8 to 1, K3): Kept the contract's preview vectors; dropped colours, contrast, palette and reading-mode UI
- `transcript/TranscriptStoreTest.kt` (6 to 4, K2): Kept offline copy per account, 404 never showing the cache, offline edits landing in order, refused edit kept; also holds FakeTranscriptServer
- `transcript/UploadTranscribeChoiceTest.kt` (7 to 2, K1): Kept files unticked for outside transcription by default and the backfill shipping off; dropped UI rules and three source scans
- `ui/AccessRosterTest.kt` (21 to 5, K1): labels/copy and generic apiFailure wording went; kept role-tier gates, access codes, queue reach
- `ui/AccountRecoveryCopyTest.kt` (15 to 5, K1): copy and client validation went; kept hasPassword rule, 2FA code gate and the password/first-password request bodies
- `ui/AddPersonCopyTest.kt` (7 to 4, K1): default role, validation and copy went; kept the three creatable-role gates and the add-person body keys
- `ui/AppSearchRecordingsTest.kt` (2 to 1, K5): chip display duplicates RecordingFiltersTest; kept search hit to Recordings row and filtered open
- `ui/AppSearchTest.kt` (21 to 2, K1): ranking, ordering, recents, quick-return header animation, copy went; kept role-filtered screen results and group cap total
- `ui/ArtisanLookupTest.kt` (5 to 3, K1): trivial carry-over and source text went; kept Aadhaar lookup classification, not-shared body key, stored Aadhaar never blanked
- `ui/CameraStepTest.kt` (3 to 2, K6): trivial pass-through went; kept camera failure path and the cancelled-bind regression (scanner closed as unavailable)
- `ui/DataSearchRulesTest.kt` (7 to 3, K3): UI rules and formatters went; kept unified-search decode, record-now artisan link, every backend type opens something
- `ui/DefaultWorkshopTest.kt` (7 to 2, K2): edge variants went; kept most-recent default (B30 tag) and the canRecord gate
- `ui/DimensionUnitsTest.kt` (10 to 4, K2): parser variants went; kept conversion table, column ceiling, clear-partner and no-write-on-garbage
- `ui/DistrictShapesTest.kt` (2 to 1, K3): state-box geometry went; kept the Android district blob parsed against the web boundaries manifest (shared asset parity)
- `ui/FormAuthoringTest.kt` (8 to 7, K1): source-text UI wiring went; kept every mayEditQuestionnaire/mayDelete permission case
- `ui/InheritedPlaceTest.kt` (7 to 2, K3): vector duplicates and copy went; kept shared prefill contract vectors and never-overwrite-an-answer
- `ui/InterviewPrefillTest.kt` (10 to 3, K3): heuristics, copy, constants and inline dup vectors went; kept mapped prefill, shared transcript vectors, update body
- `ui/LocalNetworkAccessTest.kt` (6 to 1, K1): exhaustive host variants went; kept the permission gate (release and production never prompt)
- `ui/MediaDownloadsTest.kt` (3 to 1, K2): enum map and formatter went (exercised through the kept path); kept sanitised download file name
- `ui/OfflinePreviewsTest.kt` (5 to 2, K1): size maths and write-once perf went; kept preview cached under the right account and nothing cached when signed out
- `ui/OutboxTrayReloadTest.kt` (4 to 1, K2): re-read UI and source text went; kept refused outbox entries surfaced (duplicate holds excluded)
- `ui/PasswordSetupCopyTest.kt` (8 to 3, K1): client validation and copy went; kept must-change gate, pasted-link token, https set-password link origin check
- `ui/PreferencesSyncTest.kt` (3 to 2, K2): edge case went; kept later-write-wins and nothing-queued-never-overrides
- `ui/PrimitivesTest.kt` (14 to 4, K1): OTP widget details, copy and 5 source-text tests went; kept 6-digit gate, paste fill, 2FA on only when verified, status decode (the second pass, 2026-12-24, kept only the verified-code switch)
- `ui/ProgressIndicatorSourceTest.kt` (4 to 1, K7): Kept the banned-API guard (no direct Material progress indicator outside FieldProgress); colour contrast checks went; convert to a lint rule later
- `ui/QuestionnaireEditRevealTest.kt` (14 to 2, K6): variants, copy and 4 source-text tests went; kept the reported-defect regressions: answered section opens, recorded answer shown
- `ui/QuestionnaireFormWiringTest.kt` (8 to 2, K3): MainActivity.kt source parsing and picker copy went; kept shared form contract keys and request serialisation of every field
- `ui/RecordDangerZoneTest.kt` (3 to 2, K1): copy went; kept delete zone visible only to content admins
- `ui/RecordMeasureFieldTest.kt` (21 to 5, K2): variants/copy and the whole RecordMeasureFieldVisibilityTest class (source text) went; kept column-exists, unitless height, mm-to-inch, locale
- `ui/RecordOpenTest.kt` (15 to 1, K1): copy and 11 source-text tests went; kept craft/workshop Update needs manager rank
- `ui/RecordProseTest.kt` (24 to 8, K2): dictation ladder, copy and table-count tests went; kept rich-text storage round trips, corrupt-doc safety, identity numbers never dictated, fail-closed
- `ui/RecordSwitcherTest.kt` (30 to 2, K3): Kept the server search on a cut list and the web/Android parity of RECORD_KINDS, now read from frontend/lib/recordEditHref.ts where the web moved it; labels, copy and wiring went
- `ui/ReviewFeedbackTest.kt` (9 to 3, K3): copy, fetch gating and 3 source-text tests went; kept review DTO decode, reject-reason outcome, review action body
- `ui/ReviewMediaCascadeTest.kt` (8 to 3, K2): copy and 3 source-text tests went; kept media-review decode, queued decision round trip, isUnanswered queueing rule
- `ui/SearchReachTest.kt` (10 to 4, K5): variants and copy went; kept type-less all view, quick search to its last record, no-loop failure path, unified type paging to the end
- `ui/ServerSearchTest.kt` (14 to 3, K5): internal helpers, copy and scroll restore went; kept picker server search happy path, offline fallback, carried record never wrongly dropped
- `ui/StaticCheckboxSourceTest.kt` (3 to 1, K7): Kept the banned-API guard (no animated Material checkbox outside FieldCheckbox); tick geometry and animation words went; convert to a lint rule later
- `ui/StaticControlsSourceTest.kt` (3 to 1, K7): Kept the banned-API guard (no animated Material radio or switch outside the Field primitives); thumb geometry and animation words went; convert to a lint rule later
- `ui/TaskReviewTest.kt` (56 to 5, K3): labels, captions, progress bar and due copy went; kept admin approve targets, assignee cannot self-approve, three task DTO decodes
- `ui/trace/TraceEngineParamsTest.kt` (17 to 4, K3): key counts, codec variants and refusal edge cases went; kept wire round trip, unsigned white, portal-written tree, newer-build key
- `ui/trace/TraceExportTest.kt` (27 to 2, K2): exporter internals (ExportConformanceTest), size maths and loss copy went; kept offered formats writable with right MIME and the file-name sanitiser
- `ui/trace/TraceParamsTest.kt` (34 to 1, K3): labels, bounds, slider scales, disclosure copy and a source-text test went; kept the one control-set parity check against trace-engine/spec.json
- `ui/trace/TraceRuntimeTest.kt` (20 to 3, K5): cost maths, copy and progress went; kept one real trace end to end, the memory refusal before OOM, geometry-to-document round trip
- `ui/trace/TraceWireTest.kt` (23 to 1, K2): failure copy, size ceilings, JSON helpers and geometry validation (exercised by TraceRuntimeTest) went; kept exact RGBA marshalling round trip
- `ui/TranscriptionSettingsTest.kt` (6 to 3, K3): validation and copy went; kept missing pause reads as paused, server shape decode, whole disabled-provider list sent
- `ui/WorkshopWindowTest.kt` (14 to 1, K6): notice copy and day-maths variants went; kept the IST five-past-midnight in-window regression (only workshopToday test left)

### Kept whole (21)

- `data/ArtisanFormContractTest.kt` (4, K3): Runs Kotlin over shared/artisan-form-contract.json vectors, and an old outbox entry replays without the new key.
- `data/GatewayRetryTest.kt` (2, K6): Lost connections are retried and flagged; a cancelled call is not. Cheapest cover of the reachability banner, so ServerReachabilityTest goes.
- `data/IdempotencyKeyClientTest.kt` (2, K2): Create carries its Idempotency-Key; an in-progress 409 retries and a real conflict does not.
- `data/QuestionnaireContractTest.kt` (8, K3): Decodes every questionnaire server shape and the shared/questionnaire-contract.json examples and error codes.
- `data/RequestContractFixturesTest.kt` (1, K3): Workflow-named. Writes every Android request body for the backend to validate.
- `data/TokenStoreSealingTest.kt` (6, K1): The token is never stored in clear, legacy tokens get sealed, and keystore loss or unavailability is handled without leaking or wiping it.
- `data/UploadLandingTest.kt` (2, K2): A 409 that found no file asks for the upload again; other refusals are not retried as a missing file.
- `explorer/ExplorerClientGuardsTest.kt` (5, K1): Other apps cannot bind the audio session; media/bundle links ask first. Its two source checks are the sole guards that both K1 rules are wired
- `explorer/ExplorerNotificationIntentsTest.kt` (3, K1): Only explicit immutable pending intents and a non-exported file-action activity; its source and manifest checks are the sole guards of these rules
- `explorer/SharedExplorerTreeTest.kt` (2, K3): Sole guard of shared/android-explorer.sha256 and DR/FR parity of the explorer tree; explorer_android.py --check does not run in CI
- `forms/ExportsTest.kt` (3, K1): Corpus and annexure gates by role plus export routes and server file names (B29, A12, C10)
- `forms/FormAuthoringTest.kt` (5, K2): Offline form outbox order, idempotency keys, per-account queue, reuse copy and .frwq bundle format (this is forms/, not ui/FormAuthoringTest)
- `forms/FormOwnersTest.kt` (11): two accounts on one phone each see, send, retry and discard only their own forms, also from a waiting file written by 0.0.12
- `forms/FormsForWhomTest.kt` (3): a new form is offered only to somebody who may make one, and a refused one says why
- `data/UploadTroubleTest.kt` (2): the banner says why what waits was not sent, and forgets it after it was
- `recording/RecordingBarTest.kt` (4): a recording that runs or waits is shown on every page, the right to notify is asked once, the leaving sentence is true with and without it, and closing the app ends a recording nothing else would show
- `ui/NewArtisanConsentsTest.kt` (1): an older draft takes back a consent answered since
- `ui/CodeWordsTest.kt` (1): a stored code reads as words in details and choice lists, and what a person wrote stays as written
- `ui/FormDraftsTest.kt` (6): words typed while an older draft waits are kept beside it and both are offered after a kill, for a new and an edited record; Continue keeps what was typed; Discard and a saved record remove one draft only
- `ui/StatedPlaceStateTest.kt` (14): state and district chosen without a pin come back from a draft and an artisan's place does not replace them; an artisan without an address empties the place of the one before, typed words stay
- `questionnaire/ui/StartDraftsTest.kt` (8): a session not yet started comes back after a kill, one per person; a point the phone measured is taken afresh, a place the phone found on another day is not taken over while a written one stays, and what the phone or the workshop filled in does not count as begun
- `workshopsetup/data/WorkshopSetupDraftTest.kt` (2): a draft written by 0.0.12 opens, and a state without a pin comes back
- `forms/WorkbookTest.kt` (4, K3): Workbook download and upload routes, multipart ASCII file part and re-upload rights
- `questionnaire/data/ApiClientEncodingTest.kt` (7, K3): Request bodies for presign, complete, session create/patch, answers, consent and recording patch, and the session read, against the server's shape
- `questionnaire/data/MissingOutboxFileTest.kt` (1, K2): A queued take whose file is gone fails cleanly into the tray and is never presigned or completed
- `questionnaire/data/OutboxAadhaarAtRestTest.kt` (3, K1): Aadhaar never in clear in the outbox file, reads back for sending, outbox kept out of every backup (stricter than the portal copy)
- `questionnaire/data/OutboxIdempotencyTest.kt` (2, K2): Retries reuse one idempotency key and the frozen body; keys survive a store round trip
- `questionnaire/data/QuestionnaireRoutesTest.kt` (8, K3): Retrofit paths, queries and bodies for restore, researchers, history, removed takes, review approve/return, merge, form-for, transcribe
- `ui/ContentAdminTest.kt` (1, K1): content-admin role set and isContentAdmin gate
- `ui/FormPrimitivesRuleTest.kt` (4, K7): Owner's form-primitives rule as a banned-API guard: no bare Material Switch, no ON/OFF wording, every date field is the CalendarField; convert to a lint rule later
- `ui/SessionLanguagesParityTest.kt` (1, K3): sole Android check of shared/languages.json against SESSION_LANGUAGES

### Kept helpers (7)

- `data/TestTokenStore.kt`: Used by CoverageSummary, EveryRecordReachable, IdempotencyKeyClient, OutboxReplayBytes, PickerLookupBenchmark, QuestionnaireArtisanOffer/Merge/Scope.
- `explorer/ExplorerFeature.kt`: Explorer @QFeature annotation used by ExplorerEngineTest, ExplorerFiltersTest, ExplorerLinksTest, ExplorerPartsTest and other explorer unit tests
- `explorer/FakeExplorerApi.kt`: Fake ExplorerApi used by ExplorerEngineTest, ExplorerResumeTest, ExplorerStateTest and ExplorerTablesStateTest
- `forms/FakeServer.kt`: Used by forms/ExportsTest, FormAuthoringTest, FormsLibraryTest, WorkbookTest
- `questionnaire/data/FakeSessionTransport.kt`: Fake SessionTransport and testClip used by the Outbox*, GuestRespondent, QrJoin, RecordByRace, TypedAnswers, UploadUrlExpiry and SessionV2Features tests
- `questionnaire/QFeature.kt`: Questionnaire @QFeature annotation used by most questionnaire/data, questionnaire/ui and recording unit tests
- `ui/RepoSources.kt`: used by ArtisanLookupTest, InheritedPlaceTest, QuestionnaireFormWiringTest, RecordDictationParityTest, CleartextApiBaseTest, SharedStringsTest

### Not touched (1)

- `ui/RecordDictationParityTest.kt`: contains RichText; declares only private members, RecordProseTest named it only in a deleted message string

## App instrumented tests

Paths are under `android/app/src/androidTest/java/com/fieldrepository/app/`.

### Deleted (35)

- `explorer/ExplorerAudioExpandUiTest.kt` (1): Size and length caption plus a save-callback click
- `explorer/ExplorerLargeTextUiTest.kt` (2): Text clipping and button stacking at font scale 2
- `explorer/ExplorerMarksUiTest.kt` (1): Badge mark centring and size in dp
- `explorer/ExplorerNavigationTest.kt` (9): Back, restore, tablet pane drag and deep-link navigation. Paging to the last record is kept in ExplorerScreenUiTest
- `explorer/ExplorerSheetsUiTest.kt` (9): Sheet callbacks and copy. JVM ExplorerEngineTest covers free-space and download logic
- `explorer/ExplorerSortUiTest.kt` (2): Sort sheet UI and remembered choice; JVM ExplorerSortTest covers the sort contract
- `explorer/ExplorerVideoErrorUiTest.kt` (3): Playback error wording, retry/open/download callbacks and a trivial code-to-line map
- `forms/EveryRecordReachableUiTest.kt` (2): Paging to the last record is covered on JVM by data/EveryRecordReachableTest and ui/AccessRosterTest
- `forms/QuestionnaireFormsUiTest.kt` (6): UI copy and list rendering; rights, tabs, bundles and annexure are covered by forms/FormsLibraryTest, FormAuthoringTest and ExportsTest
- `forms/ToolRowLabelDeviceTest.kt` (2): Label formatting already covered on JVM by data/ToolArtisansHeadFirstTest and ToolScopeParityTest
- `questionnaire/AccordionScrollUiTest.kt` (2): Accordion scroll position and equal-width record/upload pair
- `questionnaire/CoverageDotUiTest.kt` (3): Long-press full name and dot tap routing; UI only and not a critical journey
- `questionnaire/DockRecorderUiTest.kt` (3): Dock labels, pair widths and answered-by sheet copy
- `questionnaire/ListRestoreUiTest.kt` (2): Scroll and search restore after back; UX state, not a critical journey
- `questionnaire/QuestionnaireHomeOpensUiTest.kt` (1): Home open and battery prompt; InterviewShotsTest drives home and new session on device against the CI backend
- `questionnaire/QuestionnaireSessionUiTest.kt` (9): Lock, tray, take-sheet and grid callbacks and copy. Session start to outbox stays in SessionStartSheetFieldsUiTest; JVM covers the rules
- `questionnaire/RecordingChipsUiTest.kt` (1): Chip labels and chip-to-filter UI; JVM RecordingFiltersTest covers filter matching
- `questionnaire/SectionFocusUiTest.kt` (1): Section tint and empty-section copy
- `questionnaire/TakesInPlaceUiTest.kt` (12): In-place take open/collapse UX driven by the test harness's own state; not a critical journey
- `questionnaire/UploadDuplicatesUiTest.kt` (1): Duplicate-row wording; duplicate skipping is kept in UploadSheetUiTest and the upload-AndroidDuplicates shots
- `questionnaire/WholeSessionUiTest.kt` (5): Whole-session block layout, copy and harness-driven reveal; whole-session shots stay in UploadFeedbackShotsTest
- `recordingdevice/RecordingKillDeviceTest.kt` (2): Needs -e killPhase, so it skips in CI; only the local android/scripts/recording-device-tests.sh runs it; RecoveryScannerTest covers the offer
- `transcript/MediaTranscribeUiTest.kt` (10): Transcribe checkboxes, switch card and karaoke UI; backend requires master admin and 409s an unconfirmed backfill (tested)
- `transcript/TranscriptDataUiTest.kt` (4): Data panel rows and download callbacks against a fake backend
- `transcript/TranscriptReadingUiTest.kt` (8): Reading mode, marks, bubbles and auto-follow UX
- `transcript/TranscriptViewerUiTest.kt` (7): Header copy, tabs, clipboard; JVM TranscriptContractTest checks copy-all and copy-selected against the shared fixture
- `ui/ArtisanSectionFocusUiTest.kt` (2): UI focus marker and empty-section copy; no data or security risk
- `ui/AudioPlayerRecordingUiTest.kt` (2): Player reload on switch and a key helper; feature UI, not a K1-K8 behaviour or shipped regression
- `ui/CompletionCellMarkUiTest.kt` (5): Icon centring and glyph checks; layout only, and explorer/shots/TicksShotsTest renders the marks
- `ui/CoverageMapUiTest.kt` (4): Map gestures and view switch UI; not a critical journey
- `ui/DarkContrastUiTest.kt` (2): Theme colours and contrast
- `ui/DrawerFontScaleShotsTest.kt` (3): Drawer layout at font scales; AndroidDrawer is not an approved board or named in any workflow
- `ui/StaticControlsUiTest.kt` (3): Checkbox animation frames, tick geometry and select-all copy
- `ui/StaticRadioSwitchUiTest.kt` (2): Switch and radio animation frames
- `ui/TopSearchReturnUiTest.kt` (1): Back-to-search navigation state and keyboard; UX, not a K1-K8 behaviour

### Trimmed (24)

- `DataMessageActivityTest.kt` (2 to 1, K6): android-emulator.yml. Kept offline-not-missing banner (only coverage now); missing view is covered by explorer/ExplorerRealRetrofitTest
- `explorer/ExplorerBackgroundDownloadTest.kt` (3 to 1, K2): Kept the device check that a download keeps running in the background. Task-to-back is a duplicate; JVM ExplorerEngineTest covers cancel
- `explorer/ExplorerFiltersUiTest.kt` (12 to 1, K5): Kept one filter-search happy path. Tree, Facets, Spy and FACETS stay because DesignShotsTest uses them
- `explorer/ExplorerRealRetrofitTest.kt` (4 to 1, K5): FR workflow-named and mirrored. Kept the real-Retrofit open-and-settle test (no request loop); dropped layout, back-stack and copy variants
- `explorer/ExplorerScreenUiTest.kt` (27 to 2, K5): Kept paging to the last record and the report-export happy path (7-day share link). The rest are copy, layout, UX or JVM-covered
- `explorer/ReportOptionsSheetUiTest.kt` (3 to 1, K5): Kept the report-export failure path: filters that leave nothing are caught before download. JVM ReportFiltersTest is gone; copy and switch variants dropped
- `explorer/shots/DesignShotsTest.kt` (31 to 11, K8): Kept approved-board phone/tablet shots and every shot design-fidelity.yml asserts. Dropped dark/font2 copies and unboarded Sort/Filters
- `explorer/shots/ScreensShotsTest.kt` (44 to 19, K8): One shot per approved board and board state (States, AudioPlayer browsing, WorkshopOverview phone/tablet). Dropped dark/font2 copies of light boards
- `explorer/shots/TicksShotsTest.kt` (4 to 2, K8): Kept include-phone and marks, which design-fidelity.yml asserts; the tablet and dark copies are not boards and not asserted
- `forms/DataSearchReachUiTest.kt` (9 to 2, K5): Search journey: kept Show all to the last record plus the legacy fallback failure path; paging variants covered by JVM SearchReachTest
- `forms/FormDetailInHostUiTest.kt` (2 to 1, K6): 0.0.16 crash opening any form; FormDetail has no width branch, so the tablet viewport duplicates the phone run
- `language/SpokenLanguageUiTest.kt` (4 to 1, K3): Kept the only check of the retranscribe route and body over the wire; picker and upload-row UI tests went
- `legacyrecording/LegacyClipsDeviceTest.kt` (4 to 2, K2): Kept takes surviving background with one upload and no delete, plus mic contention keeping the first take; rest covered by JVM LegacyTakeTest
- `questionnaire/CoverSectionsUiTest.kt` (3 to 1, K2): Kept the multi-section upload: targets for every chosen section and submit gated on one. Nothing else covers SectionCover.targets; callback tests dropped
- `questionnaire/FilterSheetSwipeUiTest.kt` (2 to 1, K8): Workflow-named. Kept the swipe test that writes AndroidFilterSheet 1-3, which design-fidelity.yml asserts; the sixty-option scroll variant dropped
- `questionnaire/HomeFabClearanceUiTest.kt` (3 to 2, K8): Workflow-named. Kept the sessions and forms tests, whose shots are asserted; the font2 variant is not
- `questionnaire/ReviewScreenUiTest.kt` (2 to 1, K5): Kept the review-and-finish failure path that surfaces un-uploaded and two-take items; JVM ReleaseGaps/SessionScreenModels are gone. Menu order is layout
- `questionnaire/SessionPlaceFieldUiTest.kt` (4 to 3, K2): Workflow-named. Kept the phone/tablet shots and the edit dialog that sends clearLocation (JVM SessionPlacePinTest is gone); font2 dropped. Five now: an address typed without coordinates is there when the edit is opened again, and saving twice adds nothing twice; a touch beside the edit closes nothing, Back and Cancel ask when something was changed and close at once when nothing was
- `questionnaire/SessionStartSheetFieldsUiTest.kt` (4 to 2, K3): Kept start-session-to-outbox (location, crafts, recordBy body) and the late-consent race; the TalkBack and granted-consent variants are duplicates
- `questionnaire/AddressMismatchUiTest.kt` (1): the notice about an address that does not fit the workshop appears where the screen reader watches, and each of its two buttons does only its own
- `questionnaire/RecordingBarUiTest.kt` (1): without the right to notify a session is recorded, the bar shows it and its Stop ends and keeps it
- `recordingdevice/RecordingServiceDeviceTest.kt` (3 to 2, K2): Kept app switch/lock keeps recording and a call ends and keeps the take; leave is the same stop-and-keep path
- `TopBarScanDeviceTest.kt` (2 to 1, K2): android-emulator.yml. Kept QR scan into the outbox; join-code dispatch is covered by JVM ScanDispatchTest fixture
- `TraceOrtProbeTest.kt` (4 to 1, K4): Only on-device run of the reduced ORT AAR (emulator CI stages the model); kept the end-to-end learned-edges pipeline test
- `ui/ContentAdminDeleteUiTest.kt` (9 to 3, K1): Kept confirm-before-delete for comment and record plus the row hiding Remove from a researcher; role matrix is in JVM ui/RecordDangerZoneTest
- `ui/MaskedFieldsUiTest.kt` (5 to 4, K1): design-fidelity.yml. Kept date, Aadhaar, password-hidden and the board capture; OTP digits were covered by JVM ui/PrimitivesTest until the second pass, 2026-12-24

### Kept whole (11)

- `explorer/capture/NotificationShotTest.kt` (1, K8): Lock-screen notification shot for the approved AndroidAudioPlayer board; design-fidelity runs the capture package
- `explorer/shots/FileActionsShotsTest.kt` (4, K8): All four AndroidFileActions shots (phone, 840, tablet, font2) are asserted by design-fidelity.yml
- `LearnedModelsShotsTest.kt` (6, K8): design-fidelity.yml checks all six AndroidLearnedModels PNGs
- `questionnaire/portal/InterviewShotsTest.kt` (28, K8): via scripts/ci/interview_device.sh; design-fidelity.yml checks every interview board in both themes
- `questionnaire/TakesInPlaceShotsTest.kt` (14, K8): Workflow-named; all 14 takes-* shots are asserted by design-fidelity.yml
- `questionnaire/UploadFeedbackShotsTest.kt` (21, K8): Workflow-named; all 21 whole/upload/recordings shots are asserted by design-fidelity.yml
- `questionnaire/UploadSheetUiTest.kt` (1, K5): Upload journey: a server duplicate is flagged and skipped, the button counts only what uploads, and submit gates on a target
- `stack/ToolSaveStackDeviceTest.kt` (4, K5): Run by android-emulator.yml's stack job through android/scripts/stack-proof.sh: the device saves tools against both real backends and a refusal names its field
- `TopBarScanRealLookupDeviceTest.kt` (1, K2): android-emulator.yml; a card waiting in the offline outbox is named, not reported unknown
- `ui/trace/CleanPhotoShotsTest.kt` (8, K8): design-fidelity.yml checks all eight clean-AndroidCleanPhoto PNGs and an OK run
- `ui/trace/TraceExportScaleShotsTest.kt` (4, K8): design-fidelity.yml checks all four AndroidTraceScale PNGs and an OK run

### Kept helpers (8)

- `explorer/ExplorerFeature.kt`: QFeature annotation for the explorer package; used by ExplorerBackgroundDownloadTest, ExplorerFiltersUiTest, ExplorerScreenUiTest, ReportOptionsSheetUiTest
- `explorer/MainThreadCalls.kt`: Used by ExplorerRealRetrofitTest and ui/DataSearchReachUiTest (FR: its own ExplorerRealRetrofitTest and DataSearchReachUiTest)
- `explorer/portal/DesignSearch.kt`: Used by explorer/shots/ScreensShotsTest
- `explorer/portal/DesignTheme.kt`: Used by CleanPhotoShotsTest, TakesInPlaceShotsTest, UploadFeedbackShotsTest, explorer shots/capture and ExplorerAudioExpand/LargeText UI tests
- `explorer/shots/DesignBoards.kt`: Board fixtures used by DesignShotsTest, NotificationShotTest, ExplorerFiltersUiTest, ScreenBoards, TakesInPlaceShotsTest
- `explorer/shots/ScreenBoards.kt`: Screen fixtures used by ScreensShotsTest, FileActionsShotsTest, TicksShotsTest
- `explorer/shots/ScreenNotifications.kt`: NotificationPreviews used by ScreensShotsTest (androidDownloads)
- `questionnaire/QFeature.kt`: Used by InterviewShotsTest, ReviewScreenUiTest, SessionStartSheetFieldsUiTest, TakesInPlaceShotsTest, UploadFeedbackShotsTest, UploadSheetUiTest

## Trace engine modules

Paths are under `android/core-*/src/test/java/com/offlinetracer/*/`, shown as `core-<module>/<file>`.

### Deleted (38)

- `core-export/BmpEncoderTest.kt` (4): BMP is on both apps' not-offered list (DW_TRACE_NOT_OFFERED, FR TraceExport); no user can export one
- `core-export/DxfWriterTest.kt` (4): DXF bytes pinned to the web's by ExportConformanceTest (web spec checks structure); units/extent by assertPhysical; DXF has no metadata branch
- `core-export/ExporterTest.kt` (12): Enum metadata, refusal wording, dispatch and size options the apps never pass (width/height 0, scale 1); vector bytes pinned by ExportConformanceTest
- `core-export/ExportFormatDeliveryTest.kt` (10): Enum properties, labels and consequence copy of ExportFormat
- `core-export/SvgExportTest.kt` (6): SVG bytes pinned by ExportConformanceTest; scaleXY/scaleDocument only run for size options the apps never pass
- `core-export/TiffEncoderTest.kt` (6): TIFF is on both apps' not-offered list; no user can export one
- `core-export/TrueScaleTest.kt` (12): Scale composition, invalid scales and mm sizes pinned by ExportConformanceTest; engine-rectify refusal covered by DR/FR app ExportScaleTest
- `core-imaging/ClassifyTest.kt` (23): Classifier record and suggestion compared per fixture by ConformanceTest against the web
- `core-imaging/ColorTest.kt` (17): Colour math pinned by ParityTest (toGray, linear, Lab) and every fixture's grayscale/chroma stage in ConformanceTest
- `core-imaging/ComponentsTest.kt` (16): Labelling and cleanup pinned by ParityTest and the blobs stage (speckle-cleanup); lone-pixel removal runs on line-impulse salt-and-pepper
- `core-imaging/ContrastTest.kt` (25): CLAHE, equalize, stretch, histogram pinned by ParityTest and the contrast stage of ConformanceTest
- `core-imaging/ConvolveTest.kt` (25): Blur, gradients, laplacian pinned by ParityTest and every fixture's stages in ConformanceTest
- `core-imaging/DenoiseTest.kt` (16): Bilateral/median/anisotropic pinned by ParityTest and the noise fixtures (gauss, impulse, median, anisotropic) in ConformanceTest
- `core-imaging/DistanceTest.kt` (9): Euclidean distance pinned by ParityTest and the distance stage of ConformanceTest (jpeg-blocking, tight-turns)
- `core-imaging/EdgeTest.kt` (22): Canny, DoG/XDoG, LoG, flow pinned by ParityTest and the edge-engine fixtures in ConformanceTest
- `core-imaging/FftTest.kt` (10): FFT is internal to spectral saliency and noise; exercised end to end by the matte and noise fixtures in ConformanceTest
- `core-imaging/GeometryTest.kt` (26): Homography/warp/document quad pinned by the perspective-page fixture; the apps do not call Geometry directly
- `core-imaging/MorphologyTest.kt` (14): Morphology pinned by ParityTest and the morphology stage of ConformanceTest
- `core-imaging/PageCornerGuessTest.kt` (9): Corner guess only pre-places marks the user can drag; not K1-K3 (FR also deleted TracePageStraightenTest on the same ground)
- `core-imaging/PageRectifyTest.kt` (19): Covered through the app wrapper by DR DwSketchRectifyTest's 6 kept tests (bow-tie, collinear, straighten, ceiling, Sauvola, plates)
- `core-imaging/ResampleTest.kt` (14): Resize pinned by ParityTest and the downscale stage of ConformanceTest
- `core-imaging/ThinningTest.kt` (21): Zhang-Suen, Guo-Hall, pruning, bridging pinned by ParityTest and the skeleton/prune/bridge stages in ConformanceTest
- `core-pipeline/BatchTest.kt` (11): Batch has no caller in either app
- `core-pipeline/ChromaFlattenTest.kt` (4): Chroma and flatten pinned by motif-colour-noise and the uneven-* fixtures; clean photo lighting by ConformanceTest cleanPhoto
- `core-pipeline/ColourRegionsTest.kt` (6): Colour fixtures pinned by ConformanceTest (exact paths/nodes, IoU 0.999) and the colour-regions export case
- `core-pipeline/ParamsTest.kt` (19): Clamps, defaults and ranges pinned by PresetsGoldenTest (low/high extremes vs web); JSON round trips are kotlinx behaviour
- `core-pipeline/PreviewTest.kt` (18): Pipeline.runPreview/Preview has no caller in either app; apps preview by lowering workingLongEdge
- `core-pipeline/ProjectTest.kt` (17): ProjectCodec (.otproj) is on both apps' not-offered list; nothing saves or opens a project
- `core-pipeline/StagesTest.kt` (33): Per-stage outputs and notes compared per fixture by ConformanceTest; stage list by trace_engine_pairing.py; assemble by PipelineTest
- `core-pipeline/StylesTest.kt` (14): The twenty styles, groups and params pinned by PresetsGoldenTest
- `core-pipeline/SubjectTest.kt` (24): Subject box and crop pinned by the flat-motif-matte crop fixture in ConformanceTest
- `core-pipeline/TilingPlanTest.kt` (16): Tiling runs only above 4096 px working edge (default 2048); the large-tiled fixture pins the tiled trace against the web
- `core-vector/BezierFitTest.kt` (9): Curve fitting pinned by ParityTest (bezierFit.toD) and the corners/curves fixtures in ConformanceTest
- `core-vector/Boolean2DTest.kt` (12): Boolean2D has no caller in main code
- `core-vector/PathTest.kt` (24): VecPath equality, flattening and transforms; data-class and helper behaviour exercised by every conformance and export case
- `core-vector/SvgPathDataTest.kt` (17): SvgPathData.parse has no caller in main code; toD output pinned by ParityTest and SVG export hashes
- `core-vector/SvgWriterTest.kt` (17): SVG writer bytes, mm sizing and layers pinned by ExportConformanceTest; layer names are app constants
- `core-vector/VectorizeTest.kt` (13): Vectorise pinned by ConformanceTest, incl. pen-hooks no-self-crossing expect block

### Trimmed (14)

- `core-export/EpsWriterTest.kt` (5 to 1, K2): Kept DSC header check: it alone covers includeMetadata=false, the apps' option; conformance hashes only the metadata variant
- `core-export/PdfWriterTest.kt` (5 to 1, K2): Kept xref check: only test of a PDF written with includeMetadata=false, as both apps export; rest pinned by ExportConformanceTest
- `core-export/PngEncoderTest.kt` (9 to 4, K2): PNG is offered by both apps, outside conformance; kept chunk/CRC order, IHDR, RGBA round trip and pHYs (apps write dpi 72); encodeGray unused
- `core-imaging/MatteTest.kt` (33 to 1, K4): Kept the 600x600 border-flood crash guard (fixtures flood at most 320x240, photos 2048+); matte math pinned by the matte fixtures
- `core-imaging/ParallelBitIdentityTest.kt` (13 to 12, K4): Keeps 1-vs-8-thread bit identity, which one CI conformance run cannot see; dropped the sub-grain sizes that run inline anyway
- `core-imaging/ParallelTest.kt` (14 to 1, K4): Kept: a failure in a pool worker (e.g. OOM, which the apps catch) reaches the caller and does not break every later trace
- `core-imaging/ThresholdTest.kt` (19 to 1, K4): Kept the 512x512 hysteresis stack guard (Canny fixtures are 200x150); thresholds pinned by ParityTest and the binarise stage
- `core-pipeline/CleanPhotoTest.kt` (5 to 1, K3): Kept report test: its JSON keys are the derivation the backend's media_derivation.py reads; noise estimate/plan pinned by noise fixtures
- `core-pipeline/EdgeModelTest.kt` (14 to 1, K5): Kept the failure path: a learned model that throws falls back instead of failing the trace; happy path is ModelConformanceTest
- `core-pipeline/PipelineTest.kt` (34 to 2, K4): Kept: downscaled trace returns source coordinates (every photo; fixtures never downscale) and mid-trace cancel; rest pinned by conformance or dead
- `core-pipeline/ResourcesTest.kt` (3 to 1, K1): Kept image-bomb refusal (apps call decodeRefusal first); memoryRefusal kept in FR TraceRuntimeTest; WorkingSet peaks pinned by ConformanceTest
- `core-pipeline/SubjectsTest.kt` (29 to 1, K4): Kept: auto never overwrites a hand-tuned knob (Knobs.restore, also the apps' preset path); subjects pinned by PresetsGoldenTest
- `core-vector/RasterTest.kt` (15 to 3, K2): Raster.render is the PNG export path, unreached by conformance; kept fill-rule holes, stroke outline and render over background
- `core-vector/SimplifyTest.kt` (19 to 1, K4): Kept the depth-5000 Douglas-Peucker stack guard (fixture paths are short); simplify pinned by ParityTest and the vectorise stage

### Kept whole (6)

- `core-models/ModelConformanceTest.kt` (6, K4): Learned-model conformance vs PyTorch; :core-models:test and its log are read by trace-models-conformance.yml
- `core-pipeline/BenchTest.kt` (2, K4): Named by trace-bench-private.yml; benchmark against baseline and the private corpus run
- `core-pipeline/ConformanceTest.kt` (3, K4): Kotlin conformance runner over every fixture and the clean-photo cases; pinned by trace_engine_pairing.py and regenerate.py and kept whole as a parity file
- `core-pipeline/ExportConformanceTest.kt` (2, K4): Tooling pin: export bytes equal the web's, physical sizes, invalid scales, traced scale composition
- `core-pipeline/ParityTest.kt` (4, K4): Per-function parity with the web engine over the shared fixtures; kept whole as a parity file
- `core-pipeline/PresetsGoldenTest.kt` (7, K4): Tooling pin: enums, limits, defaults, ranges, styles and subjects equal presets.golden.json

### Kept helpers (2)

- `core-export/Fixtures.kt`: Used by PngEncoderTest (image), PdfWriterTest and EpsWriterTest (document, emptyDocument); keeps core-export with tests
- `core-models/StageSummary.kt`: Used by ModelConformanceTest

## Second pass, 2026-12-24

A second cut over the app tests, by the levers in the 2026-12-24 brief: client copies of rules the server enforces (role predicates, refusal wording, validation the server repeats), exhaustive variants cut to the boundary cases, decodes that only exercise `ignoreUnknownKeys` or an older server, UI state and copy, source-text reads, and a test held twice where the code under test is pinned identical in both portals by `shared/android-common.sha256`. No kept test was edited; tests and whole files were only removed, with the private helpers and imports that lost their last use. The trace engine modules were not touched.

`@Test` annotations counted by `count_tests.py`, which misses an annotation that shares a line with `@QFeature`, as it did before.

| Area | Files before | Tests before | Files after | Tests after |
|---|---:|---:|---:|---:|
| app JVM unit (src/test) | 186 | 553 | 164 | 471 |
| app instrumented (src/androidTest) | 43 | 97 | 41 | 95 |

What else this pass changed:

- `core-pipeline/BenchTest.kt` runs on request: `core-pipeline/build.gradle.kts` leaves it out of
  `test` unless `TRACE_BENCH`, `TRACE_BENCH_OUT` or `TRACE_BENCH_CORPUS` is set, which
  `update_baseline.py` and `trace-bench-private.yml` do. `ConformanceTest` and the other engine
  tests still run on every pull request. On Android build run 51562491410 the `Unit tests` step took
  66 s, against 105 s on the baseline run 51523080221.
- Duplicates of shared code: where a test here and its designer-portal twin exercise a file pinned identical in both portals, the copy with fewer cases went. Deleted here: `ManifestStreamTest`, `data/PlaceSearchParityTest` (with its fixture `src/test/resources/placeSearchParity.json`, byte-identical to designer-portal's), `data/RequestGateTest`, `data/StandardValuesParityTest` and `data/ToolScopeParityTest`. Kept here and deleted in designer-portal: `ui/DimensionUnitsTest`, `data/TranscriptInsightEditingTest` (which now alone carries H1) and `ui/SearchReachTest`. `data/ArtisanFormContractTest.kt` and `data/NamingTest.kt` stay in both portals because backend tests require both copies; `data/PasswordChangeRequiredTest`, `data/ScanDispatchTest` and `data/CoverageMathTest` stay in both because each drives this portal's own wiring or fixture.
- Shared trees: the explorer and questionnaire files under the two "copied from designer-portal" headings below were changed in designer-portal and copied here with its `scripts/explorer_android.py --to` and `scripts/sync_questionnaire.py --to`, which rewrote both manifests.
- `ui/PasswordSetupCopyTest.kt` also lost `answer`, a private helper no test used before this pass.
- `docs/AI_FEATURES.md` no longer gives the path of the deleted `data/TranscriptInsightsDtoTest.kt`; `docs/SEARCH.md` no longer lists `AppSearchTest.kt`; `docs/QA_AUDIT.md` notes that `WalkthroughStepsTest` and `RecordDictationParityTest` are gone.
- `ui/RecordSwitcherTest.kt` also lost its companion object, whose one constant only the removed web-source test used.
- `RECORD_NOT_DICTATED` in `android/app/src/main/java/com/fieldrepository/app/ui/RecordDictationFields.kt`, which only the deleted `RecordDictationParityTest` read, was deleted on 2026-12-24. Its one entry that named a gap, the process-level notes, closed the same day: the Android process form now has the "What happens in this process" box, as the web form and the designer portal's Android form do.
- Feature markers: every `@QFeature` id carried by an Android test before this pass is still carried by one (77 ids across both portals). `forms/FormsLibraryTest.kt`, `forms/FormAuthoringTest.kt` and `forms/WorkbookTest.kt` keep their role cases because those carry feature markers.
- The four source-text guards of the owner's control rules, `ui/FormPrimitivesRuleTest.kt`, `ui/StaticControlsSourceTest.kt`, `ui/StaticCheckboxSourceTest.kt` and `ui/ProgressIndicatorSourceTest.kt`, stay as four classes. Folding them saves three small classes of compile time, and the merge needs one source-root helper in place of three different ones, which cannot be compiled here.
- Instrumented: no class of this portal's own went. The shot boards are owner-mandated, and this pass did not review them for duplicate shots; the classes named by `android-emulator.yml`, `design-fidelity.yml`, `scripts/ci/interview_device.sh` and `android/scripts/stack-proof.sh` stay whole; each package the emulator's "Run the UI test packages" step runs (`ui`, `questionnaire`, `forms`, `explorer`, `language`) still holds a test. The `transcript` package that step also runs has held no instrumented test since the first pass.

### App JVM unit tests

Deleted, 19 files and 44 tests:

- `ManifestStreamTest.kt` (3): ManifestStream.kt is pinned identical in both portals by shared/android-common.sha256; designer-portal's data/ManifestStreamTest holds these three cases plus two.
- `ScreenRestoreTest.kt` (2): Which screen reopens after process death is navigation state; deleted in both portals.
- `data/PickerLookupBenchmarkTest.kt` (1): A typed term and load-more reaching the server; ServerSearchTest covers the same paging and search.
- `data/PlaceSearchBiasTest.kt` (1): An edge variant of place-search URL building; designer-portal's PlaceSearchParityTest pins every URL against the web's fixture. Deleted in both portals.
- `data/PlaceSearchParityTest.kt` (2): PlaceSearch.kt is pinned identical in both portals by shared/android-common.sha256 and this file was byte-identical to designer-portal's, against a byte-identical fixture; designer-portal keeps it.
- `data/RecordEditAccessTest.kt` (2): Client copy of the server's FILL_EMPTY edit-access rule; the backend enforces and tests edit access. Deleted in both portals.
- `data/RequestGateTest.kt` (3): RequestGate.kt is pinned identical in both portals by shared/android-common.sha256; designer-portal's RequestGateTest holds the same three cases.
- `data/StandardValuesParityTest.kt` (3): StandardValues.kt, standard_values.json and shared/standard-values-vectors.json are identical in both portals and this file was byte-identical to designer-portal's, which keeps it.
- `data/ToolScopeParityTest.kt` (1): ToolArtisans.kt is pinned identical in both portals and this file was byte-identical to designer-portal's, against the same shared/tool-scope-vectors.json; designer-portal keeps it.
- `data/TranscriptInsightsDtoTest.kt` (1): One decode of a hand-written insight answer with ignoreUnknownKeys; framework behaviour. Deleted in both portals.
- `data/WeeklyDigestPreferenceTest.kt` (1): Decode of a preference answer; trivial wire mapping. Deleted in both portals.
- `data/WorkshopMappingCountsTest.kt` (1): One decode of a counts answer; trivial wire mapping.
- `ui/AppSearchTest.kt` (2): Group capping and a client copy of the role menu; UI and a server-enforced rule. Deleted in both portals.
- `ui/ContentAdminTest.kt` (1): Client copy of the server's content-admin set; the backend tests the set.
- `ui/DataSearchRulesTest.kt` (3): Result routing and a decode tolerance; the unified search decode is UnifiedSearchParsingTest. Deleted in both portals.
- `ui/FormAuthoringTest.kt` (7): Client copy of the server's form edit and take or session delete rules per role; the backend refuses and tests them.
- `ui/RecordDangerZoneTest.kt` (2): Client copy of the content-admin delete gate; the backend refuses deletes and tests it. Deleted in both portals.
- `ui/RecordDictationParityTest.kt` (7): Reads MainActivity.kt and the web's TSX forms as text to compare microphone wiring; a source-text test.
- `ui/RecordOpenTest.kt` (1): Client copy of the manager rank the server's PATCH needs; the backend refuses and tests it.

Trimmed, 32 tests from 19 files:

- `data/CraftCatalogueTest.kt` (-1): a matching variant of the search happy path, as in designer-portal. Removed: `free text resolves only to exactly one craft`.
- `data/CrossPortalHandsetTest.kt` (-1): a trivial decode; the consent and the accept body stay. Removed: `theWireShapesDecode`.
- `data/ImageModelsTest.kt` (-2): ignoreUnknownKeys and a route constant. Removed: `theListingParsesWithUnknownFieldsIgnored`; `theRoutePathsAreBareSegmentsUnderModelArtifacts`.
- `data/PhotoMeasureTest.kt` (-1): a resolution variant of the exact-scale case. Removed: `at real handset resolution the rectified length is still exact`.
- `data/QuestionnaireScopeTest.kt` (-1): the empty baseline. Removed: `no scope sends no workshop parameter at all`.
- `data/RefusalSentenceTest.kt` (-2): old-server and shape variants; the server's own sentence and the tray stay. Removed: `an old server's pydantic list names the field it refused`; `a string detail and an object detail still read as before`.
- `ui/AccessRosterTest.kt` (-4): a client copy of the server's grant rule and refusal wording; reaching the last queue page stays. Removed: `an admin cannot offer a tier above their own`; `the master admin may mint anything, highest first`; `the pending refusal reaches the screen instead of HTTP 403 Forbidden`; `a refused person and a suspended person get different answers`.
- `ui/AccountRecoveryCopyTest.kt` (-1): old-server compatibility. Removed: `an older server reads a provider account with no password stamp as password-less`.
- `ui/AddPersonCopyTest.kt` (-3): a client copy of the server's rank rule for account creation, as in designer-portal. Removed: `an admin creates strictly below their own rank and never another admin`; `only the master admin is offered admin, and nobody is offered master admin`; `a professor is offered only the tiers below professor`.
- `ui/CameraStepTest.kt` (-1): a trivial mapping; the shipped cancelled-bind regression stays. Removed: `a_failure_is_no_camera`.
- `ui/PasswordSetupCopyTest.kt` (-1): a boolean read of a server flag. Removed: `only a true flag gates`.
- `ui/PrimitivesTest.kt` (-3): validation the server repeats, input widget behaviour and old-server decode; the verified-code switch stays. Removed: `a code is exactly six ascii digits`; `a pasted or autofilled code fills every box and replaces a half-typed one`; `the status decodes pending and an older server reads as not pending`.
- `ui/QuestionnaireEditRevealTest.kt` (-1): which sections open; UI, as in designer-portal. Removed: `a section the record answers is opened, and its neighbour is not`.
- `ui/RecordProseTest.kt` (-3): a reading variant and the dictation tables; storing, reopening and the corrupt-document case stay. Removed: `only a blocks object is read as a document`; `the closed vocabularies, the calendars, the measurements and the identity numbers are excluded by name`; `recordDictates fails closed on a column nobody has classified`.
- `ui/RecordSwitcherTest.kt` (-1): reads frontend/lib/recordEditHref.ts as text. Removed: `the web declares the same record kinds in the same order`.
- `ui/ReviewFeedbackTest.kt` (-1): old-server decode. Removed: `the new answers decode, and an older server's answers still do`.
- `ui/ReviewMediaCascadeTest.kt` (-1): old-server decode; the queued decision cases stay. Removed: `the wire carries the counts, and an older server's answer still decodes`.
- `ui/TaskReviewTest.kt` (-3): button order, old-server decode and a trivial decode. Removed: `a submission offers approval first and sending back beside it`; `a server that has never heard of the review state still decodes`; `the summary card decodes from the endpoint's own shape`.
- `ui/TranscriptionSettingsTest.kt` (-1): a trivial decode. Removed: `theServerShapeDecodes`.

### Shared-tree unit tests, copied from designer-portal

Deleted, 3 files and 3 tests:

- `explorer/ExplorerOverviewReviewTest.kt` (1): One decode of a hand-written overview answer; trivial wire mapping.
- `explorer/ExplorerSortTest.kt` (1): Decode of the applied sort and offered keys; X1 is still carried by ExplorerLinksTest and ExplorerScreenUiTest.
- `questionnaire/ui/ReadViewRulesTest.kt` (1): Client copy of the server's approve gate; B27 is still carried by QuestionnaireRoutesTest.

Trimmed, 3 tests from 2 files:

- `explorer/ExplorerEngineTest.kt` (-2): conversion fallback variants; X11 stays on the failed-conversion case. Removed: `a conversion answered by a redirect to the stored original keeps the original's name`; `after a broken conversion the original is asked for as the original`.
- `explorer/ExplorerPartsTest.kt` (-1): cell formatting; X6 stays on ExplorerTablesStateTest and the device tests. Removed: `table cells read as text and a csv names its sheet`.

### App instrumented tests, copied from designer-portal

Deleted, 2 files and 2 tests:

- `explorer/ReportOptionsSheetUiTest.kt` (1): Counts and a one-tap button on the report sheet; UI. X6 stays on ExplorerScreenUiTest and ExplorerTablesStateTest. Deleted in both portals.
- `questionnaire/ReviewScreenUiTest.kt` (1): The review screen's summary on a device; UI, and InterviewShotsTest still draws the review and carries Q6. Deleted in both portals.
