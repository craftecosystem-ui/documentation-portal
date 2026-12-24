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

### Process notes on Android — S

**What is missing.** The Android process form has no box for the process-level notes. The web form
has had one since 2026-09-13, and so has the designer portal's Android form ("What happens in this
process").

**What users see.** Nothing on the handset. The form loads the stored notes, keeps them in its
unsaved-changes check and sends them back unchanged, so a handset edit never clears them; it just
can't write them. A process recorded on the handset has no notes until someone adds them on the web.

---

## How this document is kept true

| What | Check |
|---|---|
| An entry is closed | Delete the entry in the same change that ships the fix. If the fix restores something to a screen, check that the screen's text still says only what happens. |
| A new gap or defect is found | Record it here. Don't explain it on a screen. Text users see says what happened and what they can do, and never what the product lacks. |
| The file paths above | `node docs/tools/check-docs.mjs` fails on a path that no longer exists. |
| The screens still say nothing about these gaps | Search the client sources for the old sentences: `grep -rn "coming soon\|no column for who\|has no separate review queue\|no metalwork" frontend/app frontend/components frontend/lib android/app/src/main`. It should find nothing outside comments. |
