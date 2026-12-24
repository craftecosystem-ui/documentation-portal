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
