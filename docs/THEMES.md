# Thematic coding

Researchers keep a codebook of themes for one scope, tag transcript passages and questionnaire answers
with those themes, review suggested tags, and read or export the cross-interview matrix.
The backend is the same in both portals: shared files are listed in `shared/themes.sha256` and copied with
`python scripts/sync_common.py --manifest shared/themes.sha256 --to ../documentation-portal` (run from the designer portal).

## Where things are

| Piece | File |
|---|---|
| Routes, `/api/themes/...` | `backend/app/api/routes/themes.py` |
| Request bodies | `backend/app/services/themes/schemas.py` |
| Who codes, who edits, what a viewer can read | `backend/app/services/themes/access.py` |
| Scopes: labels, pickers, the SQL that puts a recording or an answer inside a scope, export name fields | `backend/app/services/themes/scope.py` |
| Codebooks and themes, seeding from a questionnaire | `backend/app/services/themes/codebooks.py` |
| Tags, decisions, deletion | `backend/app/services/themes/tags.py` |
| Recordings and answers inside a codebook's scope | `backend/app/services/themes/sources.py` |
| Suggestion runs: admission, queue, worker | `backend/app/services/themes/suggest.py`, `cap.py`, `prompt.py` |
| Matrix and export | `backend/app/services/themes/matrix.py`, `export.py` |
| What only this portal knows (design workshops, questionnaire visibility, section tables) | `backend/app/services/themes_portal.py` (not shared) |
| Tables | `ThemeCodebook`, `Theme`, `ThemeTag`, `ThemeSuggestionRun` |
| Web pages | `frontend/app/(protected)/themes/` (`/themes`, `/themes/[id]`, `/themes/[id]/matrix`), `frontend/components/themes/` |
| Web client calls | `frontend/lib/themes/api.ts`; the calls the transcript viewer needs are in the shared `frontend/lib/transcript/themes.ts` |
| Tag passage in the transcript viewer | `frontend/components/transcript/ThemeTagPanel.tsx` (shared web tree, `scripts/sync_transcript_web.py`) |
| Select controls that differ between the portals' kits | `frontend/components/themes/ThemeSelects.tsx` (one per portal, same props) |

## Rules

- **Who codes.** RESEARCHER or above, on recordings and answers they can read. A codebook and its themes are
  changed by the codebook's creator or a content admin. A tag is deleted by its creator or a content admin.
- **Scopes.** `REPOSITORY` (no scope id), `WORKSHOP`, `CRAFT`, and in the designer portal `DESIGN_WORKSHOP`.
  A recording is inside a workshop when it was uploaded to it, linked to it, or recorded in one of its
  questionnaire sessions; inside a craft when it, its artisan, or its session's artisans carry that craft.
  An answer is inside a scope when its current revision's session is.
- **Seeding.** Choosing a questionnaire makes one theme per active section, named after the section and holding
  its id in `sourceSectionId`. The designer portal reads both section tables.
- **Passage tags** hold the turn range, its times and its text, filled by the server from the current transcript
  version; at most 40 turns. When the recording is transcribed again the tag keeps its range and quote and reads
  "Transcript changed".
- **Answer tags** hold the answer and the revision that was tagged; a later revision reads "Answer changed".
- **Decisions.** A researcher's own tag is accepted at once, with the creator as the decider. Accepting or
  rejecting a suggestion records who decided and when. Tagging a range that already holds a suggestion for the
  same theme accepts that suggestion. A theme holds one tag per turn range and one per answer, enforced by unique
  indexes; a request that loses the race accepts the tag that won.
- **Answer links.** `answerId` and `answerRevisionId` carry no foreign keys: the questionnaire models are pinned
  word for word across portals. Readers join the live answer, so a tag whose answer is gone is not shown, and
  `tags.purge_orphans()`, run from the suggestion drain at most once a day, deletes tags whose answer or answer
  revision no longer exists, 500 at a time.
- **Counts** on themes cover only recordings and answers the viewer can read.
- **Opening a source.** A passage tag opens the recording's player at the tag's start, the same player the archive
  citations use.
- **Matrix and export** count accepted tags only, on recordings and answers the viewer can read, grouped by
  questionnaire session, else by recording. The matrix shows active themes; the export also keeps the accepted
  tags of retired themes. Both read every accepted tag in batches of 2,000; the matrix fetches quote text only for
  the cells it shows.
  The export name follows the naming convention: `<Portal>_<Workshop|Craft|Dataset>_<Date>_<Place>_<Craft>_<Subject>_Themes.xlsx|.csv`; a design
  workshop is a `Workshop` with its code as the subject, as its report is.

## Suggestions

`POST /themes/codebooks/{id}/suggestions` takes 1 to 20 recordings inside the scope that have a transcript and
queues one `ThemeSuggestionRun`. Admission follows the paid-AI order: the transcript allowance, then ten runs per
person per India day (fail closed: a count that cannot be read refuses), then the monthly budget and keys.
A refusal returns 429 with `retryAfterSeconds`; the allowance is refunded whenever no run is created.

The queue worker claims a run with `FOR UPDATE SKIP LOCKED`, recovers runs left `RUNNING` for 20 minutes, and
for each recording:

1. skips it and counts it in `withheld` when the requester can no longer read it or consent refuses sending it;
2. skips it and counts it in `skipped` (`skippedMediaIds`) when it was removed, has no transcript turns, or the
   provider declines or rejects the request;
3. sends the codebook's themes and the current transcript turns with the theme prompt;
4. keeps only suggestions whose quote is verified word for word against the cited turns, at most 8 turns long;
5. records the spend as `THEME_SUGGEST`;
6. checks the send gate again and skips the recording, counted in `skipped`, if consent was withdrawn or the
   recording removed meanwhile; otherwise stores each new suggestion as a `SUGGESTION` tag in `SUGGESTED`, never
   over an existing tag on the same theme and range, so a rejected suggestion is not offered again;
7. adds the recording to the run's `doneMediaIds` with its count and cost, then checks the budget.

A retried run skips the recordings in its own `doneMediaIds` and `skippedMediaIds`, never another run's. A provider
throttle requeues the run after two minutes, up to three attempts. A run that fails with no recording done refunds
the allowance, including a stale run the worker recovers as failed. Clients poll `GET /themes/suggestions/{runId}`
every 3 seconds for at most 5 minutes, then offer Check again.

## API additions beyond the programme contract

- `GET /themes/codebooks?mediaId=&archived=&q=&cursor=`: `mediaId` gives the codebooks whose scope holds a recording, for the
  transcript viewer, which follows every page; `q` searches titles. Pages hold 100 with `nextCursor`. The list carries
  `scopes`, the scope kinds this portal offers with their labels.
- `GET /themes/tags?codebookId=`: the review list.
- `GET /themes/codebooks/{id}/matrix/cell?themeId=&row=`: every quote in one cell; each matrix row carries its `key`.
- `GET /themes/options?kind=WORKSHOP|DESIGN_WORKSHOP|CRAFT|QUESTIONNAIRE&q=`: scope and questionnaire pickers.
- `GET /themes/codebooks/{id}/recordings?q=&cursor=` and `GET /themes/codebooks/{id}/answers?interviewId=&cursor=`:
  what can be tagged inside the scope.
- `CodebookOut` adds `scopeLabel`, `canEdit`, `palette`, `suggestionsEnabled` and the requester's `recentRuns`;
  `TagOut` adds the recording or answer card, `transcriptChanged`, `answerChanged` and `canDelete`.

## How this document is kept true

| Claim class | Kept true by |
|---|---|
| The two portals run the same backend | `scripts/sync_common.py --manifest shared/themes.sha256 --check` in the Shared-file manifests job |
| The export file names | the `Themes` rows of `shared/naming-golden.json`, read by every naming test |
| Paths in the tables above | `docs/tools/check-docs.mjs` in the Docs check job |
| Rejected suggestions and unreadable recordings stay out of the matrix and the export | the themes database test in the designer portal, which holds the same backend, against a migrated Postgres in CI |
