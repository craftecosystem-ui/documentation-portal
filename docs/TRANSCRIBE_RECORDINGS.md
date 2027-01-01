# Transcribe recordings

A page for recordings that belong to no record: files from a phone, a colleague or an old folder. Each
one is saved, transcribed, put into English and given a readable name by itself. It appears nowhere
else in the portal until somebody links it to a record.

This page is the same text in both repositories. How a transcript is made is in
[TRANSCRIPT_PIPELINE.md](TRANSCRIPT_PIPELINE.md); this page covers only what is particular to these
recordings.

## Where things are

| Piece | File |
|---|---|
| Rules: who sees, changes, shares, links; names; bin; search | `backend/app/services/transcribe_recordings.py` |
| Routes, `/api/transcribe-recordings/...` | `backend/app/api/routes/transcribe_recordings.py` |
| The right | `backend/app/services/access_roster.py` (`transcribe_right`) |
| Saving an upload | `backend/app/api/routes/media.py` (`complete_media_upload`) |
| Order and waiting | `backend/app/services/media_queue.py`, `backend/app/services/transcript_insights.py` |
| The page and one recording | `frontend/app/(protected)/transcribe-recordings/` |
| Adding, list, dialogs | `frontend/components/recordings/` |
| Archives, file checks, sound of a large video | `frontend/lib/recordings/` |
| Android | the `recordings` package, listed file by file in `shared/android-common.sha256` |
| Tables | migration `20270101090000_transcribe_recordings` |

## Who has the right

- `ADMIN` and `MASTER_ADMIN` always have it. It can't be taken from them.
- `PROFESSOR` has it until an administrator switches it off.
- Everybody else has it only when an administrator switches it on.

The switch is the column "Transcribe recordings" on the access roster. It is stored in
`AccessRoster.transcribeRecordings`, where empty means "as the role says". The server works the right
out at every request, so a change counts at once.

Who has the right sees the tile "Transcribe recordings" at the bottom of the home page. Everybody else
sees no tile, and the page and its routes refuse them. One recording can still be opened by a person it
was shared with.

## Adding recordings

"Choose files or an archive" takes one file or many. Files can also be dropped on the page.

| What | Rule |
|---|---|
| Archives | ZIP, 7Z, RAR, TAR and TAR.GZ are opened on the device. Only the files inside are uploaded. |
| Archive limits | At most 2,000 files and 20 GB once unpacked. In the browser a 7Z or RAR archive can be at most 1 GB. |
| Refused archives | One with a password, a damaged one and one that is too large get a message saying what to do. An archive inside an archive is listed but not opened. |
| Sound | At most 1 GB a file. |
| Video | Above 1 GB only its sound is taken, on the device, and uploaded. The sound must be 1 GB or less. |
| Other files | They are shown with the reason and can't be ticked. |
| The same file again | Shown as "Already here as …" with its uploader, and not ticked. The check compares SHA-256. Somebody else's private recording and one in the bin are not mentioned. |

For each file, or for all ticked at once, a person can choose:

- **Language.** The default is "Detect automatically"; the list then says, for example, "Hindi,
  detected". A chosen language is kept.
- **Private.** Off by default.

The line "The people in these recordings agreed to be recorded and transcribed." is ticked in advance.
Without it nothing can be sent. Each saved recording gets its own entry in the consent ledger
(`Consent`, subject `RECORDING`, basis `VERBAL_RECORDED`).

Each file is saved as soon as its upload ends. Leaving the page with unsaved files asks first. When the
connection comes back, the browser tries the failed files again.

On Android other apps can send files here with "Share to". The phone keeps its own copy of each file
and sends it through the outbox, also after the app was closed.

## What happens to a recording

1. It is transcribed.
2. It is put into English, whatever the general translation switch says. Speech that is already
   English stays as it is.
3. It gets a name.
4. When everything a person uploaded is through, they get one message, for example "38 of 40 recordings
   are ready, 2 need a look".

A recording without speech ends as "No speech" and keeps its file name. "Try all failed again" sends
the failed ones once more, at most 500 at a time.

### Names

A name has up to five parts: kind, date, place, craft, subject. An example is
`Interview_2026-12-28_Bagru-Jaipur_Hand-Block-Printing_Indigo-Vat`.

- The kind is `Interview`, `Group-Interview` (more than two speakers) or `Recording`.
- Place, craft and subject come only from what was said, or from the record it is linked to. A part
  nobody mentioned is left out. With none of the three, the file name stays.
- The date comes from inside the file or from its name. The date of the copy on the disk is never used.
- Equal names get `_2`, `_3` and so on.
- A name typed by a person is never replaced. "Use the original name" goes back to the file name, and
  that counts as a person's choice too.

## Who sees and changes what

| | Uploader | Administrator | Others with the right | Person it is shared with |
|---|---|---|---|---|
| Open, play, download | yes | yes | yes, unless private | yes |
| Share | yes | yes | yes, unless private | only with the right |
| Rename, correct, transcribe again, private, link, delete | yes | yes | no | no |
| See who downloaded it | no | yes | no | no |

The page opens on "My uploads". "All uploads" also shows who uploaded each one.

**Sharing** is by name, one recording or several. The person is told at once and can open, play and
download, nothing else. They find the recording from the message and on the Sharing page. The uploader
and administrators can end any share; others can end only the ones they made.

**Private** hides a recording from everybody except its uploader, the people the uploader chose and the
administrators. Making it private ends shares made by anybody else.

**Nowhere else.** `MediaFile.apart` is true for these recordings. Media lists, search, counts, the Data
page, exports, reports, Ask the archive and field voices leave them out.

## Linking to a record

A recording can be linked to an artisan, workshop, craft, tool, product, process or questionnaire that
the person may edit. Several can be linked together: all of them or none.

- A private recording has to be made not private first. A linked one can't be made private.
- Once linked, everybody who can see the record sees the recording and its transcript. It also stays in
  this list, with the record's name on it.
- "Unlink" takes it out of the record and hides it everywhere else again.
- A recording filed as an answer in an interview can't be linked, unlinked or deleted here. It has to
  be taken out of the interview first.

## Downloads and search

One recording can be downloaded as the recording itself or as its transcript: `.docx`, `.pdf`, `.txt`,
`.md`, `.xlsx`, `.srt` or `.vtt`. Up to 50 recordings come together as one ZIP. Each download is noted
with person, file type and time; administrators see the last 200 on the recording's page.

Search looks in the name, the file name, the uploader's name and, from two letters on, in what was
said, in the original and in English. It finds only recordings the person may open.

## Bin and delete for good

"Delete" puts a recording in the bin for 30 days and cancels its waiting work. If it is linked, it
disappears from the record too. "Put back" restores it. The uploader sees their own bin;
administrators see everybody's.

"Delete for good" works only from the bin. After 30 days the queue worker does the same by itself.

| Goes | Stays |
|---|---|
| The recording's row, its name, shares and download history | Its consent entries (`Consent`) |
| Transcript, English, summary, jobs and waveform | The notes of what was spent (`SttUsage`, `TranscriptSpend`), without the text |
| The cached transcript of the same file | Messages already sent; a share message holds the recording's name |
| The stored file and files made from it, if no other row uses them | Craft terms heard in it (`TranscriptGlossaryTerm`), no longer shown in the glossary if nothing else uses them |

The backups keep more for a while. By `infra/terraform/backups.tf`, a deleted file stays as an older
version for 90 days, in the media bucket and in the off-site copy, and the weekly database dumps are kept
for 365 days. Nobody can reach these from the portal; an operator can.

## The queue: order and waiting

Ordinary interviews go first, in both steps. The lower number is taken first:

| Step | Interview | These recordings |
|---|---|---|
| Transcribe | 50 | 90 |
| English and summary | 80 | 90 |

The page has no limit of its own on how many recordings wait.

| What | Effect on these recordings |
|---|---|
| Night window | None. They run at any hour. |
| Transcription paused by an administrator | They are not transcribed until it is un-paused. |
| Monthly budget used up | They are still transcribed; only the English waits. The list says so. Ordinary recordings are not transcribed. |
| The month after that | The pause stays set until somebody un-pauses it, and then counts as an ordinary pause. New recordings wait; English that was held back goes on. |
| No key for the transcription service | They wait and are tried again every hour. They don't fail. |

## Switching the page off

`TRANSCRIBE_RECORDINGS_ENABLED=false` (default `true`, see [ENVIRONMENT.md](ENVIRONMENT.md)) takes the
right from everybody, administrators included. The tile, the page's lists and adding are gone after the
API and the queue worker restart. Nothing is deleted:

- linked recordings stay in their records;
- people with whom a recording was shared still find it on the Sharing page;
- uploaders and administrators can still open a recording by its address;
- work already in the queue is finished, and the bin is still emptied after 30 days.

## What the server needs

- **ffmpeg is optional.** The deploy installs it if it is missing and there is room, and goes on without
  it. Without it the date inside a file can't be read, and a video goes to the transcription service as
  it is.
- **The migration only adds**: two columns (`AccessRoster.transcribeRecordings`, `MediaFile.apart`) and
  three tables (`TranscribeRecording`, `TranscribeRecordingShare`, `TranscribeRecordingDownload`). Older
  code runs on the new tables, so it need not be undone.

## Libraries and licences

| Library | Used for | Licence |
|---|---|---|
| libarchive.js 2.0.2 | 7Z and RAR in the browser | MIT; contains libarchive, BSD 2-Clause |
| Mediabunny 1.66.8 | The sound of a large video in the browser | Mozilla Public License 2.0 |
| `me.zhanghai.android.libarchive` 1.1.7 | Archives on Android | not recorded in `NOTICE` |

The two web libraries load only when such a file is chosen. Their notices are in [`../NOTICE`](../NOTICE).
ZIP, TAR and TAR.GZ are read in the browser without a library.

## How this document is kept true

| Claim | Kept true by |
|---|---|
| Who sees, changes, shares and links; names; search; bin; order; waiting; the switch | `backend/tests/test_transcribe_recordings_db.py` |
| The Android half | `RecordingsTest.kt` in the Android unit tests |
| Both portals run the same code | `shared/backend-common.sha256`, `shared/web-common.sha256`, `shared/android-common.sha256` |
| The archive limits, the 1 GB limit and the library versions | Nothing automatic. Compare with `frontend/lib/recordings/archive.ts`, `frontend/lib/recordings/candidates.ts` and `NOTICE`. |

Read it again when the right, the bin, the queue order, the budget pause or a library changes.
