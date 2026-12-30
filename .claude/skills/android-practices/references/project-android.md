# Android bindings: documentation-portal

The project-specific half of `android-practices`. The rules are in the skill and are the same in
both portals; the facts below are this app's. The sibling file in designer-portal has the
same sections. Review it when a module, a Gradle file or an Android workflow changes.

Last reviewed: 2026-12-12.

## The app

| | |
|---|---|
| Gradle root | `android/`, project `FieldRepositoryAndroid` |
| Application id and package | `com.fieldrepository.app` |
| Source root | `android/app/src/main/java/com/fieldrepository/app/` |
| SDK levels | `minSdk` 26, `targetSdk` 37, set in `android/app/build.gradle.kts` |
| Plugins and Kotlin | `android/build.gradle.kts` |
| Libraries and the Compose BOM | `android/app/build.gradle.kts` (there is no version catalogue) |
| Version name and code | `appVersionName` and `appVersionCode` in `android/app/build.gradle.kts`; the last published pair in `android/last-published.json` |
| API base URL | `DEFAULT_API_BASE_URL` in `android/app/build.gradle.kts`; a developer override in the ignored `android/local.properties` |
| Cutting a release | `docs/RELEASING.md` |

## Modules and packages

```
android/app/                    the app
  .../app/MainActivity.kt       the activity, navigation (a sealed Screen) and many legacy screens
  .../app/data/                 API interfaces, DTOs (ApiModels.kt), FieldRepository, stores, the
                                outbox (Offline.kt), the sync workers, pure rules
  .../app/ui/                   shared controls and screens; trace/ and richtext/ hold one
                                feature each
  .../app/forms/                the questionnaire forms library and its outbox
  .../app/legacyrecording/      the recorder older takes still use
  .../app/questionnaire/        shared tree: data/, ui/, and portal/ for this app's wiring
  .../app/recording/            shared tree: the recorder and its foreground service
  .../app/transcript/           shared tree: data/, ui/, portal/
  .../app/explorer/             shared tree: the Data screen; data/, ui/, portal/
android/core-imaging/           trace engine, pure Kotlin (package com.offlinetracer.imaging)
android/core-vector/            trace engine, depends on core-imaging
android/core-export/            trace engine, depends on core-imaging and core-vector
android/core-pipeline/          trace engine, exposes the three above
android/core-models/            trace engine's learned models, exposes imaging and pipeline
```

The shared trees are copies. They are edited in designer-portal and copied here by its sync
scripts; never edit one here. Their manifests are `shared/android-questionnaire.sha256`,
`shared/android-transcript.sha256`, `shared/android-explorer.sha256` and
`shared/trace-engine.sha256`. `scripts/sync_trace_engine.py --check` verifies the engine's copy.
Single files outside those trees that are the same in both portals are listed in
`shared/android-common.sha256`; they too are edited in designer-portal, and
`scripts/sync_common.py --manifest shared/android-common.sha256 --check` verifies them here.

## Where the shared pieces are

| Need | Home (under the source root unless a path is given) |
|---|---|
| The API client and its interceptors | `data/ApiClient.kt`, `data/RequestGate.kt` |
| The session token, sealed with the Keystore | `data/TokenStore.kt` |
| Sealing regulated identity data | `data/AadhaarAtRest.kt` |
| The app-wide coroutine scope | `data/AppScope.kt` |
| Capturing a failure without swallowing cancellation | `data/Attempt.kt` |
| The offline outbox and connectivity | `data/Offline.kt` |
| Whether the server answers | `data/ServerReachability.kt` |
| Offline read cache | `data/OfflineReadCache.kt` |
| Atomic file writes | `data/AtomicFiles.kt` |
| Offline dictation: engine, speech packs, recorder, dialogs | `speech/`, a shared tree edited in designer-portal; only `speech/portal/` is this app's |
| Generated names | `data/Naming.kt`, and the `naming` skill |
| Sampled image decoding | `ui/trace/TraceImageDecode.kt` |
| Theme, colours, type | `ui/Theme.kt` |
| The shared button row and its compact width | `ui/ActionRow.kt` |
| The bottom navigation island | `ui/IslandBottomNav.kt` |
| The form controls (toggle, select, date, code field) | `ui/AppToggle.kt`, `ui/SearchableSelect.kt`, `ui/DateTimeFields.kt`, `ui/OtpCode.kt` |

## Background work, as used here

| Work | Mechanism | Code |
|---|---|---|
| Outbox sync | `JobScheduler`: a persisted "soon" job with backoff and a periodic job while anything waits, one pass at a time, the pass running only while its job is bound; a tray pass stops once nothing keeps the app awake | `data/BackgroundSync.kt` (shared), `data/OutboxSyncJobService.kt`, `data/AttendedWork.kt` |
| Notification sync | WorkManager | `data/NotificationSyncWorker.kt` |
| Data screen downloads | WorkManager `CoroutineWorker` in the foreground, type `dataSync` | `explorer/data/ExplorerWorker.kt` |
| Recording | foreground services, type `microphone` | `recording/RecordingService.kt`, `legacyrecording/LegacyRecordingService.kt` |
| Audio playback | a Media3 session service | `ExplorerAudioService` in `explorer/data/ExplorerAudio.kt` |

Both portals sync in the same `JobScheduler` job service; new sync work joins the pass in
`OutboxSyncJobService`. Other new background work here is a WorkManager worker. See `docs/ANDROID_BACKGROUND_DOWNLOADS.md` and `docs/ANDROID_OFFLINE_AUDIT.md`.

## Release build and R8

- `release` does not shrink: there is no `isMinifyEnabled`, no `isShrinkResources` and no
  `proguard-rules.pro` in `android/app/`. The APK ships unshrunk and unobfuscated.
- designer-portal shrinks its release with R8 and keeps a rules file. Turning R8 on here means
  bringing that file over, adjusting the package, and testing the release build on a device
  before it is published.
- `debugSignRelease` is refused on CI by `android/app/build.gradle.kts`.
- The vendored ONNX Runtime AAR, the speech engine AAR and the trace test model are fetched by
  `scripts/ci/fetch_trace_runtime.sh` into `android/app/libs`.

## Tests and CI

| What | Where | Runs in |
|---|---|---|
| JVM tests of the app | `android/app/src/test/` | `:app:testDebugUnitTest`, the Android build workflow |
| JVM tests of the trace engine | `android/core-*/src/test/` | `:core-imaging:test :core-vector:test :core-pipeline:test :core-export:test :core-models:test`, the same workflow |
| Instrumented tests | `android/app/src/androidTest/` | `:app:connectedDebugAndroidTest`, the emulator workflow |
| Parity vectors | files under `shared/`, and `android/app/src/test/resources/` | the JVM tests, against the other portal's checkout |

| Workflow | File | Trigger |
|---|---|---|
| Android build | `.github/workflows/android-build.yml` | pull requests touching `android/`, and after the frontend deploy: compile, JVM tests, lint, debug APK |
| Android emulator smoke | `.github/workflows/android-emulator.yml` | by dispatch: named JVM or device classes, the debug APK and its device tests on an emulator, record saves against a CI backend, the take-interview flow on a phone and a tablet |
| Design fidelity | `.github/workflows/design-fidelity.yml` | Android screens at board size, phone and tablet |
| Publish Android release | `.github/workflows/publish-android.yml` | a version tag: the signed release APK, behind the guards in `docs/RELEASING.md` |

There is no Robolectric dependency and no local Android SDK. Dispatch the emulator workflow with
`unit-tests` or `device-tests` to run only the classes a change touches.

## Layout breakpoints in use

Compact below 600 dp (`CompactBreakpoint` in `ui/ActionRow.kt`, the questionnaire and transcript
screens); two panes from 840 dp (the Data screen). The emulator and fidelity jobs run a phone and
a tablet.

## Where this app does not yet meet the rules

Known gaps. New code follows the rule; it does not copy the gap.

| Rule | State on 2026-12-12 |
|---|---|
| A release build that shrinks | R8 is off: no minify, no resource shrinking, no keep rules |
| `MainActivity.kt` does not grow | 15,271 lines with about 121 top-level composables; `data/FieldRepository.kt` is 3,071 lines; 75 of 367 Kotlin files in the app exceed 400 lines |
| Collect flows with the lifecycle | no `collectAsStateWithLifecycle` anywhere; 13 files call `collectAsState()` |
| Screen state survives process death | no `ViewModel`; state is `remember` (107 files) with `rememberSaveable` in 20 |
| Stable list keys | 21 keyed uses across 22 files with lazy lists |
| `reportFullyDrawn()` | not called |
| Baseline Profile | none: no profile module, no `profileinstaller` dependency |
| `largeHeap` is not a budget | `android:largeHeap="true"` in the manifest |
| Never backed up | `android:allowBackup="false"`; what is excluded is in `android/app/src/main/res/xml/data_extraction_rules.xml` and `backup_rules.xml` |
| Build configuration holds no key | the MapTiler key is a literal in `android/app/build.gradle.kts` |
| One background mechanism | sync is WorkManager here and `JobScheduler` in designer-portal |
| One atomic-write helper | two copies: `data/AtomicFiles.kt` and `questionnaire/data/AtomicFiles.kt` |
| Sampled decoding everywhere | `inSampleSize` appears in one file (`ui/trace/TraceImageDecode.kt`); every other `BitmapFactory` decode is unchecked |
| Capture failures with `attempt { }` | the shared `explorer/` tree still uses `runCatching`; it is edited in its own lane |

## How this file is kept true

| What | Kept true by |
|---|---|
| Modules, tasks and job names | `android/settings.gradle.kts`, `.github/workflows/android-build.yml` and `.github/workflows/android-emulator.yml`, read when this file is reviewed |
| The release build type | `android/app/build.gradle.kts` |
| The gaps table | re-counted when it is reviewed; a row is removed when the gap is closed |

Re-read it when a module is added, a background mechanism changes, or the release build type changes.
