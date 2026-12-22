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

### F7. A review queue on Android — M

**What is missing.** The web has a review queue. On Android, the "Review" row opens the record
browser, which is where a reviewer reads a submission and acts on it.

**What users see.** The walkthrough (`ui/WalkthroughSteps.kt`, the "review" step) says what the
row does in one line. It does not claim the handset has a queue.

**To close it.** A queue screen on Android backed by the same listing the web queue uses. When it
exists, update the "review" steps in `ui/WalkthroughSteps.kt`.

### Links, text colour and fonts in rich text — L

**What is missing.** The rich-text fields offer bold, italic, lists and the like. They don't offer
links, text colour or font choices, because the stored document format can't carry them.

**What users see.** The editor offers only what it supports. Its help panel
(`components/richtext/RichTextEditor.tsx`) no longer lists what it doesn't.

## Known defects

### Rich-text formatting is lost in exports — M

**What happens.** A field formatted in the rich-text editor is stored as a document. These places
read the raw stored form, so users see the stored form instead of the sentence they typed:

- the CSV and Excel exports
- the review panel
- the Android app

**What users see.** The help panel used to advise leaving such fields unformatted. That advice has
been removed along with the admission.

**To close it.** One shared renderer from the stored document to plain text, used by the backend
exports, the review panel and Android.

---

## How this document is kept true

| What | Check |
|---|---|
| An entry is closed | Delete the entry in the same change that ships the fix. If the fix restores something to a screen, check that the screen's text still says only what happens. |
| A new gap or defect is found | Record it here. Don't explain it on a screen. Text users see says what happened and what they can do, and never what the product lacks. |
| The file paths above | `node docs/tools/check-docs.mjs` fails on a path that no longer exists. |
| The screens still say nothing about these gaps | Search the client sources for the old sentences: `grep -rn "coming soon\|no column for who\|has no separate review queue\|no metalwork" frontend/app frontend/components frontend/lib android/app/src/main`. It should find nothing outside comments. |
