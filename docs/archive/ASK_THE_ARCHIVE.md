# Ask the archive

One question asked across many recordings, answered from their transcripts, with every quote
opening the recording at the moment it was said. The same page in both repositories; the code is
one tree pinned by `shared/archive.sha256`, edited in the designer portal and copied to the Field
Repository with `scripts/sync_archive.py --to`. The prompt module lives in the transcription tree
and travels with it.

## What can be asked about

| `scope.kind` | Which recordings |
|---|---|
| `WORKSHOP` | filed on the workshop, linked to it, or recorded in one of its interviews |
| `DESIGN_WORKSHOP` | designer portal only (404 on the Field Repository): filed on the design workshop, linked to it, or recorded in one of its interviews; the asker must be able to open the design workshop |
| `CRAFT` | filed on the craft, on one of its artisans, or in an interview with one of its artisans |
| `ARTISAN` | filed on the artisan, linked to them, or in an interview they took part in |
| `INTERVIEWS` | recorded in 1 to 200 chosen interviews (`scope.ids`) |
| `RECORDINGS` | 1 to 200 chosen recordings (`scope.ids`); every one must be readable by the asker |
| `ALL` | everything the asker can read |

A record that does not exist, or that the asker cannot open, answers 404. Peer-portal recordings
are never included.

## What leaves the server

Retrieval runs on the server before anything is sent, in this order:

1. Candidates: audio and video recordings in the scope that are not removed, not rejected, and
   have a current transcript with at least one turn. At most 5,000, newest first; more marks the
   answer `truncated`.
2. Read access: only recordings the asker may read, by the same rule the recording page uses.
3. Consent: every recording that would be sent is checked with the portal's consent gate (the
   design-workshop transcription verdict on the designer portal, the recording consent gate on
   the Field Repository). A refused or unreadable verdict withholds it; `withheld` counts the
   recordings held back this way.
4. Context: when every readable transcript fits one request (160,000 characters), all of it is
   sent (`retrieval: FULL`). Otherwise turns are ranked by Postgres full-text search over the
   original and English text (`TranscriptTurn_archive_tsv_idx`), and the best turns are sent with
   two neighbours on each side, up to six requests' worth (`retrieval: LEXICAL`,
   `truncated: true`). Consent is checked on the ranked recordings before their turns are packed.
   No matching turn answers "not covered" without sending anything (`NO_MATCH`).

Only the question and the selected turns are sent: turn ids, times, speaker labels, original text
and English. Never the audio, file names, uploader or contact details.

## The answer

At most six sentences, from the passages only. Every citation carries `mediaId`, `turnId`,
`startMs`, `endMs` and a quote, and is checked against its own turn with
`citations.verify_citations`: an id that was not sent or a quote that is not in that turn is
dropped. An answer with no surviving citation is stored as not covered ("These recordings don't
cover this.").

When the passages fit one request the question is answered inside the request (200). When they
need more, the answer is stored `QUEUED` (202) and the worker answers it by map and reduce: each
batch of at most 160,000 characters is answered on its own (at most six), then one more request
merges the covered partial answers from the turns they cited.

## Cost

Every ask passes, before anything is stored:

1. **Monthly budget and keys:** 409 `BUDGET_PAUSED` once the transcript budget pauses sending;
   503 `AI_UNAVAILABLE` with no Gemini key.
2. **Daily limit:** 20 `ArchiveAnswer` rows per person per India day, report sections included
   (a deleted answer still counts until the day is over; a failed answer that sent nothing does
   not count). Over the limit, or when the count cannot
   be read, the ask is refused with 429 `{"detail": "<sentence>", "retryAfterSeconds": n}` and a
   `Retry-After` header; nothing is sent. `cap.ensure_room(user, needed=n)` checks room for `n`
   up front; the handler for `cap.ArchiveCapUnavailable` is registered in `main.py`.
   `cap.ensure_daily_room` gives other features the same fail-closed shape for their own limits.
3. **Hourly allowance:** the existing `paid_ai_allowance` `TRANSCRIPT` bucket, refused with the
   same 429 shape. An ask that ends without a request (no match, or a failure) gives its
   allowance back.

Every request is recorded in `TranscriptSpend` as `ARCHIVE_ASK` with its real token counts as
soon as it returns, even when a later request in the same answer fails, and its cost is added to
the answer.

Before an answer is stored, every recording it drew on goes through the same sending check
again. If one may no longer be sent, for example because consent was refused while the answer
was running, the answer is worked out once more without it. If that happens a second time, the
answer fails with `CONSENT_CHANGED`. It then does not count toward the daily limit, and its
allowance is given back.

## The queue

The worker runs the archive queue in its own lane, beside the theme-suggestion and field-visit
report lanes, so a long answer never holds up transcription, e-mail or exports. Each pass claims
queued answers one at a time (`FOR UPDATE SKIP LOCKED`, `runAfter <= now()`) for up to 30
seconds. A run that stalls for 20 minutes is returned to the queue, at most three attempts, then
marked `FAILED`, and its allowance is given back if nothing was sent. A provider failure is
retried two minutes later, at most three attempts. Clients poll the answer every 3 seconds for up
to 5 minutes, backing off after a failed poll, then offer to check again.

The full-text index the keyword search uses is built by `apply_concurrently.sql` in
`20261222101000_archive_answers`. Run it against production with
`psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -f apply_concurrently.sql` before deploying, so
transcript writes are never blocked; the migration's own `IF NOT EXISTS` build is then a no-op.

## Saved answers and sharing

Every answer is saved for its asker. Lists page newest first by a `<createdAt ms>~<id>` cursor,
so the next page is never lost when the answer a page ended on is deleted or becomes unreadable. The asker can share a finished answer; it then opens for
anyone signed in who can read every recording it drew on, checked again on each read (404
otherwise). Content admins can open any answer. When consent is refused, every saved answer that drew on a refused
recording is cleared, field-visit reports that used it are built again, and machine theme
suggestions on those recordings are removed. The asker or a content admin can delete it: the text, scope and citations are cleared at
once and the empty row is removed two days later. A failed answer that sent nothing is removed
at once.

## API

All routes need a signed-in user and answer 404 when transcription is off.

| Method | Path | What it does |
|---|---|---|
| `POST` | `/api/archive/ask` | `{scope: {kind, id?, ids?}, question (3 to 500 characters)}`: 200 with the answer, or 202 with the queued answer |
| `POST` | `/api/archive/synthesis` | `{workshopId, workshopKind (WORKSHOP or DESIGN_WORKSHOP), sectionId, prompt?}`: as `/ask`, scoped to the recordings filed against the section; the default question is "What did people say about <section title>?" |
| `GET` | `/api/archive/answers?cursor=&limit=` | the asker's answers, newest first: `{items, nextCursor, total, capped}`; `limit` at most 50, default 20 |
| `GET` | `/api/archive/answers?scopeKind=&scopeId=&cursor=&limit=` | one workshop's, design workshop's, craft's or artisan's answers: the asker's own and the shared ones they can open; `capped` is true when only the newest 1,000 were looked at |
| `GET` | `/api/archive/answers/{id}` | one answer |
| `PATCH` | `/api/archive/answers/{id}` | `{shared}`: the asker shares (finished answers only, else 422) or unshares; 403 for anyone else |
| `DELETE` | `/api/archive/answers/{id}` | 204; the asker or a content admin |

Errors are `{detail: {code, message}}`: `VALIDATION_FAILED` 422, `NOT_FOUND` 404, `FORBIDDEN` 403,
`BUDGET_PAUSED` 409, `AI_UNAVAILABLE` 503; the limits' 429 is described above.

An answer is `{id, status, sectionId, question, covered, answer, retrieval, model, shared, mine,
error, scope: {kind, id, ids, label}, citations, recordings, passages, withheld, truncated,
costUsd, askedBy: {id, name}, askedAt, finishedAt, canShare, canDelete}`. `status` is `QUEUED`,
`RUNNING`, `DONE` or `FAILED`; `costUsd` is shown to content admins only. Each citation is
`{mediaId, turnId, startMs, endMs, quote, openPath, recording: {title, recorded, mediaType}}`, and
only citations of recordings the reader can open are listed.

## Report sections

Field-visit reports call the engine from their queue job:

```python
from app.services.archive import cap, engine

await cap.ensure_room(user, needed=len(sections))
view = await engine.synthesise_section(
    viewer=user,
    workshop_id=workshop.id,
    section_id=section.id,
    prompt=None,
    workshop_kind="WORKSHOP",
)
```

It reads only the recordings filed against the section in the workshop, with the same access and
consent filter, runs to completion in the caller (batches and merge included), stores an ordinary
`ArchiveAnswer` with `sectionId` set, and returns its answer view. It raises
`engine.ArchiveRefused` (`.code`: `VALIDATION_FAILED`, `NOT_FOUND`, `BUDGET_PAUSED`,
`AI_UNAVAILABLE`) and `cap.ArchiveCapUnavailable` (`.detail`, `.retry_after_seconds`).

## Web

- `/ask`: the asker's answers and a new question about everything they can read or about chosen
  interviews; `/ask?scopeKind=&scopeId=` lists one record's answers.
- `/ask/[id]`: the answer, sharing and deletion; a citation plays the recording in place from its
  moment and opens its transcript there.
- An Ask button on the workshop, design workshop, craft and artisan pages opens the same panel
  for that record, with its earlier answers.
- The menu entry, the Ask buttons and both pages appear only once the archive routes answer; while
  they answer 404 the entry and buttons are hidden and the pages show not found.

## Android

- Menu, Browse, "Ask the archive": the asker's answers and a new question about everything they
  can read or about chosen interviews.
- The answer screen polls like the web, shares, deletes, and opens a citation in the media viewer
  at its moment.
- An Ask button on the workshop, craft and artisan detail screens (and the design workshop's stage
  index on the designer portal) opens a bottom sheet for that record with its earlier answers.
- While the archive routes answer 404 the menu entry and Ask buttons are hidden, and both screens
  go back instead of loading.
- A failed check on a pending answer is retried with a growing wait until the 5 minutes are up;
  then the screen offers Check again.
- Asking needs a connection. Answers and loaded lists are kept on the phone per account and read
  offline, marked as a saved copy.

## Files

| Where | What |
|---|---|
| `backend/app/services/archive/` | scope rules, retrieval, the engine and queue, saved answers, the daily limit, request bodies (shared) |
| `backend/app/transcription/transcript/archive_prompt.py` | packing, batches and merge, the prompt, citation checks (shared through the transcription tree) |
| `backend/app/services/archive_portal.py` | each portal's read, consent and design-workshop rules (not shared) |
| `backend/app/api/routes/archive.py` | the routes (shared) |
| `frontend/lib/archive/`, `frontend/components/archive/`, `frontend/app/(protected)/ask/` | the web client (shared, except each portal's `InterviewPicker.tsx`) |
| `android/app/src/main/java/.../archive/` | the Android client (the same code in both apps, apart from package names) |
| `backend/tests/test_archive_ask_db.py` | a refused or unreadable recording never reaches the request (shared) |

## How this document is kept true

| Claim | Kept true by |
|---|---|
| A recording whose consent is refused, or that the asker cannot read, never reaches the request, and is counted as withheld | `backend/tests/test_archive_ask_db.py` |
| The engine, routes, web client and this page are the same in both repositories | `shared/archive.sha256` (`scripts/sync_archive.py --check`) and `shared/transcription.sha256` |
| The routes, bodies and limits | `backend/app/api/routes/archive.py`, `backend/app/services/archive/schemas.py`, `backend/app/services/archive/cap.py` |
