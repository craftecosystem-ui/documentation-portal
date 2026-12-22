# Field-visit report

One click on a workshop builds a report of the visit: who was interviewed, where, and in which
crafts; how far each questionnaire section got; a summary of each section with quotes from the
recordings; what is left to follow up; and whose consent is refused or not yet asked. The same page
in both repositories. The backend is one tree pinned by `shared/field-visit-report.sha256`, edited
in the designer portal and copied to the Field Repository with
`python3 scripts/sync_common.py --manifest shared/field-visit-report.sha256 --to ../documentation-portal`.

## Who can do what

| Action | Who |
|---|---|
| Make a report | admins, and anyone with contribute or edit access to the workshop (`resolve_workshop_access`) |
| See the list, open one, download | anyone who can open the workshop |

## Limits

- Five reports a day per person (`REPORTS_DAILY_LIMIT` in `backend/app/services/field_visit_report/store.py`).
- Each section summary is one archive answer and counts against the asker's daily archive questions.
  Before queueing, the server asks `cap.ensure_room(user, needed=<sections without a stored summary>)`.
- Either refusal is a 429 with `detail` and `retryAfterSeconds`.
- A `clientKey` makes a retried request return the report it already made.

## What it reads

| Part | Source |
|---|---|
| Questionnaire | the workshop's primary binding, else the questionnaire most of its live interviews use |
| Sections | the questionnaire's sections, in order |
| Recordings | the archive's `WORKSHOP` scope, then the archive's consent gate; refused or unreadable recordings are never sent and never quoted |
| Summaries | `engine.synthesise_section`, one call per section that has at least one recording left after the consent gate |
| Interviews and the coverage matrix | `coverage.session_progress` per interview |
| Follow-ups | `coverage.grid` for the workshop's interviewees: partly answered, not asked, waiting for a decision, marked to redo or review |
| Consent | the newest artisan consent row per person: refused or withdrawn, not yet asked (no row, or a pre-ticked default never confirmed), or on file |
| Photos | the workshop's images that are not removed or rejected, the cleaned copy when there is one, never both; at most 24 in the file |
| Portraits | each interviewee's oldest photo |

## Reuse

Every section summary is saved on the report as soon as it returns, keyed by the section and the
exact recordings, transcript versions and consent verdicts it was written from. A later report of
the same workshop reuses a saved summary whose key still matches, so making the report again asks
only for the sections that changed or never finished. A report that runs out of time hands its
turn back to the queue without spending an attempt.

## How it runs

1. `POST` checks the limits and queues a `FieldVisitReport` row with the section outline.
2. The queue worker claims it (`drain` in `backend/app/services/field_visit_report/job.py`), writes
   the missing summaries for up to 30 seconds a pass, then builds one `ReportDocument` and renders
   it with the shared renderers: `report_pdf.render_pdf` and `report_docx.render_docx`.
3. Both files are stored at `reports/workshops/<workshopId>/<reportId>.pdf` and `.docx`.
4. When summaries cannot be written (the service is down after three tries, the month's
   transcription budget is used up, or the asker's daily questions run out), the report still
   finishes, with a warning saying which sections are waiting and when to make it again.
5. A storage failure retries with backoff; after three attempts the report is `FAILED` with its
   reason.

The PDF draws with the Noto faces in `backend/app/services/datareport/fonts` and shapes Indic text
with HarfBuzz, so Odia, Bengali, Devanagari and the rupee sign print on any host.

## Routes

| Route | Answer |
|---|---|
| `POST /api/workshops/{id}/field-visit-reports` `{"clientKey"?}` | `202` with the report |
| `GET /api/workshops/{id}/field-visit-reports?cursor=` | `{"items", "nextCursor", "canGenerate"}`, newest first, 20 a page |
| `GET /api/field-visit-reports/{reportId}` | the report, with `sections` |
| `GET /api/field-visit-reports/{reportId}/download?format=pdf\|docx` | `302` to a signed link named by the naming convention; `409` until `DONE` |

A report carries `id`, `workshopId`, `status` (`QUEUED`, `RUNNING`, `DONE`, `FAILED`), `fileName`,
`fileSizeBytes`, `pageCount`, `warnings`, `coverage`, `requestedBy`, `createdAt`, `finishedAt`,
`error`, `formats` and `progress` (`{done, total}` while it runs).

`sections[]` holds `sectionId`, `code`, `title`, `archiveAnswerId`, `covered`, `answer`,
`citations[]` (`mediaId`, `turnId`, `startMs`, `endMs`, `quote`, `openPath`, `recording`), `recordings`,
`withheld` and `truncated`.

`coverage` holds `questionnaire`, `workshop`, `sections[]` (`interviews`, `answered`, `partial`,
`skipped`, `followUps`, `recordings`, `withheld`), `interviews[]` with one cell per section,
`interviewees[]` with `consent` and `photo`, `followUps[]` per person, `consents`
(`refused`, `notAsked`, `withheldRecordings`), `photos`, `photoIds` and `summariesPending` (true when
sections wait for a summary because a limit was reached).

## Screens

| Client | Where | Opened from |
|---|---|---|
| Web | `/workshops/[id]/report` (`?r=<reportId>` picks a report) | **Field-visit report** on the workshop page |
| Android | `Screen.WorkshopReport(workshopId)` | **Field-visit report** on the workshop view |

Both show the newest report, the list of earlier ones, progress while one is built, and the report
itself: at a glance, who was interviewed, coverage, findings with their quotes, outstanding
follow-ups and consent. A finished report downloads as PDF or Word. Share sends a link to the
screen on the web and the PDF on Android. The screen polls every 3 seconds for 5 minutes while a report is queued or running.

Screen analytics names the screen `workshop.report`. Making a report counts as `export` and a
download as `download` through the request rules in `shared/analytics-actions.json`; the web
download is a browser navigation, so it and a completed share call `trackAction`. An Android share
fetches the PDF when no copy is on the phone yet, which also counts as `download`.

## File names

`<Portal>_Workshop_<Date>_<Place>_<Craft>_<Subject>_Field-Visit-Report.pdf`, through
`naming.export_filename`; the Word file has the same stem.

## How this document is kept true

| Claim | Kept true by |
|---|---|
| A refused or unreadable recording is never sent and never quoted | the archive's gather path, held by `backend/tests/test_archive_ask_db.py` |
| The backend, web client and this page are the same in both repositories | `shared/field-visit-report.sha256` (`scripts/sync_common.py --manifest shared/field-visit-report.sha256 --check`) |
| The file name | the `Field-Visit-Report` row of `shared/naming-golden.json` |
| The routes, bodies and limits | `backend/app/api/routes/field_visit_reports.py`, `backend/app/services/field_visit_report/store.py` |
