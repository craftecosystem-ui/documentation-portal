---
name: android-practices
description: Practices for the Android app of designer-portal (DesignWorkshop) and documentation-portal (FieldRepository) - Kotlin and Jetpack Compose. Load before ANY work under android/ - a screen, a composable, a repository call, a DTO, the offline outbox, background sync or downloads, a service, the manifest, Gradle files, dependencies, signing, release shrinking and keep rules, a JVM or instrumented test - and before reviewing, debugging or measuring the app (startup, jank, memory, crashes, APK size). Covers where code goes, Compose state and recomposition, coroutines and lifecycle, persistence and offline work, networking and sign-in, R8, startup, bitmaps and memory, accessibility and touch targets, phone and tablet layouts, parity with the web and the other portal, CI jobs and versions. Read engineering-practices first.
---

# Android practices (Kotlin, Compose)

Read `engineering-practices` first; this skill applies its rules to the Android app. The rules
here are the same in both portals. This app's modules, paths, tasks and CI jobs, and where it
does not yet meet a rule, are in `references/project-android.md`. Read both.

| For | Read |
|---|---|
| The house rules this applies | `engineering-practices` |
| This app's modules, paths, Gradle tasks, CI jobs and known gaps | `references/project-android.md` |
| Wording, order and the parity rules with the web | the Android parity section of `field-repo-frontend` |
| File, recording, export and APK names | `naming` |
| A security question or review | `security-audit` |
| Any test | `testing-practices` |

## Where code goes

- `data` holds everything that is not drawn: API interfaces and DTOs, the repository, stores,
  the outbox, sync, and pure rules. Nothing in `data` imports `ui`.
- `ui` holds composables and their state holders, one screen or one control per file. A control
  used by two screens lives at the top of `ui`; a screen's private parts live in its folder.
- A feature tree with its own `data`, `ui` and `portal` folders is a shared tree. The `portal`
  folder is the only part that knows this app; the rest is byte-identical in both portals and is
  never edited in the copy.
- The `core-*` modules are the trace engine: pure Kotlin on the JVM, no Android import, shared
  with the other portal. App code does not go there.
- `MainActivity.kt` wires the app and owns navigation. It does not grow: a new screen, dialog or
  helper is a new file under `ui` or `data`, and a block you touch there moves out with the change.
- A rule both clients compute (a title, a scope, a completeness score, a file name) is a pure
  function in `data`, mirrors the web's function of the same name, and is held to it by a vector
  file under `shared/`.

## Compose state

- State lives at the lowest composable that needs it. Hoist to the nearest common parent, pass
  the value down and the event up. A composable that both owns state and draws it is split when
  a second caller appears.
- `remember` for what may be lost on leaving the screen; `rememberSaveable` for what a person
  typed or chose. The activity handles configuration changes itself, so rotation keeps
  remembered state, but process death does not: the open screen and any unsent input must
  survive it.
- Screen state with rules is a state-holder class marked `@Stable`, created once with
  `remember` at the screen root, never rebuilt on recomposition.
- Never copy a parameter into state. Derive it while composing; use `derivedStateOf` only when
  the inputs change more often than the result.
- One source of truth per value. App-wide signals are a `StateFlow` owned by an object in
  `data`; screens read them and never mirror them.
- Collect a flow in UI with `collectAsStateWithLifecycle()`, so collection stops with the
  screen. Do not add a new `collectAsState()`.

## Stability and recomposition

- Parameters are immutable values: `val` properties, read-only collections, no `var` in a class
  passed to a composable. Mark a UI model `@Immutable` when the compiler cannot prove it.
- Pass lambdas that capture stable values. Read fast-changing state (scroll, drag, progress,
  playback position) inside the lambda or the layout and draw phases, not in the composable body.
- Every lazy list gives `key` a stable id from the record, never the index.
- No work in composition: no I/O, no decoding, no sorting of a full list, no object allocation in
  a draw lambda. Compute in a state holder or behind `remember` with the right keys.
- Side effects go in `LaunchedEffect` (keyed on what restarts them), `DisposableEffect` (paired
  with its cleanup) or an event handler. Never launch from the composable body.
- Measure before optimising. A recomposition fix is justified by a trace or the layout
  inspector's counts, not by reading.

## Coroutines and lifecycle

- Never `GlobalScope`, and never `runBlocking` on the main thread.
- Work tied to a screen runs in `rememberCoroutineScope()` or `LaunchedEffect` and is cancelled
  with it. Work that must outlive the screen (a save, an upload, a sync pass) runs in the
  app-wide scope or a scheduled job, never in a screen's scope.
- The function that blocks chooses the dispatcher: disk and network in `Dispatchers.IO`, CPU
  work (decoding, image maths, parsing large payloads) in `Dispatchers.Default`. A suspend
  function is safe to call from the main thread; callers do not wrap it.
- Always rethrow `CancellationException`. Capture a failure with `attempt { }`, which lets
  cancellation through; a broad `catch` around suspend code catches `CancellationException` first
  and rethrows it. `runCatching` is kept only where the block awaits another job or a future,
  whose own cancellation is a failure here, not ours.
- A deliberately ignored result is written `val _ = attempt { }`, and only where failure
  truly changes nothing. A failure a person must act on reaches the screen.
- Shared mutable state is guarded by a `Mutex` or held in a `StateFlow`; file-backed stores take
  their lock for the whole read-modify-write.
- A service, a receiver or a worker does its work in a coroutine and finishes; it holds no
  reference to an activity or a composition.

## Persistence and offline work

- Every save works with no connection. It is queued in the outbox with the account that made
  it, replayed when the network returns, and never replayed under another account.
- Record progress per step: created, each media batch uploaded. A retry resumes; it never
  creates the record again.
- A 409 is a conflict to show. It is never "already saved", and nothing is deleted for it.
- Transient failures (offline, 5xx, 408, 429) stay queued; permanent ones (4xx) are shown with
  the server's reason for the person to resolve.
- Write files atomically: write a sibling, sync, then move over the target. A crash mid-write
  must leave the old file or the new one, never half of each.
- Drafts, the outbox and caches are files under the app's private storage; small settings are
  `SharedPreferences`. Stored JSON decodes with unknown keys ignored, so an older build's file
  still opens after an update and a newer file does not crash an older reader.
- Regulated identity data and the session token are sealed with a key from the Android Keystore.
  They are never written in the clear, never logged, never backed up.
- Background work survives the app being closed: a constrained, unique, retrying job for sync,
  a foreground worker with a notification for a long download. Use the scheduler this app
  already uses for that kind of work (see the bindings); do not add a second mechanism.
- An opened record, transcript or list stays readable offline from its cache, and says it is a
  cached copy.

## Networking and sign-in

- One Retrofit client, built by `ApiClient`, with its interceptors: gateway retry for safe
  requests only, the request gate, the session header, the client clock, redacted logging.
  Never build a second client for the API.
- DTOs are `@Serializable` data classes that mirror the backend's models. `Decimal` fields are
  strings. A DTO changes with the backend model, the web type and the other portal's DTO.
- A request a published build sends keeps working: the server adds, it never renames.
- Retry only what is safe to repeat. A write is retried only when the server makes it idempotent.
- The token is read from `TokenStore` per request. A 401 that ends the session raises the
  session-ended signal once; screens do not handle it themselves.
- Media bytes stream from the content URI straight to a presigned URL. Never buffer a file whole.
- Cleartext traffic stays off. The network security config allows plain HTTP to the emulator and
  loopback only; never commit a widened one.
- Sign-in uses Credential Manager for Google and AppAuth for the other providers. Client ids are
  build configuration, never typed into code.
- Log bodies only in debug, and never a token, a signed URL or personal data at any level.

## R8 and keep rules

- A release build that shrinks is tested as a release build. R8 fails at run time, on a device,
  where the debug build worked.
- Do not copy a library's own consumer rules into the app. Keep only what is specific to this
  app and what a library reaches by name without shipping a rule.
- Anything reached by reflection, by JNI name, by `Class.forName`, by a manifest string or by a
  service loader needs a keep rule in the same change that adds it: serializers of our own DTOs,
  Retrofit interfaces, native bindings, runtime-resolved providers.
- After a change to dependencies or rules, read what R8 removed and kept, and keep the mapping
  file with the release: it is the only way to read a crash.
- Adding a native library changes the APK's size and ABIs. Measure the release APK before and
  after, and ship only the ABIs handsets can load.

## Startup

- `onCreate` does the minimum before `setContent`: no network, no decoding, no large file read on
  the main thread. Anything else starts after the first frame, off the main thread.
- No work at class-load time: an `object` initialiser does nothing heavy.
- Call `reportFullyDrawn()` when the first screen a person can use is on screen, so startup can
  be measured rather than guessed.
- A Baseline Profile covers startup and the main journeys once the module for it exists. It is
  generated on CI, never on a laptop, and is regenerated when those journeys change.
- Models and engines load lazily, on first use, with progress shown.

## Memory and bitmaps

- Never decode an image at full size to show it small. Read the bounds first and decode sampled
  to the target size; load remote and local images in the UI through Coil.
- Recycle a bitmap you created as soon as its pixels are no longer read, and close every stream,
  cursor, retriever and codec in `use` or `finally`.
- Large media is streamed, split or processed in pieces. Nothing holds a whole recording, video
  or export in memory.
- On-device models, cameras and players are released when their screen leaves.
- `largeHeap` is not a budget. A feature that needs it to work is a feature that fails on a
  field handset.

## Accessibility and touch targets

- Every tappable thing is at least 48 dp in both directions, including icon buttons, chips and
  row actions.
- Every icon-only control and every meaningful image has a `contentDescription`; decoration has
  `null`.
- Use `semantics` for what a screen reader cannot infer: role, state description, heading,
  merged rows.
- Layouts hold at 200 % text: no fixed heights around text, no clipped labels, rows wrap.
- Nothing is carried by colour or motion alone. Honour the system's reduced-motion and the app's
  appearance settings.
- Colours and type come from the theme. Never a literal colour in a screen.

## Phone and tablet

- Every screen is built for a phone first and checked on a tablet. Decide layout from the width
  available to the composable (`BoxWithConstraints`), not from the device type.
- Use the breakpoints the app already uses (compact below 600 dp, two panes from 840 dp). Do not
  invent a third.
- Rows of buttons use the shared action row: one centred, two on one line, more stacked on a
  phone.
- Respect insets: system bars, the cut-out, the keyboard. Nothing sits under the bottom
  navigation island.
- Both orientations work, and a rotation loses nothing.

## Parity

- A screen, a field, a permission or a wording on Android exists on the web, and the reverse.
  Ministry and admin surfaces are the exception: web-only by design, and absent here on purpose.
- Android owns wording and information architecture; the web copies its words. Change a label
  here and the web changes in the same batch.
- The other portal's app has the same screen built the same way. A shared tree is edited in its
  owning portal and synced.
- Both clients gate on the same predicate, mirroring the backend's role ladder. The server
  decides; the client only hides what would be refused.

## Tests

`testing-practices` decides whether a test is written at all. When one is needed: a pure rule is
a JVM test, a parity rule adds a row to its vector file under `shared/`, and only what needs a
device is an instrumented test. There is no Robolectric here. All of them run on GitHub Actions;
there is no local Android SDK.

## Versions

- The latest stable AGP, Kotlin, Compose BOM, SDK levels and libraries. Upgrade the lagging side;
  never downgrade.
- Compose artifacts take their version from the BOM. Do not pin one beside it.
- Versions are declared once, in the Gradle files the bindings name. The same version in both
  portals.
- `versionCode` only rises. The version name and code change in one place, in the release batch.
- A vendored binary (an AAR, a model) is fetched by its pinned script with a checksum, never
  committed and never fetched by hand.

## Before you call it done

- Is new code in `ui` or `data`, not in `MainActivity.kt`, and not inside a shared tree's copy?
- Is state hoisted, saved where a person would lose input, and collected with the lifecycle?
- Are list keys stable, and is there no I/O or heavy work in composition?
- Does every coroutine have an owner, the right dispatcher, and cancellation left intact?
- Does the save work offline, resume without duplicating, and stay with its account?
- Does anything reached by name have a keep rule?
- Is every target 48 dp, described, and intact at 200 % text, on a phone and a tablet?
- Does the web have the same feature and words, and the other portal the same code?
- Is every version the latest, and is there no comment in the change?

## How this skill is kept true

| What | Kept true by |
|---|---|
| The build, the JVM tests and lint | the Android build workflow named in `references/project-android.md` |
| Device behaviour on a phone and a tablet | the emulator workflow named there |
| Screens against their approved boards | the Design fidelity workflow |
| Shared trees and shared vectors | the manifests under `shared/` and the parity jobs in Checks |
| No comments | `scripts/tools/strip_comments.py --check` |
| Where this app falls short of a rule | the gaps list in `references/project-android.md` |

Re-read it when the app gains a module, a background mechanism, a build type or a rule from the owner.
