# Open findings

Missing features and known defects that users can run into but that no screen talks about. Until
2026-10-10 several of these were explained to users on the screens themselves, in sentences such as
"…is coming soon" or "the repository has no column for who changed it". Text that users see now
says only what happened and what they can do. The gap is recorded here, where the people who can
close it will read it.

Each entry says what is missing, where users meet it, what they see today, and roughly how big the
fix is: **S** means days or less, **M** days to weeks, **L** weeks and several surfaces.

---

## Missing features

### Text colour and fonts in rich text — L

**What is missing.** The rich-text fields offer bold, italic, links, lists and the like. They don't
offer text colour or font choices, because the stored document format can't carry them.

**What users see.** The editor offers only what it supports. Its help panel
(`components/richtext/RichTextEditor.tsx`) no longer lists what it doesn't.

---

## Known defects

### One slow request holds up every other API call — M

**What happens.** The API answers on one uvicorn worker per slot (`--workers 1`;
`infra/terraform/user_data.sh` says why). On 25 Dec 2026, from about 06:20:50 to 06:21:05 UTC,
while this portal's release gate opened every screen at four widths, something held that worker
for several seconds. nginx handled 73 requests from 06:20:40 to 06:20:45 and 7 from 06:20:50 to
06:20:55. Four Designer record views (`POST /api/cross-portal/peer/search/record`) that arrived at
about 06:20:51 were answered 8 to 14 s later. Designer had stopped waiting after 5 s, so nginx
logged each as a 499.

**What users see.** Every request that arrives during a stall waits for it to end. Here that is a
slow page; on the Designer portal it is "The Field Repository can't be reached right now". The
same record views answered in under half a second on every earlier day.

**What is not known.** Which request held the worker. The nginx log format has no request time and the
app logged no slow requests then, so the only evidence is the 499s and the drop in throughput.

**What 0.0.11 changed.** Blocking work found in request handlers moved to threads: the Data page
report's sheets, search, preview and JSON, and the heap trim after each report; password hashing and
checks; questionnaire, question-set and theme workbooks; transcript downloads and copies; the corpus
export; upload signing. The Data page report built every sheet of the
repository on the event loop, which makes it one candidate; nothing proves it was that request.

**How to find the next one.** `backend/app/services/slow_requests.py` writes two warnings to the API's
journal, with route templates and durations only (no path values, query, account or address):

- `slow request: GET /api/data/report 200 answered in 3412 ms; event loop held up to 2100 ms`, for a
  request that took a second or more to start its answer. A large second number means it waited behind,
  or was, the request that held the loop; a small one means it waited on the database or a service.
- `event loop held for 2100 ms; in flight: ...`, when the loop was held for a second or more.

The request that held the loop is the slow one whose held time is close to its own duration and that
started first. Close this entry when a release gate runs with no `event loop held` line.


---

## Held-back dependencies

Every dependency is on its newest release except these. Each says what holds it back and what would
clear it.

### The web app's `typescript` package stays on 6.0 beside TypeScript 7 — S

**What is held back.** `frontend/package.json` installs two compilers. `@typescript/native` is
`typescript` 7.1.2, the newest release, and gives `tsc`. `typescript` is `@typescript/typescript6`
6.0.2 (TypeScript 6.0.3), which gives `require("typescript")`, the JavaScript compiler API that 7 does
not ship, to typescript-eslint and to the specs that import `typescript`, and the `tsc6` that
`next build` and Checks run. [CI.md](CI.md) explains the arrangement.

**What holds it back.** typescript-eslint 8.77.0 and eslint-config-next 16.5.3, the newest on
2026-12-24, both declare `typescript >=4.8.4 <6.1.0`, and when 7.0 was tried on 2026-10-09 every lint
stopped with "typescript-eslint does not support TS 7.0".

**What clears it.** A typescript-eslint release that accepts TypeScript 7 (typescript-eslint#10940),
and an eslint-config-next that follows it. Then replace both entries with one `"typescript": "^7"`,
move the specs that import `typescript` to the 7.x API or to another parser, delete the `tsc6` step
from `checks.yml`, and do it in both portals in the same batch.

---

## How this document is kept true

| What | Check |
|---|---|
| An entry is closed | Delete the entry in the same change that ships the fix. If the fix restores something to a screen, check that the screen's text still says only what happens. |
| A new gap or defect is found | Record it here. Don't explain it on a screen. Text users see says what happened and what they can do, and never what the product lacks. |
| The file paths above | `node docs/tools/check-docs.mjs` fails on a path that no longer exists. |
| The screens still say nothing about these gaps | Search the client sources for the old sentences: `grep -rn "coming soon\|no column for who\|has no separate review queue\|no metalwork" frontend/app frontend/components frontend/lib android/app/src/main`. It should find nothing outside comments. |
