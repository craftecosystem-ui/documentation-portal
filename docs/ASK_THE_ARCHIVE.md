# Ask the archive

One question asked across many recordings, answered from their transcripts, with every quote
opening the recording at the moment it was said. The same page in both repositories; the code is
one tree pinned by `shared/transcription.sha256`, edited in the designer portal and copied to the
Field Repository by its transcription sync script.

## What can be asked about

| `scopeKind` | Which recordings |
|---|---|
| `WORKSHOP` | filed on the workshop, linked to it, or recorded in one of its interviews |
| `DESIGN_WORKSHOP` | designer portal only (404 on the Field Repository): filed on the design workshop, linked to it, or recorded in one of its interviews; the asker must be able to open the design workshop |
| `CRAFT` | filed on the craft, on one of its artisans, or in an interview with one of its artisans |
| `ARTISAN` | filed on the artisan, linked to them, or in an interview they took part in |
| `INTERVIEWS` | recorded in 1 to 50 chosen interviews (`scopeIds`) |
| `RECORDINGS` | 1 to 50 chosen recordings (`scopeIds`); every one must be readable by the asker |
| `ALL` | everything the asker can read |

An optional `sectionId` narrows any scope to the recordings filed against that questionnaire
section (a `QuestionnaireRecordingTarget` on the section or on one of its questions). A record
that does not exist, or that the asker cannot open, answers 404. Peer-portal recordings are never
included.

## What leaves the server

Retrieval runs on the server before anything is sent, in this order:

1. Candidates: audio and video recordings in the scope that are not removed, not rejected, and
   have a current transcript with at least one turn. At most 5,000, newest first; more marks the
   answer `truncated`.
2. Read access: only recordings the asker may read, by the same rule the recording page uses.
3. Consent: every recording that would be sent is checked with the portal's consent gate (the
   design-workshop transcription verdict on the designer portal, the recording consent gate on
   the Field Repository). A refused or unreadable verdict withholds it; `withheldCount` counts
   the recordings held back this way.
4. Context: when every readable transcript fits one request (`citations.CONTEXT_MAX_CHARS`,
   400,000 characters), all of it is sent (`retrieval: FULL`). Otherwise turns are ranked by
   Postgres full-text search over the original and English text (`TranscriptTurn_archive_tsv_idx`)
   and the best turns are sent with two neighbours on each side, up to the same size
   (`retrieval: LEXICAL`, `truncated: true`); consent is checked on the ranked recordings before
   their turns are packed. No matching turn answers "not covered" without sending anything
   (`NO_MATCH`).

Only the question and the selected turns are sent: turn ids, times, speaker labels, original text
and English. Never the audio, file names, uploader or contact details. One request per question.

## The answer

At most six sentences, from the passages only. Every citation carries `mediaId`, `turnId`,
`startMs`, `endMs` and a quote, and is checked against its own turn with
`citations.verify_citations`: an id that was not sent or a quote that is not in that turn is
dropped. An answer with no surviving citation is stored as not covered ("These recordings don't
cover this.").

## Cost

Every ask passes, before anything is stored:

1. **Monthly budget and keys:** 409 `BUDGET_PAUSED` once the transcript budget pauses sending;
   503 `AI_UNAVAILABLE` with no Gemini key.
2. **Daily limit:** 20 questions per person per India day, counted from their `ArchiveAnswer`
   rows (a deleted answer still counts until the day is over). Over the limit, or when the count
   cannot be read, the ask is refused with 429 `{"detail": "<sentence>", "retryAfterSeconds": n}`
   and a `Retry-After` header; nothing is sent. The handler is `services/archive/cap.py`,
   registered in `main.py`; `cap.ensure_daily_room` and `ArchiveCapUnavailable` are reused by
   theme suggestions and field-visit reports for their own limits.
3. **Hourly allowance:** the existing `paid_ai_allowance` `TRANSCRIPT` bucket, refused with the
   same 429 shape. An ask that ends without a request (no match, or a failure) gives its
   allowance back.

Every request is recorded in `TranscriptSpend` as `ARCHIVE_ASK` (report sections as
`REPORT_SECTION`) with its real token counts, and the cost is copied onto the answer.

## The queue

Every ask is stored `QUEUED` and answered by the queue worker: one guarded call at the end of the
worker's drain pass claims answers one at a time (`FOR UPDATE SKIP LOCKED`) for up to 30 seconds
of each pass. A run that stalls for 10 minutes is retried, at most three attempts, then marked
`FAILED`; a provider failure is retried the same way. Clients poll the answer every 3 seconds for
up to 5 minutes, then show its state.

## Saved answers and sharing

Every answer is saved for its asker. The asker can share a finished answer; it then opens for
anyone signed in who can read every recording it drew on, checked again on each read (404
otherwise). Content admins can open any answer. A consent change does not hide an answer already
given. The asker or a content admin can delete it: the text, scope and citations are cleared at
once and the empty row is removed two days later.

## API

All routes need a signed-in user and answer 404 when transcription is off.

| Method | Path | What it does |
|---|---|---|
| `POST` | `/api/archive/answers` | `{question (3 to 500 characters), scopeKind, scopeId?, scopeIds?, sectionId?}`: 202 with the queued answer |
| `GET` | `/api/archive/answers?view=mine\|shared&scopeKind=&scopeId=&cursor=&limit=` | the asker's answers, or the shared answers they can open, newest first: `{items, nextCursor, total, capped}`; `scopeKind` and `scopeId` (a workshop, design workshop, craft or artisan) narrow it to one record; `limit` at most 50, default 20 |
| `GET` | `/api/archive/answers/{id}` | one answer with its citations |
| `PUT` | `/api/archive/answers/{id}/share` | `{shared}`: the asker shares (finished answers only, else 409 `NOT_FINISHED`) or unshares |
| `DELETE` | `/api/archive/answers/{id}` | 204; the asker or a content admin |

Errors are `{detail: {code, message}}`: `VALIDATION_FAILED` 422, `NOT_FOUND` 404, `FORBIDDEN` 403,
`NOT_FINISHED` 409, `BUDGET_PAUSED` 409, `AI_UNAVAILABLE` 503; the limits' 429 is described above.

An answer is `{id, question, scopeKind, scopeId, scopeIds, scopeLabel, sectionId, status, covered,
answer, citations, recordingCount, passageCount, withheldCount, truncated, retrieval, model,
costUsd, shared, mine, askedBy: {id, name}, createdAt, finishedAt, error, canShare, canDelete}`.
`status` is `QUEUED`, `RUNNING`, `DONE` or `FAILED`; `costUsd` is shown to content admins only.
Each citation is `{mediaId, turnId, startMs, endMs, quote, recordingTitle, recordedOn,
mediaType}`, and only citations of recordings the reader can open are listed. In a list the items
have no `citations` and the answer is cut to 280 characters. `capped` is true when the shared view
looked at its first 1,000 shared answers only.

## Report sections

Field-visit reports call the engine from their queue job and store the result themselves:

```python
from app.services.archive import engine

keys = await engine.spend_gate()
section = await engine.synthesise_section(
    viewer=user,
    workshop_id=workshop.id,
    section_id=section.id,
    prompt=None,
    workshop_kind="WORKSHOP",
    keys=keys,
)
```

Only recordings filed against the section in the workshop are read, with the same access and
consent filter, and nothing is stored in `ArchiveAnswer`. It returns `{sectionId, title, question,
covered, answer, citations: [{mediaId, turnId, startMs, quote}], withheldCount, truncated,
recordingCount, passageCount, retrieval, model, costUsd, inputTokens, outputTokens}` and records
the spend as `REPORT_SECTION`. It raises `engine.ArchiveRefused` (`.code`, `.message`, `.status`).
The report's own daily limit is the report's.

## Files

| Where | What |
|---|---|
| `backend/app/services/archive/` | scope rules, retrieval, the engine and queue, saved answers, the daily limit, request bodies (shared) |
| `backend/app/transcription/transcript/archive_prompt.py` | packing, the prompt, citation checks (shared) |
| `backend/app/services/archive_portal.py` | each portal's read, consent and design-workshop rules (not shared) |
| `backend/app/api/routes/archive.py` | the routes (shared) |
| `backend/tests/test_archive_ask_db.py` | a refused or unreadable recording never reaches the request (shared) |

## How this document is kept true

| Claim | Kept true by |
|---|---|
| A recording whose consent is refused, or that the asker cannot read, never reaches the request, and is counted as withheld | `backend/tests/test_archive_ask_db.py` |
| The engine, routes, prompt and this page are the same in both repositories | `shared/transcription.sha256`, checked by the Shared-file manifests job |
| The routes, bodies and limits | `backend/app/api/routes/archive.py`, `backend/app/services/archive/schemas.py`, `backend/app/services/archive/cap.py` |
