# Media pipeline — how a photo, clip or video gets from the field into the repository

Field capture happens on bad networks. A researcher standing in a workshop in a village has a
2G-ish uplink, a phone full of 12 MP photos and 4K video, and no patience for a save button that
spins for four minutes. Every tactic in this document exists to make that situation work, and to
make sure that when it *doesn't* work nothing is silently lost or silently left behind.

Both clients — the Android app and the web app — talk to the **same** API and push bytes **straight
to object storage**, never through the API. This document is the single description of that pipeline
and of every trick either client plays.

- Android: `android/app/src/main/java/com/fieldrepository/app/`
- Web: `frontend/lib/media.ts`, `frontend/lib/partUploads.ts`, `frontend/lib/uploads.tsx`, `frontend/components/forms/MediaCaptureField.tsx`
- API: `backend/app/api/routes/media.py`, `backend/app/services/s3.py`

**Scope.** This document ends where the bytes land. What happens to an audio or video file *after*
it is stored — the provider chain, its failover semantics and the queue's cooldown — is
[ARCHITECTURE.md §6](ARCHITECTURE.md), and the Scribe v3 + Gemini turn pipeline that follows is
[TRANSCRIPT_PIPELINE.md](TRANSCRIPT_PIPELINE.md).

**The one thing an upload decides about transcription (0.0.10).** Every audio or video file carries
its own **Transcribe and translate** box at upload, on the web and on Android, plus a batch toggle.
The box travels as `processingRequests: ["TRANSCRIPTION"]` on `POST /api/media/complete`, and the
server stores the choice on the row (`MediaFile.transcribeRequested`, `transcribeRequestSource`,
`transcribeRequestedAt`). A complete without it queues nothing. When a master admin has switched on
"all new videos" or "all new audio", clients read `GET /settings/transcription/upload-policy` and show
the box ticked and locked with a short note. The outbox keeps the choice per file, so a clip saved
offline is queued the way it was ticked.

> **Citations are by symbol name, not by line number.** They used to be by line — `MainActivity.kt:1629`,
> `FieldRepository.kt:677` — and every one of them had silently drifted by 60 to 170 lines within a
> few weeks, while still looking precise. `grep -n "fun preuploadObject"` is one keystroke longer and
> cannot rot. `docs/tools/check-docs.mjs` reports any document that still pins line numbers.
> Note that `MainActivity.kt` contains a NUL byte, so plain `grep` finds nothing in it — use
> `grep -a`.

---

## 1. The server contract

```
POST   /api/media/presign                  -> { uploadUrl, objectKey, bucket, headers, publicUrl }
POST   /api/media/multipart/create         -> { objectKey, uploadId, bucket, partSize, partCount }
POST   /api/media/multipart/presign-parts  -> { urls: { "1": …, "2": … } }
POST   /api/media/multipart/complete       -> { objectKey, bucket, publicUrl }
POST   /api/media/multipart/abort          -> { aborted: true }
POST   /api/media/complete                 -> the created MediaFile row
DELETE /api/media/object?objectKey=…       -> 204 (staged object that was never linked)
```

Four properties of that contract the clients lean on hard:

| Property | Where | Why it matters |
| --- | --- | --- |
| **`/complete` is idempotent on `objectKey`** | `media.py` → `complete_media_upload`; `MediaFile.objectKey` is `@unique` | The key embeds the uploader id + a per-upload uuid, so a row already present for a key *is* this upload. A retried finish returns the existing row instead of a 500 `UniqueViolationError` — this is what makes retrying `/complete` safe rather than duplicating records. |
| **Every object lives under `media/<user_id>/`** | `s3.py` → `make_object_key` | Ownership is a prefix check, so `/media/object` can delete *your* staged uploads and nothing else. |
| **`originalFilename` is independent of `objectKey`** | `media.py` → `complete_media_upload` | The displayed name is applied at `/complete`. A file can therefore be uploaded under a provisional key long before its final, nomenclature-correct name is known. This is the whole basis of eager uploading. |
| **`/media/object` refuses attached objects (409)** | `media.py` → `delete_staged_object` | An orphan sweeper can never delete an object that a record now points at. |

`MediaCompleteRequest` also accepts a free-form `checksum` (`backend/app/schemas/media.py`).

```mermaid
%%{init: {"theme":"base","fontFamily":"Inter, ui-sans-serif, system-ui, -apple-system, Segoe UI, Roboto, Helvetica, Arial, sans-serif","themeVariables":{"fontSize":"15px","primaryColor":"#F2E9FE","primaryTextColor":"#1E1B2E","primaryBorderColor":"#9148D2","secondaryColor":"#FAEECD","secondaryTextColor":"#1E1B2E","secondaryBorderColor":"#CD9200","tertiaryColor":"#F3F1FA","tertiaryTextColor":"#1E1B2E","tertiaryBorderColor":"#A7A3BC","mainBkg":"#F2E9FE","nodeBorder":"#9148D2","nodeTextColor":"#1E1B2E","lineColor":"#AA69E9","textColor":"#857F9E","edgeLabelBackground":"#F9F5FF","clusterBkg":"#F9F5FF","clusterBorder":"#D6B6FB","titleColor":"#762CB1","noteBkgColor":"#FAEECD","noteTextColor":"#1E1B2E","noteBorderColor":"#CD9200","actorBkg":"#F2E9FE","actorBorder":"#9148D2","actorTextColor":"#1E1B2E","actorLineColor":"#AA69E9","signalColor":"#AA69E9","signalTextColor":"#857F9E","labelBoxBkgColor":"#F2E9FE","labelBoxBorderColor":"#9148D2","labelTextColor":"#1E1B2E","loopTextColor":"#857F9E","activationBkgColor":"#E7D5FE","activationBorderColor":"#9148D2","sequenceNumberColor":"#FFFFFF","transitionColor":"#AA69E9","transitionLabelColor":"#857F9E","stateLabelColor":"#1E1B2E","stateBkg":"#F2E9FE","compositeBackground":"#F9F5FF","compositeTitleBackground":"#F2E9FE","attributeBackgroundColorOdd":"#FFFFFF","attributeBackgroundColorEven":"#F9F5FF","relationColor":"#AA69E9","relationLabelBackground":"#F9F5FF","relationLabelColor":"#1E1B2E"}}}%%
sequenceDiagram
  autonumber
  participant C as Client
  participant API as FastAPI
  participant S3 as S3
  participant DB as PostgreSQL

  Note over C: file attached — typing has not finished
  C->>API: POST /media/presign
  API->>API: make_object_key → media/{user id}/{uuid}/{name}
  API-->>C: uploadUrl (15 min) + objectKey
  C->>C: write objectKey to the staged journal BEFORE the first byte
  C->>S3: streamed PUT (or multipart above 16 MiB)
  S3-->>C: 200

  Note over C: …minutes later, Save is pressed
  C->>API: POST /media/complete { objectKey, originalFilename, checksum }
  API->>DB: upsert on objectKey — idempotent
  API->>DB: MediaProcessingJob, when requested
  API-->>C: MediaFile row
  C->>C: drop the journal entry
```

**Presign lifetimes:** whole-object PUT **15 minutes**, multipart part **1 hour**
(`ExpiresIn` in `s3.py`). Both clients re-presign a part that 403s mid-transfer, and the web
re-presigns per attempt for whole objects.

`s3.py` also has `presign_get_url` — used for APK release downloads (`app_release.py`) and, since the
private media storage of 0.0.15, for media reads while `MEDIA_PRESIGNED_READS` is on, which is its
default (`backend/app/services/records.py`). It was the building block of the P0 fix in
[SECURITY.md](SECURITY.md).

---

### 1.1 Interview takes: the upload intent, and what a discard does to it

An interview take (`linkedRecordType: "questionnaire_session"`) is signed against an upload intent,
one `MediaUploadIntent` row per `clientClipKey` (`backend/app/questionnaire/recordings.py`). The
intent holds the object key, the uploader, the session and, above the multipart threshold, the
storage upload id; `GET /api/media/uploads/{clientClipKey}` reads it back, so a resumed take sends
only its missing parts. `POST /api/media/complete` closes it (`closedAt`, with the new
`mediaFileId`). An open intent lives 30 days (`INTENT_TTL`), and while one is open and unexpired its
session cannot be deleted (`HAS_RECORDINGS` in `delete_session`), because the take may still be on
its way.

Discarding a take that has not landed, from the outbox tray on Android or on the web, sends
`POST /api/media/uploads/abandon` with `{"clientClipKey": "…"}` (`recordings.abandon`). Only the
person who started the upload or a content admin may: the intent row decides, and a clip the server
does not know is refused (404). The call closes the intent with no `mediaFileId` and aborts the
storage multipart upload if one is open, so the discarded take no longer holds its session. An
intent that is already closed or has expired is left as it is, and the call still succeeds
(`"abandoned": false`). Once abandoned, the clip key is refused by presign, multipart create and
complete (404), so a copy of the take still queued somewhere cannot land after it was discarded.

On the device the discard is local and immediate: the take's file is deleted and the take leaves the
queue. The abandon is its own outbox step (`ABANDON` on Android, `abandon` on the web) that carries
only the clip key. It is sent straight away when the phone or browser is online and on a later pass
when it is not, and it never holds up or undoes the discard. Only a 404, 409, 410 or 422 settles the
step as well as a success does. Anything else, a 401 or 403 from an expired sign-in included, leaves
it waiting, and it is sent again on a pass after the person signs back in. On Android a 401 or 403 is
also kept on the waiting step (`DiscardRefused`, `SessionUnit.refusedDiscards`): the tray lists it as
"A take you discarded" with the reason and Send again, and without Discard, because dropping the step
would leave the server's intent open. A take whose session never
reached the server has no intent, so nothing is sent for it.

A session that still has a take, answers or the finish waiting on the phone or in the browser is not
merged or deleted from there. The menu entry stays, opens one line, "Send this session's takes and
answers first, then merge." (or "then delete."), and offers Open uploads, which also starts a send.
A waiting abandon does not hold a merge: the merge moves the intent to the target session, and the
step carries only the clip key, so a later pass sends it whether the session was merged, deleted or
neither (`hasUnsent` in `frontend/lib/questionnaire/queue.ts` on the web). The server does refuse to
delete a session whose intent is open, so on Android a refused abandon holds the delete and the
prompt names it; when takes or answers also wait, the merge and delete prompts name it beside them.
The web tray does not show it. The device keeps the queue for the session until
every step is sent, and only then drops it after a merge or a delete. The waiting steps are not
moved to the target session: queued answers can carry the source session's id in their bodies, and
the other steps (guests, participants, takes, the finish) were queued against the source session's
people and state, so sending first is the safe path.

## 2. Android — the tactics already in place

### 2.1 Eager pre-upload

The single biggest win. The bytes start moving the moment a file is attached, not when the form is
saved, so the transfer overlaps the minutes spent typing.

| Piece | Symbol |
| --- | --- |
| presign + PUT under a provisional key, no record needed | `data/FieldRepository.kt` → `preuploadObject` |
| one uri, progress + failure bookkeeping, on a process-lifetime scope | `MainActivity.kt` → `startEagerUpload` |
| the per-file staging state | `MainActivity.kt` → `MediaCaptureState.stagedDeferred / staged / stagedProgress / stagedFailed` |
| fired for every newly attached uri | `MainActivity.kt` → `MediaStagingEffect` |
| applies the final filename and links the object at save | `FieldRepository.kt` → `completeStaged` |
| a process-lifetime scope, so a transfer survives recomposition | `data/AppScope.kt` → `AppScope.io` |
| the transfer in flight for each uri, what it sent if it gave up, and its hand-over to the save or the outbox | `data/StagedObjects.kt` → `begin / ended / park / adopt / unpark` |

A record can be queued while its file is still pre-uploading, or after the pre-upload has finished.
`FieldRepository.kt` → `queueOfflineEntry` then takes the transfer over in the data layer, so a form only passes
its `OfflineMediaSpec(uri, …)`. `StagedObjects.adopt` cancels the pre-upload, waits for it to stop,
and puts what it had into the queued file's `upload`: the finished object, or the multipart's
upload id and the parts already sent. The drain completes that object or sends only the missing
parts, under the one drain lock, so one file never has two uploads. A pre-upload still in its single
PUT has nothing to carry, so the drain sends the queued copy from the start. The pre-upload's own
coroutine ends cancelled, and a form still waiting on it gets no staged object.

A pre-upload that gives up, offline after its retries or stopped, keeps what it sent: the
multipart's upload id and the parts already landed stay with the file's uri (`StagedObjects.park`)
until the form is saved or the file is dropped. A retry from the tile, a save while online
(`uploadResolved`) and a save that queues the record (`queueOfflineEntry`) all go on from those
parts, and a save that fails again leaves them parked for the queue. A save that had no pre-upload to
take over parks its own parts the same way, so the next save or the queue goes on from them. Removing the file or clearing
the attachments aborts the multipart (`FieldRepository.kt` → `dropPreupload`). The parts are held in memory
only: the form's attachments do not outlive the process either, and the sweep (§2.7) aborts
whatever a dead process left open.

### 2.2 Cleanup of staged-but-unsaved objects

| Situation | Handling |
| --- | --- |
| One attachment removed (`✕`) | await the in-flight transfer, then `deleteStaged`, or abort the parts a pre-upload that gave up had sent (`dropPreupload`) |
| "Clear attachments" | the same, for the whole batch |
| Capture screen left without saving | nothing at once: a finished pre-upload stays kept and one that gave up stays parked, so the form takes either up again if it comes back to the file (`StagedObjects.kept / parked`); the sweep (§2.7) reclaims both once the process is gone |
| A grid-measurement photo re-captured or discarded | same path, per photo |
| `deleteStaged` itself | `FieldRepository.kt` → `deleteStaged` → `DELETE /media/object` |

### 2.3 Multipart above a size threshold, resumed after any interruption

`MULTIPART_THRESHOLD = 16 MiB` (`FieldRepository.kt`). At or under it, one streamed PUT; above it,
`create` -> `presign-parts` -> per-part PUT -> `complete`, and S3 stitches the parts into a single
object so the stored file is still whole (`uploadBytesToS3`, `uploadMultipart`). The server sets the
largest part, 16 MiB (`MULTIPART_PART_SIZE` in `backend/app/api/routes/media.py`). A new record upload
cuts smaller parts than that, because a part cannot be resumed in its middle: 5 MiB, the smallest S3
takes, up to 640 MiB, then a 128th of the file until it reaches the server's size (`partSizeFor` in
`data/PartUploads.kt`). An upload already begun keeps the part size it was saved with. Interview
clips keep the 8 MiB the server's intent names, because the server gives that size back to a phone
that lost its own state.

- **A queued file resumes where it stopped.** The part loop has one home, `data/PartUploads.kt`
  (`sendResumableParts`, `sendMissingParts`), called by the record outbox and by the interview-clip
  outbox (`questionnaire/data/SessionOutbox.kt`). For a queued record file the object key, the
  `uploadId`, the part size and every sent part (its number, ETag and the SHA-256 of its bytes) are
  written onto the queued item (`PendingMedia.upload`) as each part lands (`data/OutboxPartResume.kt`). The next attempt sends
  only the missing parts, then completes.
- **Only three things start a file again from its first byte.** Storage answering 404 to a part,
  because the upload is gone (aborted, or expired by the bucket's lifecycle rule): `PartUploadGone`.
  The file no longer being what was sent, a different size or a sent part whose bytes hash
  differently: `PartSourceChanged`. And `complete` failing three times in a row
  (`PART_COMPLETE_RESTART_AFTER`, the rule the clip outbox already used), because an error from
  `complete` cannot say whether the upload still exists.
- **A file whose bytes landed is never sent twice.** Once the bytes are whole in storage (a single
  PUT that finished, or a multipart that completed) the key is written onto the queued item before
  `/media/complete` is called (`landedUpload`), and the file is marked uploaded on its entry the
  moment `/media/complete` answers (`markMediaUploaded`), not after its batch of three. A pass killed
  between the two sends `/media/complete` again for the same key, and the server answers with the row
  it already made (§1). A `/media/complete` that says the bytes never arrived (409, `X-Upload-Missing`)
  clears the saved key, so the next try uploads the file again.
- Per-part retry with backoff, 3 attempts: `putPart`. Each part is signed when it is sent, and a part
  whose URL has expired (403) is re-signed once without spending one of the three attempts.
- `Content-Type` is deliberately unset on a part — the part presign does not sign it.
- An eager pre-upload (§2.1) keeps its state in memory only. If it fails before anything queues it,
  its parts are kept for the save (§2.1) until the file is removed, which aborts them, and the
  sweep (§2.7) aborts what a dead process left. If its record is queued first, the outbox takes the
  upload over instead.
- The file is streamed for a single PUT (`uploadResolved`); the multipart path holds one part in
  memory at a time.

### 2.4 Safe-request retry with backoff

An OkHttp interceptor in `data/ApiClient.kt` retries **only** requests that are safe to repeat: GETs,
plus `/media/presign`, `/media/multipart/create`, `/media/multipart/presign-parts`,
`/media/multipart/abort`. Record-creating calls are deliberately excluded so a 504 can never create a
duplicate. Retriable codes: 502/503/504, up to 4 attempts, backoff `min(4 s, 600 ms × attempt)`.
Generous transport timeouts and `retryOnConnectionFailure(true)` for mobile data.

Storage calls use one client of their own (`StorageHttp` in `data/StorageHttp.kt`): 30 s to connect,
then 60 s with no byte accepted or answered (`STORAGE_STALL_SECONDS`) before a part fails and is
retried. There is no cap on a whole call: a large part on a slow but live line can outlast any cap,
and with parts resumable a stall costs one part at most. Each storage call is bound to the network
that was the default when it started: its sockets and its name lookups go through that network, on a
client kept for that network with a connection pool of its own (`StorageHttp.newCall`). When a
network is lost, only the calls on it are cancelled and only its pooled connections are dropped
(`StorageHttp.followDefaultNetwork`). Every upload goes through `StorageHttp.send`: when its network
stops being the default, the part or single PUT that failed with it is sent again as soon as a new
default is up (5 s at most), up to three times, without spending one of the part's three attempts,
for record files and interview clips alike. When the default moves from a metered network to an
unmetered one, a send less than half done is stopped and started again there; one further along
finishes where it is, and the next part starts on the new default. Downloads are never moved. A network that stays up but stops
carrying bytes is left to the 60 s stall. Every storage call is cancellable (`Call.await`): a stopped
job or a closed screen ends the part in flight. Model downloads, the Data screen's files and
previews, and a take's playback link are cancelled the same way, a body read to its end included
(`Call.receive`, `cancelOnStop`), so they stop with their job or screen instead of waiting out a
read timeout. A download that streams through our own API is reached the same way: every API request
carries the call that sent it (`issuingCallInterceptor` in `data/ApiBodies.kt`), and `saveBodyTo`,
`copyBodyTo` and `bodyBytes` cancel that call when the job or screen stops. A take's playback link
has 15 s to connect and 30 s in all.

### 2.5 Offline outbox

With no validated internet, a create is written to disk instead of the network and replayed later
(`data/Offline.kt`).

- `ConnectivityObserver.isOnline` — validated internet, not merely an attached interface.
- `OfflineOutbox.stageMedia` — copies the captured content Uri into app storage so it survives.
- `queueOfflineEntry` — the serialised create request plus its media specs.
- `syncOutbox` — create the record, upload its media, *then* drop the local copy; **stops at the
  first failure** so the rest stay queued.
- `syncProcessEntry` — process records fan their media out to the right freshly-created step.
- `SessionOutbox.hasUnsent` — what holds an interview session back from a merge or a delete (§1.2).
  A waiting abandon does not: `forgetSent` keeps only the session's waiting abandons, which go on
  the next pass once their owner is signed in.
- A legacy entry that would 422 forever is repaired rather than allowed to block the queue.

Android's stop-at-first-failure is the one place the two clients deliberately differ; §3.1 explains
why the web does the opposite.

**Every pass runs inside a job or on screen.** The outbox drains in `OutboxSyncJobService`
(`JobScheduler`) and, while the app is on screen, in the 12/45 s loop in `MainActivity.kt`. The shared
`data/BackgroundSync.kt` owns the scheduling and the job's lifecycle (`DrainJobService`); each app's
`data/OutboxSyncJobService.kt` holds only what its pass sends. The platform keeps the job service
bound while the pass runs, so the process is never in the cached state Android freezes mid-transfer,
and it stops the pass (`onStopJob`) when the job ends. There are two jobs: a soon job, asked for
whenever something is queued, the loop stops or a network returns, with an exponential backoff from
30 s, and a 15-minute periodic job kept while anything waits, which the first pass that leaves
nothing waiting cancels. One pass runs at a time in the process: a job that starts while another's
pass runs waits for it, then runs its own. Asking for the soon job while it runs does not replace it,
so its transfer is never cut; it runs again when it ends.
A pass that moved anything (a part, a file or a record), whether it finished or was stopped, asks
for a fresh soon job at once instead of waiting out the growing backoff; one that moved nothing
backs off as before. Each start, stop (with the platform's reason), pass and scheduling result is
logged under the `OutboxDrain` tag.

The Field app used to drain in a WorkManager worker. WorkManager can run a worker in the app's own
process with no job behind it: its in-process scheduler does, including in the reschedule it runs
when the app was swiped from Recents (which Android records as a user-requested stop and WorkManager
reads as a force-stop). Two such workers drained at once and were frozen mid-transfer. A job service
has no such path, so both apps now drain the same way. Signing in cancels the old WorkManager names
(`outbox-sync`, `outbox-sync-backstop`).

**Outbox passes stop when nothing keeps the app awake.** Android freezes an app about 10 s after
nothing keeps it running (no screen, no job, no service), and a transfer in flight then stalls until
something wakes it. `data/AttendedWork.kt` reads the importance the system gives the app's process
(`processImportance`); cached means nothing keeps it running. Every pass started on screen
(the outbox tray's actions and the main screen's loop) runs through `screenPass`: once the app has been left alone for 4 s (`whileAttended`) the
pass is cancelled, the part in flight with it, and a job is asked for, so the transfer carries on
there. A pass stopped because its screen closed asks for the job as well. Each poll logs the
importance it read under the `OutboxDrain` tag. A
file uploaded early while its form is open (`preuploadObject`) is not guarded: the app is often left
alone behind the camera or the picker it opened, and an early upload that freezes simply fails when
the app wakes and keeps the parts it sent for the save (§2.1).

### 2.6 Idempotent completion

Android never auto-retries `/complete` at the transport layer, but the server-side idempotency
(§1) is what makes the app's own save/back-guard retry flow safe.

### 2.7 Journal + sweep of orphaned staged objects

§2.2 covers every abandonment the app is still alive for. This covers the one it isn't: the process
dies between the PUT and `/media/complete` — swiped away mid-transfer, killed for memory behind the
camera, battery flat in a workshop — and the bytes sit in the bucket with nothing pointing at them
and nothing in memory that remembers they exist. Eager upload makes that window as long as the
researcher spends typing.

So every presigned key is written to disk **before the first byte moves** — in `uploadBytesToS3` for
a single PUT and in `recordPartStore` when a multipart is created — and forgotten the moment it settles:
`/complete` claimed it, `deleteStaged` removed it, or an aborted multipart discarded its parts.
`data/StagedJournal.kt` is `filesDir/staged-objects.json`, written through the same
file + `Mutex` + kotlinx mechanism as the offline outbox, because both have to survive the same kill.

Each entry carries the id of the process that wrote it, and the sweep deletes only entries owned by
a **previous** one (`StagedJournal.sweep`, called from `sweepStagedObjects`). A key that a queued item
still holds for a resumable upload is skipped (`heldUploadKeys`): sweeping it would abort the upload
the next pass is about to resume.
That is the whole ownership rule — a phone has one process, and a process that is gone cannot still
be waiting to save, so nothing can be deleted out from under an open form. The web needs a 60 s
heartbeat and a 5-minute staleness cut-off only because one browser has many tabs.

It runs **once per process**, kicked off the first time `syncOutbox` is called — the app's
existing "signed in, or the network just came back" hook, and the only start-up path carrying a
`Context` — detached on `AppScope.io` so a sweep never delays the queued records. A key is dropped
when the server settles it: 204 (gone), 409 (a record claimed it after all — `/media/object` refuses
attached objects, so the sweeper can never orphan live data), 403 (another account's key; this
device changed hands), 404. A gateway failure or no signal leaves the entry for the next launch
rather than abandoning the bytes.

### 2.8 Content checksum

SHA-256 of what actually went up, sent as `checksum: "sha256:<hex>"` on `/complete`
(`ContentDigest` in `FieldRepository.kt`). Nothing verifies it server-side yet; it is stored so a
later integrity sweep *can*, and so identical bytes are recognisable.

Unlike the browser, Android hashes **incrementally from the bytes on their way to the socket** —
inside `StreamingRequestBody.writeTo` for a single PUT, and per part as each is read for a multipart
upload — so there is no second read of a 400 MB video and no size cap (the web skips above 32 MiB
because `crypto.subtle.digest` needs the whole file in one allocation). A retry re-sends from the
start, so the digest resets with it; multipart parts are hashed in read order, which is the order S3
stitches them, so the hash is of the whole stored object either way. A resumed multipart reads the
parts it already sent again, checks each against the SHA-256 it stored, and hashes them in order, so
the checksum is still of the whole object.

For a staged object the hash is produced minutes before the save that sends it, so it is kept in the
journal entry for that key (`StagedJournal.checksumFor`) — the one record of a staged object that
outlives the upload coroutine.

---

## 3. Web — what it does now

Before this change the web uploaded **only after the record was saved**, strictly one file at a time,
with no multipart, no orphan cleanup, and a flat 5-minute `xhr.timeout`. All of the Android tactics
that make sense in a browser are now in place, plus several that Android does not have.

Everything lives behind the unchanged `uploadMediaFile` / `uploadMediaBatch` signatures, so **no call
site had to change**.

### 3.1 Eager pre-upload (`frontend/lib/media.ts`, `frontend/lib/uploads.tsx`)

```
attach file ──► stageFiles(files, ownerId)
                   └─ presign ──► PUT to S3 ──► StagedObject { objectKey, bucket, checksum, … }
                                                        │
save record ──► uploadMediaBatch(files)                 │
                   └─ takeStagedFor(files) ─────────────┘  (synchronous, before any await)
                        └─ POST /media/complete   ← the only call save has to make
```

- `MediaCaptureField` calls `useEagerStaging(files, title)`; every media form in the app already uses
  that component, so every form gets eager upload for free.
- The capture tiles show per-file byte progress, `Uploaded ✓`, or `Upload failed — …` with a **Retry**
  button; the card header shows Android's wording, *"All uploaded ✓ — ready to save"*.
- The eager transfer is published into the page-level `<UploadTray>` as its own section. A file
  claimed by a save leaves the store in the same tick the batch row appears, so the two never
  double-count.

**Matching a staged object back to its file.** The store is keyed by `File` object identity. Three
call sites rename a file just before saving (the Miscellaneous Media page, `ProcessForm`,
`ToolForm`) — `new File([file], …)`
keeps the bytes but destroys identity. The fallback is a content signature
(`size:lastModified:type`), honoured **only when it is unambiguous**: if two staged files share a
signature, neither is matched and both simply upload again. Attaching the wrong photo to a record is
far worse than re-uploading one.

### 3.2 Correctness — every way a staged object can be abandoned

| Situation | What happens |
| --- | --- |
| File removed from the attach list (`Discard`) | `discardStagedFile` aborts the XHR and the multipart, and `DELETE /media/object`s whatever reached storage |
| Eager upload failed | the record is marked `error`, the tile offers **Retry**, and both Retry and the save send only the parts still missing (§3.5); a file of 16 MiB or less goes up again whole |
| Save never happens; user navigates away in the SPA | the owning component unmounts -> `releaseStagedOwner` -> after a 2 s grace (React StrictMode re-runs effects on mount) any upload nobody else owns is aborted and its landed object deleted; an object the outbox took over is left alone (`wasHandedOver`), and so are the parts of an upload that had already failed, so attaching the file again continues them |
| Tab closed mid-form | `pagehide` (skipped when `event.persisted`, i.e. bfcache) fires a `keepalive` DELETE per staged object |
| Tab closed **while bytes are still moving** | `beforeunload` warns the user first; if they leave anyway the object is reclaimed by the sweep below |
| Browser crash, power loss, keepalive lost | the **journal sweep**: every presigned key is written to `localStorage["field_repo_staged_objects"]` with a timestamp, refreshed by a 60 s heartbeat while the tab still owns it. A key not heart-beaten for 5 minutes is deleted on the next page load and every 5 minutes thereafter. Because a live form keeps heart-beating, the sweeper can never delete an object out from under an open form; because `/media/object` 409s on attached objects, it can never delete a linked one either. |
| `/complete` succeeded but the response was lost | the retry returns the same row (server idempotency); a later sweep gets a 409 and simply drops the journal entry |

### 3.3 Parallel uploads with a concurrency cap

`uploadMediaBatch` used to be a strict `for` loop. It now runs `UPLOAD_CONCURRENCY = 3` files at a
time through a pool that preserves the caller's ordering of `uploaded[]`.

*Why 3:* one connection cannot saturate even a poor link (TCP slow-start plus per-request latency
dominates), while a high fan-out on a 200 kbit uplink starves every individual transfer and pushes
them all towards the stall watchdog. Three is the usual sweet spot and matches the per-part
concurrency used for multipart.

### 3.4 Stall watchdog instead of a flat timeout

The old `xhr.timeout = 5 * 60 * 1000` is exactly wrong for field conditions: it kills a large video
that is uploading perfectly well but slowly, and then burns all three retries doing it again.

Every PUT to storage goes through `putToStorage` in `frontend/lib/partUploads.ts`, which sets
`xhr.timeout = 0` and instead arms a watchdog that is **reset on every progress event**:

- `STORAGE_STALL_MS = 60 s` — no bytes moved at all: the socket is dead, abort now.
- `STORAGE_FINALIZE_MS = 5 min` — armed once the last byte is handed to the socket, because S3
  finalising a large object produces no further progress events.

A slow-but-alive upload can now run for as long as it needs; a genuinely dead one fails in a minute
instead of five.

Every PUT also takes an `AbortSignal`, and the browser's `online` and `offline` events cancel every
PUT in flight. That is the nearest a page comes to Android's per-network cancel (§2.4): a browser
reports only that it went online or offline, not which network a request went out on. A part cut off
by a change that leaves the browser online is sent again at once, without spending one of its three
attempts. One cut off by the browser going offline stops the pass; the `online` event starts the
next pass (`OutboxBanner` for records, `useSessionQueue` for interview takes), which sends only the
parts still missing.

### 3.5 Multipart for large files

Over `MULTIPART_THRESHOLD = 16 MiB`, the same split as Android (§2.3), `create` -> `presign-parts`
-> per-part PUT (3 in parallel, 3 attempts each with an 800 ms × attempt pause) -> `complete`. The
part loop has one home, `sendResumableParts` in `frontend/lib/partUploads.ts`, byte-identical in
both portals (`shared/web-common.sha256`). The record uploads in `frontend/lib/media.ts` and the
interview-take queue in `frontend/lib/questionnaire/queue.ts` both call it; each supplies its own
routes.

- **An upload nothing queued keeps its state in memory** (`frontend/lib/keptUploads.ts`, byte-identical
  in both portals). When an eager pre-upload or a save made online fails, its sent parts are kept for
  this page: attaching or sending the same file again (same size, `lastModified` and type) sends only
  the missing parts. A file whose bytes landed but whose `/media/complete` answer was lost is
  completed again with the same object key for the same record, so the server answers with the row it
  already made and no second one appears. When the save goes to the outbox instead, the kept state
  moves onto the queued entry (`withKeptUploads`), so it also survives a reload. Removing the file
  aborts its parts, and so does leaving the form while they are still being sent. A change of account
  forgets the kept state. A reload with nothing queued loses it with the file, and the bucket's
  lifecycle rule clears the unfinished parts.
- **A queued file resumes where it stopped.** The outbox (§3.1 below) and the take queue save the
  upload's state after every part, and the next attempt sends only the missing parts, then
  completes.
- **Only three things start a file again from its first byte**, the same three as Android: storage
  answering 404 to a part because the upload is gone (`PartUploadGone`), the file no longer being
  what was sent, and `complete` failing three times in a row (`PART_COMPLETE_RESTART_AFTER`). The
  browser tells a changed file by its size and `lastModified`. Android also hashes every sent part;
  the web does not need to, because a queued `File` in IndexedDB is the browser's own copy, and a
  browser that holds only a reference to a file changed on disk refuses to read it
  (`NotReadableError`) instead of sending other bytes.
- **Interview takes.** The take's state lives on its clip step (`objectKey`, `uploadId`,
  `partSize`, `partsDone`, `completeFailures`). A restart clears those, and the next pass asks
  `GET /api/media/uploads/{clientClipKey}` again (§1.1). Discarding a take cancels its upload, so a
  discarded take can no longer finish sending.

Two things it does that Android does not:

- **ETag capability probe.** S3 identifies parts by the ETag it returns, and a browser can only read
  that header when the bucket CORS rule lists `ETag` under `ExposeHeaders`. Part 1 is uploaded alone;
  if its ETag is unreadable the upload is aborted, the session flips to single PUTs, and the file is
  retried whole. A misconfigured bucket therefore costs 16 MiB, not every large upload.
- **Per-part re-presigning.** A part that 403s because its (1 hour) signature expired mid-transfer is
  re-signed individually rather than failing a 400 MB upload.

### 3.6 Safe-request retry, and a retriable `/complete`

`apiRetry` reproduces Android's interceptor policy — 4 attempts, `min(4 s, 600 ms × attempt)`, on
502/503/504 and on transport-level `TypeError` — and is applied only to presign, the multipart setup
calls, the multipart abort, **and `/media/complete`**.

Retrying `/complete` is the meaningful addition. Previously a `/complete` that timed out threw away a
completed upload and re-did the whole presign + PUT on the next attempt. Because the endpoint
de-duplicates on `objectKey`, retrying just the finish is both safe and free.

### 3.7 SHA-256 checksum

Computed with WebCrypto *concurrently with the transfer* (so it never delays the bytes) and sent as
`checksum: "sha256:<hex>"` on `/complete`. Skipped above 32 MiB, because `crypto.subtle.digest` needs
the whole file in one allocation and a 300 MB video is not worth that; skipped on an insecure origin
where `crypto.subtle` is unavailable. Nothing verifies it server-side yet — it is stored so that a
later integrity sweep *can*, and so identical bytes are recognisable.

### 3.8 Clearer failure of impossible uploads

A zero-byte file used to reach `/media/presign` and come back as an opaque 422 (`sizeBytes` must be
`> 0`). It now fails immediately with *"…is empty (0 bytes) — there is nothing to upload."*

---

## 3.1 The offline outbox — `frontend/lib/offline.ts`

The last Android tactic the web was missing. A save made with no connection is written to an
IndexedDB queue instead of failing, and sent when the network returns.

**What is stored.** One entry per attempted save: the record request (endpoint, method, JSON body)
and the attached files as `File` objects. IndexedDB stores those by structured clone, so the bytes,
the name and the MIME type survive a browser restart — a blob: URL or an in-memory array would not.
The attachments are the part that cannot be recreated: by the time signal returns the artisan has
gone home.

**Media is a LIST of batches, not one lump.** A product queues its two measurement-grid photos —
each with the caption naming its dimension — beside the general field media; a tool adds its numbered
process-stage captures on top; an interview adds one batch per question carrying that question's
`questionId` metadata. Flattening them would put every file under one caption, and for a grid photo
the caption is the only thing that says which dimension it measures.

**Server-created children.** The process form's step captures link to `processstep` rows that do not
exist until the server makes them, so those batches carry a `stepIndex` and the replay resolves the
real id from the create response's `steps[]`.

**A replay is RESUMABLE, and this is load-bearing.** "Create the record, then upload its media" is two
steps, and only the first is expensive to repeat — repeating it makes a second record. So each step
is written back to the entry the moment it lands (`created`, `createdId`, `uploadedBatches`), and a
pass that dies half way through picks up at the media instead of starting the record again.

**A queued file resumes from its last part, across a reload.** Each batch carries `uploads`, parallel
to its `files`: one `PartUpload` (`frontend/lib/partUploads.ts`) per file, or `null` before its first
byte.

```
{ objectKey, uploadId, bucket, partSize, sizeBytes, lastModified,
  partsDone: [{ partNumber, etag }], completeFailures, assembled, publicUrl }
```

`uploadId` is empty for a single PUT. The state is written as each part lands, by a read-modify-write
of the entry in one IndexedDB transaction (`saveHeldUpload`), so three files in flight never
overwrite each other, and no write of the outbox puts back an entry that was discarded meanwhile.
Once the bytes are whole in storage (a single PUT that finished, or a multipart that completed)
`assembled` is set before `/media/complete` is called, so a pass killed between the two sends only
`/media/complete` again, and the server answers with the row it already made (§1). A
`/media/complete` that says the bytes never arrived (409, `X-Upload-Missing`) clears the state and
uploads the file again. A batch whose failed files all failed for a passing reason (no connection,
5xx, 408, 429) keeps only those files, with their parts, and stops the pass without marking the
entry. When a file is refused, the entry is marked as before and keeps only the files that did not
upload. Outbox uploads are not written to the staged-object journal (§3.2), because its sweep would
delete a landed object the next pass is about to complete. Discarding an entry cancels its upload,
aborts each multipart upload it holds and deletes each landed object not yet attached.

> Without that write-back the outbox **duplicated every record whose media upload was interrupted,
> once per sync pass, for as long as the signal stayed bad** — the worst possible timing, since a bad
> signal is the only reason the entry is in the outbox at all.

**How a failure is triaged** — the one place this deliberately differs from Android, whose outbox
stops at the first failure:

| Failure | Verdict | What happens |
| --- | --- | --- |
| No connection, 5xx, 408, 429 | transient | Stop the pass, keep everything queued, retry on the next `online` event. |
| 4xx (validation, permission) | permanent | Mark **that** entry with the server's reason, leave it for the user to read and discard, carry on to the next. |
| **409** | **a genuine conflict** | Surface it to the researcher to resolve. **Nothing is deleted.** |

Stopping at the first failure is right for a connection that dropped again and wrong for a request
the server will never accept: one 422 at the head of the queue would block every entry behind it
indefinitely with nothing on screen to say why.

**Nothing is ever deleted because the server said 409** — and this row used to say the opposite. It
read a 409 as "the create already landed and we lost the response", and dropped the entry *and its
files* as sent. **No endpoint in this API means that by 409:** from `/artisans` it is a clashing
Aadhaar number, from `/crafts` a craft of that name, from `/questionnaire/interviews` an interview
that already exists for that exact artisan set. So the one answer that means "someone else's record
collides with yours" was destroying the record, destroying the photographs, and reporting success.
The lost-response case it was aiming at is covered properly by `created` above, which knows rather
than guesses.

```mermaid
%%{init: {"theme":"base","fontFamily":"Inter, ui-sans-serif, system-ui, -apple-system, Segoe UI, Roboto, Helvetica, Arial, sans-serif","themeVariables":{"fontSize":"15px","primaryColor":"#F2E9FE","primaryTextColor":"#1E1B2E","primaryBorderColor":"#9148D2","secondaryColor":"#FAEECD","secondaryTextColor":"#1E1B2E","secondaryBorderColor":"#CD9200","tertiaryColor":"#F3F1FA","tertiaryTextColor":"#1E1B2E","tertiaryBorderColor":"#A7A3BC","mainBkg":"#F2E9FE","nodeBorder":"#9148D2","nodeTextColor":"#1E1B2E","lineColor":"#AA69E9","textColor":"#857F9E","edgeLabelBackground":"#F9F5FF","clusterBkg":"#F9F5FF","clusterBorder":"#D6B6FB","titleColor":"#762CB1","noteBkgColor":"#FAEECD","noteTextColor":"#1E1B2E","noteBorderColor":"#CD9200","actorBkg":"#F2E9FE","actorBorder":"#9148D2","actorTextColor":"#1E1B2E","actorLineColor":"#AA69E9","signalColor":"#AA69E9","signalTextColor":"#857F9E","labelBoxBkgColor":"#F2E9FE","labelBoxBorderColor":"#9148D2","labelTextColor":"#1E1B2E","loopTextColor":"#857F9E","activationBkgColor":"#E7D5FE","activationBorderColor":"#9148D2","sequenceNumberColor":"#FFFFFF","transitionColor":"#AA69E9","transitionLabelColor":"#857F9E","stateLabelColor":"#1E1B2E","stateBkg":"#F2E9FE","compositeBackground":"#F9F5FF","compositeTitleBackground":"#F2E9FE","attributeBackgroundColorOdd":"#FFFFFF","attributeBackgroundColorEven":"#F9F5FF","relationColor":"#AA69E9","relationLabelBackground":"#F9F5FF","relationLabelColor":"#1E1B2E"}}}%%
stateDiagram-v2
  direction LR
  [*] --> queued: save with no connection
  queued --> creating: online event / Sync now
  creating --> created: 201 — <b>written back at once</b>
  creating --> queued: transient (offline, 5xx, 408, 429)
  creating --> permanent: 4xx validation or permission
  creating --> conflict: <b>409</b>
  created --> uploading
  uploading --> uploading: each batch marked done as it lands
  uploading --> created: transient — resume at the media,<br/><b>never re-create</b>
  uploading --> [*]: entry and local files dropped
  permanent --> [*]: shown with the server's reason, user discards
  conflict --> [*]: shown as a conflict, <b>nothing deleted</b>
```

**Where it shows.** `components/OutboxBanner.tsx`, mounted once in the protected layout above the
page. An outbox nobody can see is worse than no outbox — the researcher believes the record is filed
when it is sitting in one laptop's browser storage — so the banner names every entry, says plainly
that they live in this browser, drains automatically on `online`, and offers "Sync now" for captive
portals that report `navigator.onLine === true` while nothing routes.

**Wired into:** artisan, product, tool, process, craft, workshop and questionnaire saves — every form
that creates a record in the field. `saveOrQueue` deliberately does not upload the media when online;
the caller keeps its own `uploadMediaBatch` call so progress, per-file retry and the eager-staging
claim all behave exactly as before, and the files are handed over only if the save is queued.

---

## 4. Tactic matrix

| Tactic | Android | Web |
| --- | --- | --- |
| Eager pre-upload on capture/attach | yes | **yes (new)** |
| Per-file progress, retry, remove | yes | **yes (new)** |
| Delete staged object on discard / leave | yes | **yes (new)** |
| Journal + sweep of orphaned staged objects | **yes (new)** — see §2.7 | **yes (new)** |
| `beforeunload` guard while bytes are moving | n/a | **yes (new)** |
| Multipart over 16 MiB, per-part retry, abort | yes | **yes (new)** |
| Resume a queued file from its last sent part | **yes (new)** — see §2.3 | **yes (new)** — see §3.5 and §3.1 |
| A landed file is never completed twice | **yes (new)** — see §2.3 | **yes (new)** — see §3.1 |
| ETag capability probe + fallback | n/a (OkHttp reads the header directly) | **yes (new)** |
| Per-part re-presigning on expiry | **yes (new)** — see §2.3 | **yes (new)** |
| Parallel files with a concurrency cap | **yes (new, 3)** | **yes (new, 3)** |
| Stall watchdog instead of a flat timeout | **yes (new)** — 60 s per write or read, no call cap, see §2.4 | **yes (new)** |
| Retry a part at once when the network it was sent on is lost | **yes (new)** — see §2.4 | **yes (new)** — the browser's `online`/`offline` events, see §3.4 |
| A pre-upload that gave up hands the parts it sent to the save | **yes (new)** — see §2.1 | no — the save sends the file again, see §3.2 |
| Safe-request retry on 502/503/504 | yes | **yes (new)** |
| Retriable, idempotent `/complete` | server-side | **yes (new, client too)** |
| Content checksum | **yes (new)** — see §2.8 | **yes (new)** |
| Offline outbox for whole records | yes | **yes (new)** — see §3.1 |
| Streams from disk, never buffers the file | yes | yes (XHR streams a `File`/`Blob`) |

---

## 5. Considered and deliberately not done

**Client-side image downscaling before upload.** Tempting — field photos are 6–12 MB and the uplink
is bad — but wrong for this product. This is a heritage documentation archive: the original file *is*
the artifact, and re-encoding through a canvas destroys full resolution and strips the EXIF the app
deliberately preserves (`collectExifMetadata`, and the on-screen promise that "captured files go up
unchanged"). The bandwidth problem is better solved by not making the user *wait* for the bytes
(eager upload), by not restarting them (multipart + per-part retry), and by not killing a slow
transfer (stall watchdog). If it is ever wanted, it should be an explicit, off-by-default
"low-bandwidth mode" that transplants the original EXIF onto the resized JPEG and records
`extraMetadata.downscaledFrom` — never a silent default.

**Handing a running eager pre-upload to the outbox.** Android's outbox takes over an eager upload
that was still running when its record was queued (§2.3). The web's outbox takes over one that had
finished, or had failed with parts sent (§3.5); one still moving at that moment is released with the
form, and the outbox sends that file from its first byte. Not built: the web queues a save only when
the request could not reach the server, which is when the eager transfer has stopped too.

**Asking storage which parts it holds before resuming a record file.** The clip outbox asks
`GET /media/uploads/{clientClipKey}`, which reads the server's upload intent for that clip. Record
files use the older `/media/multipart/*` routes, which record no intent, so there is nothing to ask.
A record file trusts the parts it saved, as the clip outbox does once it holds an `uploadId`: an upload
that is gone shows as a 404 on the next part, and a `complete` that keeps failing starts again after
three tries. A route listing the parts S3 holds would let a resume confirm each one first. Not built.

**A foreground service or a user-initiated data transfer job for long uploads.** Neither is used,
and uploads stay in ordinary jobs. An ordinary job is promised at least 10 minutes a run, and the
standby buckets allow 20 minutes an hour (active), then 10 minutes per 4, 12 or 24 hours (working
set, frequent, rare). A 75 MB recording on a 1 MB/s line needs about 80 s, so even a phone in the
rare bucket sends about 600 MB in one day's allowance. With parts resumable, a stop costs one part
at most and the next job sends only what is missing. What a lower bucket costs is when the job may
start, not how long it may run: the upload waits for the bucket's next window, then finishes inside
it. A phone records with the app on screen, in the active bucket, so the pass started at Save runs
at once. A foreground service cannot be started from the background on Android 12 and later, which
is where a job the platform starts runs, and the `dataSync` type is declared in the manifest for
downloads a person taps ([ANDROID_BACKGROUND_DOWNLOADS.md](ANDROID_BACKGROUND_DOWNLOADS.md)). A
user-initiated data transfer job needs Android 14, the app on screen when it is scheduled, and a
notification for every file, and this app schedules its work with WorkManager, so it would be a
second background mechanism. If uploads are seen waiting long for a lower bucket's window, a
foreground worker started at Save, while the app is on screen, is the next step.

**Client-side dedupe on checksum.** Now cheap to add (the hash already exists) but it needs a server
lookup endpoint and a policy for what "the same file twice" means for two different records. Noted,
not built.

**Retrying the record-creating calls.** Deliberately never done, on either client: a 504 on a create
may or may not have landed, and a duplicate artisan is worse than an error message.

---

## 6. Operational notes

- **S3 bucket CORS must expose ETag** or multipart from the browser can never complete:
  `"ExposeHeaders": ["ETag"]` (documented in `backend/DEPLOY_AWS.md` §4 and
  [DEPLOYMENT_VERCEL.md](DEPLOYMENT_VERCEL.md) §4.2; the Terraform variable is
  `cors_allowed_origins`). Local MinIO exposes it by default. The client degrades to single PUTs if it
  is missing, so the symptom is "large uploads are slower and less resilient", not "large uploads
  fail".
- **Local MinIO and SSE.** `AWS_S3_SSE_ALGORITHM` defaults to `AES256`
  (`backend/app/core/config.py`), and MinIO without a KMS backend rejects
  `CreateMultipartUpload` with `NotImplemented: Server side encryption specified but KMS is not
  configured`. For local development set `AWS_S3_SSE_ALGORITHM=` (empty) in `backend/.env`, as
  `.env.example` already advises. Real S3 is unaffected.
- **Presign lifetimes**: whole-object PUT 15 min, multipart part 1 hour (`ExpiresIn` in `s3.py`).
  The web client re-presigns per attempt for whole objects and per part on a 403; Android re-presigns
  per part on a 403 (§2.3).
- **The staged-object journal** is `localStorage["field_repo_staged_objects"]` on the web, a
  `{ objectKey: lastSeenEpochMs }` map, and `filesDir/staged-objects.json` on Android, a list of
  `{ objectKey, owner, checksum }` (§2.7). Clearing either is harmless: the objects simply stop being
  tracked, and the bucket lifecycle rule (if configured) is the final backstop.

---

## 7. How to verify it end to end

With the local stack up (`docker compose up -d`, API on `:8000`, web on `:3000`, MinIO on `:9000`):

1. Open **Crafts**, attach two files, and *do not save*. The network panel should show one
   `POST /api/media/presign` and one `PUT` to `:9000` per file, **no** `/api/media/complete`, and the
   card should read *"All uploaded ✓ — ready to save"*.
2. Save the craft. There should be exactly one `/api/media/complete` per file, carrying the
   `objectKey`s from step 1 and a `sha256:` checksum — and **no** new presign or PUT.
3. Attach a file, wait for *Uploaded ✓*, press **Discard**: a `DELETE /api/media/object` fires and
   `GET http://127.0.0.1:9000/field-repository/<objectKey>` returns 404.
4. Attach a file and navigate away without saving, or close the tab: same 404.
5. On **Miscellaneous Media** (which renames files before saving), repeat step 2 — `/complete` must
   still carry the staged `objectKey` while `originalFilename` is the nomenclature name.

Two more that matter more than the five above, because they are the paths that have actually lost
data (see [QA_AUDIT.md](QA_AUDIT.md) §3):

6. **Interrupted replay must not duplicate.** Go offline (devtools → Offline), save a craft with two
   photographs, go online, and **kill the tab while the media is uploading**. Reopen: the outbox
   entry must resume at the media and produce **exactly one** craft, not two.
7. **A 409 must not delete anything.** On Android, queue an artisan offline with an Aadhaar number that
   already exists in the database, then go online. The website refuses to queue an artisan that carries an
   Aadhaar or Pehchan number, so there run the same check with a record that carries no identity number. The entry must remain in the outbox, marked as a conflict,
   **with its photographs still attached**.

---

## How this document is kept true

| Claim class | Kept true by |
|---|---|
| Symbol references | Symbol names, not line numbers — see the note at the top. `docs/tools/check-docs.mjs` resolves every file path and reports any document still pinning line numbers. A symbol that has been renamed is caught by `grep -n "fun <name>"` returning nothing. |
| The server contract (§1) | `backend/app/api/routes/media.py` and `backend/app/schemas/media.py`. The idempotency property rests on `MediaFile.objectKey` being `@unique` in `backend/prisma/schema.prisma` — if that constraint ever goes, §1's first row is false and retrying `/complete` starts duplicating rows. |
| Thresholds and lifetimes | `MULTIPART_THRESHOLD` in `FieldRepository.kt` and `frontend/lib/partUploads.ts` (with `STORAGE_STALL_MS` and `PART_COMPLETE_RESTART_AFTER`); `MULTIPART_PART_SIZE` in `backend/app/api/routes/media.py`; `STORAGE_STALL_SECONDS` and `PART_COMPLETE_RESTART_AFTER` in the shared `data/StorageHttp.kt` and `data/PartUploads.kt`; `ExpiresIn` in `backend/app/services/s3.py`. Each is a single constant. |
| A queued web file resumes across a reload (§3.1) | `frontend/e2e/outbox-part-resume.spec.ts`, run in the Browser specs job: a queued 33 MiB file loses the network with part 2 in flight, and the reopened page sends only part 2, completes once with all three parts, and never starts a second upload. |
| One web part loop (§3.5) | `frontend/lib/partUploads.ts` is byte-identical in both portals, pinned by `shared/web-common.sha256` and checked by `python3 scripts/sync_common.py --manifest shared/web-common.sha256 --check` in the Shared-file manifests job. |
| The tactic matrix (§4) | The only way to keep it true is to add a row when a tactic is added. It is a checklist for parity between two clients that drift independently — a tactic in one and not the other is exactly what it exists to show. |
| §7's procedures | Manual. Steps 6 and 7 correspond to real regressions and are the two to run before any release that touches `frontend/lib/offline.ts` or `Offline.kt`. |

**Review triggers:** `frontend/lib/media.ts`, `frontend/lib/partUploads.ts`, `frontend/lib/keptUploads.ts`, `frontend/lib/uploads.tsx`, `frontend/lib/offline.ts`,
`backend/app/api/routes/media.py`, `backend/app/services/s3.py`, and the Android `data/` package.

**Known unverified:** the S3 bucket's CORS `ExposeHeaders` and its default-encryption setting are
console state this repository cannot read. §6 says what they must be, not what they are — the ETag
probe in §3.5 exists precisely because the client cannot assume either.
