# Android app quality audit (documentation-portal `android/`)

A dated snapshot of 2026-12-13, taken on `integration/release-fr` at `4d62e888` and written on the
`quality/android` branch after its fixes. Line numbers are those of the commit that adds this file.
The same audit of designer-portal is in its own `docs/quality/android.md`; findings that span both
portals are written into both.

Yardstick: `engineering-practices` (science-behind-craft) and current Android practice. That covers
Compose state hoisting and stability, `remember` and `derivedStateOf`, effect keys, coroutine
scopes and dispatchers, lifecycle-aware collection, main-thread work, bitmaps, R8, accessibility
(labels and 48dp targets), tablet layouts and parity with the web client. Ministry and admin
surfaces are web-only by design and are not counted as gaps.

Out of scope for fixes, and reported only:
- the trace engine (`core-imaging`, `core-pipeline`, `core-export`, `core-models`, `core-vector`) and the app's trace screens (`ui/trace/`);
- the data explorer (`explorer/`);
- every file pinned in a `shared/android-*.sha256` manifest (`questionnaire/data`, `questionnaire/ui`, `recording/` and `transcript/`, byte-identical in both portals);
- `build.gradle.kts`, the manifest and the R8 configuration, which the Android performance lane owns.

## How it was measured

There is no Android SDK on the audit machine, so the app module was not compiled locally. The
evidence below is static.

| Check | Method | Result |
|---|---|---|
| Compiler warnings | `w:` lines of four recent green "Android build" runs (`main` and sibling branches; Kotlin compiles incrementally, so each run lists only the files it recompiled), each re-located in this tree | about 60 in `app/src/main`: 23 unnecessary `!!`, 13 unnecessary `?.`, 4 redundant `else`, 3 unused expressions, 3 redundant casts, 2 Elvis that never takes the right side, plus the deprecations in M-9 |
| Unused imports | every non-wildcard import whose simple name never appears again in its file; operator names (`getValue`, `setValue`, `componentN`, `plus` and so on) never counted | 137 found; 65 removed (F-1), 72 left in excluded trees (L-12) |
| Dead private declarations | every `private` function, property, class or object whose name occurs nowhere else in its file, repeated after each removal | 2, both removed (F-1) |
| Accessibility | every icon button and FAB, checked for a label (`contentDescription`, a `Text` child or `semantics`) and for a size under 48dp; every `contentDescription = null` near a click handler read by hand | no unlabelled control; 5 small targets outside the explorer (M-8) |
| Size | line counts per file; length of every `@Composable` body | see H-2 |
| Patterns | counts of `runCatching`, `catch`, `collectAsState`, `LaunchedEffect(Unit)`, `Color(0x…)`, `Text("…")`, `BitmapFactory`, `recycle()`, `Dispatchers.IO`, `screenWidthDp`, reflection | quoted in the findings |
| Cross-portal | every Kotlin file outside the manifest trees compared with its designer-portal twin after replacing the package name | 42 identical, 60 more at least 80% identical (H-3) |
| Source-text tests | for each changed file, every string literal of every test that names it: was it in the file before the change and gone after? | none |

## Findings, ranked

Severity: **High** is a security gap or a cost paid on every change. **Medium** has a concrete
consequence for users, privacy or the merge of the two portals. **Low** is hygiene.

| # | Severity | Where | Finding | Status |
|---|---|---|---|---|
| H-1 | High | `android/app/src/main/java/com/fieldrepository/app/data/TokenStore.kt:49-65` | `setToken` stores the session token in plain `SharedPreferences` (`KEY_TOKEN`, line 60) whenever `KeystoreTokenSealer.seal` returns null. That happens when the Keystore is unavailable or the key cannot be created (`seal`, line 120). The fallback is silent, and `getToken` (line 29) keeps reading the plain key. | Fixed on `fix/android-findings` (e5300037). The token is never written unsealed: when the Keystore cannot seal it, it is held in memory for this process only and the banner stack says the sign-in ends when the app closes; a token an older build left in the clear is sealed, or moved to memory and deleted from disk, on first read; sign-out and expiry clear every copy. `TokenStoreSealingTest` now pins that rule. |
| H-2 | High | `MainActivity.kt` (15,197 lines) | `MainActivity.kt` holds 117 composables and much of the app. `HomeScreen` alone is 1,198 lines (`MainActivity.kt:1436`), `QuestionnaireForm` 1,079 (`:11860`), `ProcessForm` 579 (`:7605`), `ToolForm` 575 (`:6910`), `ArtisanForm` 562 (`:5729`) and `RepositoryApp` 416 (`:882`). Across the app, 70 of 834 composables exceed 150 lines and 20 exceed 300; outside `MainActivity.kt` the largest is `ui/LocationFields.kt` `LocationFieldsSection` (598). Every change to any screen touches the same file, and the compiler recompiles all of it. | Open. A split by screen into `ui/<feature>/` files is a restructuring with its own review; the record forms are the natural first cut. |
| H-3 | High | 102 files in both portals | Outside the manifest-synced trees, 42 Kotlin files are byte-identical to their designer-portal twins once the package is renamed (6,417 lines). The largest: `data/Naming.kt` (608), `data/ScanDispatch.kt`, `data/CraftCatalogueCache.kt`, `ui/IndiaOutline.kt`, `ui/CraftPicker.kt`, `ui/CoverageMapCanvas.kt`. Another 60 are at least 80% identical line by line. Among them: `ui/richtext/RichTextOps.kt` (0.99) and `ui/richtext/RichTextToolbar.kt` (1.00) against designer-portal's `ui/designworkshop/`, `ui/IslandBottomNav.kt` (1.00), `ui/AppSearch.kt`, `ui/ApiKeysScreen.kt`, `ui/DateTimeFields.kt`, `data/TokenStore.kt` (0.96) and `ui/MapScreen.kt` (0.95). The two `MainActivity.kt` files share 181 top-level function names. Nothing keeps these copies equal, so a fix in one portal silently misses the other. | Partly fixed on `fix/android-findings` (0b36bb55). `shared/android-common.sha256` pins the 54 files that are now the same (11 converged first), kept equal by `scripts/sync_common.py`. The rest differ for real reasons (the repository class, portal identity, designer-portal-only features) or need a feature port; they are listed in the lane report. |
| M-4 | Medium | 950 `runCatching` blocks; e.g. `MainActivity.kt:7652`, `:9077`; filter at `MainActivity.kt:1551` | `runCatching` around a suspend call also catches `CancellationException`. When a screen leaves composition mid-request, its `onFailure` runs and reports an error. The app hides this by matching the words "left the composition" and "was cancelled" in the message text, in `showMessage`. That is fragile. | Fixed on `fix/android-findings` (5a33c61e). `attempt { }` (`data/Attempt.kt`) rethrows `CancellationException` and replaces `runCatching` across the app outside `explorer/`; `runCatching` stays only where a block awaits another job's `Deferred` or a camera future. The message-text filter is gone. |
| M-5 | Medium | whole app | There is no `ViewModel`. State lives in composables (`remember`/`rememberSaveable`) and survives a configuration change only where it is saveable. There are 44 `collectAsState()` calls and no `collectAsStateWithLifecycle`, although `lifecycle-runtime-compose` is already a dependency (`android/app/build.gradle.kts:191`). So flows keep being collected while the app is in the background. | Open. Moving `collectAsState()` to `collectAsStateWithLifecycle()` is mechanical. Screen state holders are part of the H-2 split. |
| M-6 | Medium | `data/BackgroundSync.kt`; `data/NotificationSyncWorker.kt` | Background sync used WorkManager here and `JobScheduler` in designer-portal (`data/BackgroundSync.kt`). The two portals therefore retried, backed off and survived reboots differently for the same outbox. | Fixed. Both portals now drain the outbox in a `JobScheduler` job service: the shared `data/BackgroundSync.kt` (`DrainJobService`) owns scheduling, the one-pass-at-a-time rule and the job's lifecycle, and each portal's `data/OutboxSyncJobService.kt` holds its pass. WorkManager was not the common ground: it can run a worker in the app's own process with no job behind it (its in-process scheduler, also after the reschedule it runs when the app is swiped from Recents), and Android froze the Field app's worker there mid-transfer. WorkManager stays for downloads and notification sync. |
| M-7 | Medium | `android/app/src/main/AndroidManifest.xml:21`, `:26`; `res/xml/data_extraction_rules.xml`; `android/app/build.gradle.kts:68`, `:99` | `allowBackup="false"` and `largeHeap="true"`. The auth preferences, staged objects, the WorkManager database, drafts, captures, transcripts, recordings and the outbox are excluded from cloud backup and device transfer. The MapTiler key is a literal `buildConfigField` rather than a Gradle property or CI secret. The release build type sets neither `isMinifyEnabled` nor `isShrinkResources`, so the release APK is neither shrunk nor obfuscated (designer-portal's is). | Report only: the manifest, backup rules and build file belong to the Android performance lane. |
| M-8 | Medium | `ui/richtext/RichTextEditor.kt:668`, `:679`, `:687` (30dp); `ui/ProviderOrderPanel.kt:515` (40dp); `ui/DataUnifiedSearch.kt:312` (44dp); 6 more at 44dp in `explorer/ui/` | Icon buttons smaller than the 48dp touch target. The three photograph controls of the rich text editor (Narrower, Wider, Remove) sit side by side at 30dp, with the destructive one next to a harmless one. Designer-portal fixed the same row (its UX audit of 2026-10-16, item DA-24): 48dp each, with Remove set apart. | Open. A layout change, so it needs a Design fidelity screenshot. The editor row is the quickest parity fix in this list. |
| M-9 | Medium | `MainActivity.kt:2012`, `:3610`, `:8605`; `ui/TwoStepVerificationScreen.kt:204`; `ui/UserSignInStatus.kt:10`; `ui/WorkshopOptions.kt:14` | Deprecated APIs still in use: `Icons.Filled.OpenInNew` (use `Icons.AutoMirrored.Filled.OpenInNew`, as designer-portal does), the `Locale(String, String)` constructor (use `Locale.of`, or `Locale.forLanguageTag("en-IN")`), and `LocalClipboardManager` (use `LocalClipboard`, which is suspend-based). The last `BasicTextField(TextFieldValue)` is gone (F-3). | Open. |
| M-10 | Medium | whole app | There are no tablet layouts beyond a grid column count (`MainActivity.kt:2919`, 600 and 840dp). There is no `WindowSizeClass` or `currentWindowAdaptiveInfo`. Forms and lists stretch to the full width of a tablet. | Open. |
| L-11 | Low | `app/src/main` | About 60 compiler warnings (see "How it was measured"). Among them is an expression statement left over from removing comments, a bare `Unit` at `MainActivity.kt:8701`. | Open. Each is a one-token change, but the list comes from other runs' logs. It is safest done against one full `compileDebugKotlin` log of this tree. |
| L-12 | Low | `explorer/` (59), `questionnaire/ui/` (11), `ui/trace/` (2) | Unused imports left in trees this lane may not edit. The `questionnaire/ui` ones must be removed in both portals and their manifest regenerated with `scripts/questionnaire_android.py`. | Open. |
| L-13 | Low | 0 `stringResource`, 986 `Text("…")` | Every user-facing string is a literal in code, so the app has no localisation path, and copy shared with the web lives in two places. `shared/strings/transcript.json` shows the pattern that works. | Open. |
| L-14 | Low | `ui/richtext/RichTextEditor.kt:100-105`, `:116`; `ui/WalkthroughJourney.kt` (12 `.sp`), `ui/PasswordGate.kt` (7), `ui/AccountRecovery.kt` (7); `Color(0x…)` in `ui/DataUnifiedSearch.kt` (5), `ui/FieldProgress.kt` (2) | Type sizes and colours written as literals outside `ui/Theme.kt`, so they ignore the theme. The rich text editor sizes headings with raw 22, 19, 17 and 15 sp, where designer-portal's editor uses the type scale (`headlineSmall`, `titleLarge`, `titleMedium`, `bodyLarge`). (`ui/OidcProviderMarks.kt` holds brand colours, which is correct.) | Open. |
| L-15 | Low | `MainActivity.kt:5649`, `:5651`, `:6044`, `:6709` | Raw control characters (U+0001 and U+0000) inside string literals, used as field separators. They are invisible in review and make text tools treat the file as binary. | Open. Write them as `\u0001` and `\u0000`; the strings are unchanged. |
| L-16 | Low | `ui/LocationCapture.kt:300`, `:301` | Exceptions swallowed by empty `catch` blocks when a location provider refuses updates. The reason is sound (a revoked permission, a missing provider), but nothing records it. `ui/ServerSearch.kt:222` shows the right shape: rethrow `CancellationException`, then ignore. | Open. |
| L-17 | Low | `ui/SearchableSelect.kt:534` | A `LazyColumn` `items` call with no `key`. Scroll position and item state follow the index when the filter changes. | Open. |
| I-18 | Info | parity with the web client | Ministry and admin surfaces are web-only by design. The weekly digest page (`frontend/app/(protected)/digest/[id]`) has no Android reader here, and unlike designer-portal there is no on/off switch either. The web guide corresponds to the app's walkthrough, and "sent back" records are reachable through review feedback (`ui/ReviewFeedback.kt`). | Recorded. |

What is already right: decoded bitmaps are recycled on the trace decode paths; disk and network
work sits on `Dispatchers.IO` (97 call sites); there is no `GlobalScope`. Cleartext traffic is off
behind a network security config. Location and recorder listeners are removed on dispose or
cancellation. Every icon-only button found has a label.

## Fixed on `quality/android`

| # | Commit | What |
|---|---|---|
| F-1 | `01b2f6bc` | Removed 65 imports nothing in their files uses, across 26 files, and 2 private declarations nothing calls: the unreachable `QuestionnaireV2Builder` screen and `uploadMeasurement`. These are deletions only. |
| F-3 | `4f81e8e6` | The rich text editor moved to the `TextFieldState` text field (next section). |

## The rich text editor on `TextFieldState`

`ui/richtext/RichTextEditor.kt` was the app's last caller of
`BasicTextField(value: TextFieldValue, onValueChange)`, which Compose Foundation 1.13.1
(compose BOM 2026.12.00) deprecates. The change is the same as designer-portal's; the shared helper
block (`BlockField`, `BlockSpans`, `FieldSeen`, `carry`) is identical in both editors.

**How it works now.**
- Each block keeps a `BlockField`: a `TextFieldState`, the last text and selection the editor knows about (`seen`), and the styled text last shown (`shown`).
- User edits reach the document through two paths:
  - **An `InputTransformation`**, which runs synchronously for every user change to text or selection, as `onValueChange` did. It diffs against `seen` and calls the same `onTextEdit` and `onSelectionChanged` handlers as before.
  - **A `snapshotFlow` observer on the state**, which catches changes that bypass input transformations. The case that matters is the field's own Ctrl+Z, which Foundation applies with `editWithNoSideEffects`.

  Both paths go through `BlockField.userChange`, so a change is reported once.
- Programmatic updates (`BlockField.show`) set `seen` first, so they are never reported back as edits.
- The block's marks are drawn by one `OutputTransformation` per block, which reads the styled text from a snapshot property set in a `SideEffect`. It is one instance for the block's lifetime for a reason. A new transformation per keystroke would rebuild `TransformedTextFieldState`, and Foundation restarts the input session when that changes. That would break IME composition, autocorrect and transliteration keyboards.

**Behaviour kept.**
- The document model, undo and redo, input rules, list indentation and Enter, Backspace and Tab handling.
- Dictation, image blocks and the callbacks `onChange` and `onError`.
- A mark toggled on a selected range still collapses the visible selection to the caret.
- No sync happens while the IME is composing.

**Behaviour changed, deliberately.**
- The first keystroke after an undo, a redo or an outside value change is no longer dropped. Before, `fieldValues.clear()` left the field with no previous value, so that keystroke was taken for a cursor move and never reached the document.
- Marks stay drawn while the IME composes a word; before, the block went plain until the word was committed.

**Risks.**
- An IME change to the composing region alone is no longer reported as a selection change. This matters only if the document's selection had drifted from the field's.
- Programmatic re-shows now enter the field's own undo history, so a hardware Ctrl+Z can step through them. The toolbar's undo is separate and unchanged.
- The styled drawing relies on `ComposeFoundationFlags.isBasicTextFieldStyledTextEnabled`, which defaults to true. With it off, `addStyle` from an output transformation still works through the older path.
- No test types into the editor. `QuestionnaireSessionUiTest.anAnswerIsWrittenInTheRichAnswerBox` runs only in the emulator workflow, and only proves that focus brings up the toolbar.

**Verified so far.** The new declarations and the block row were compiled verbatim, with no
warnings, in a scratch JVM project. It used `foundation-jvmstubs` 1.13.1 and the Kotlin and Compose
compiler plugins 2.5.0. The app module itself was not compiled.

## What proves it on CI

Pushing `quality/android` runs nothing. Two workflows prove it, through a pull request that touches
`android/**` or a manual dispatch:
- **"Android build"** (`.github/workflows/android-build.yml`, job `build`): the steps "Compile Kotlin (debug)" (`:app:compileDebugKotlin`), "Unit tests" (`:app:testDebugUnitTest` and the core modules) and "Assemble the debug APK and the production journey" (`:app:assembleDebug :e2e:assembleDebug`, so a change to the journey in `android/e2e` compiles on the pull request).
- **"Android emulator"** (`.github/workflows/android-emulator.yml`): dispatched with `device-tests` set to `com.fieldrepository.app.questionnaire.QuestionnaireSessionUiTest`, it runs the one instrumented test that opens the editor.

## How this document is kept true

This is a snapshot, not a living register. When a finding is fixed, mark its row with the commit
in the same change. To refresh the whole audit, re-run the checks in "How it was measured" on a
clean tree; the counts are only valid for the commit named at the top. Line numbers rot, so prefer
the symbol names given in each row.
