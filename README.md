<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/hero-dark.svg">
  <img src="docs/readme-kit/assets/hero-light.svg" width="100%" alt="Field Repository: living craft documentation, captured in the field, transcribed into English and kept as a research-ready dataset">
</picture>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://readme-typing-svg.demolab.com?font=Plus+Jakarta+Sans&weight=600&size=20&duration=2800&pause=900&color=C090F5&center=true&vCenter=true&width=760&lines=Record+the+artisan%2C+the+craft+and+the+place;Interviews+that+transcribe+themselves;Every+voice+in+English%2C+turn+by+turn;Works+where+there+is+no+signal;A+dataset+ready+for+research">
    <img src="https://readme-typing-svg.demolab.com?font=Plus+Jakarta+Sans&weight=600&size=20&duration=2800&pause=900&color=762CB1&center=true&vCenter=true&width=760&lines=Record+the+artisan%2C+the+craft+and+the+place;Interviews+that+transcribe+themselves;Every+voice+in+English%2C+turn+by+turn;Works+where+there+is+no+signal;A+dataset+ready+for+research" alt="Record the artisan, the craft and the place. Interviews that transcribe themselves. Every voice in English, turn by turn. Works where there is no signal. A dataset ready for research.">
  </picture>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Web-Next.js_16-1E1B2E?style=for-the-badge&labelColor=762CB1" alt="Web: Next.js 16">
  <img src="https://img.shields.io/badge/API-FastAPI_·_Python_3.15-1E1B2E?style=for-the-badge&labelColor=762CB1" alt="API: FastAPI on Python 3.15">
  <img src="https://img.shields.io/badge/Android-Kotlin_·_Compose-1E1B2E?style=for-the-badge&labelColor=762CB1" alt="Android: Kotlin and Compose">
  <img src="https://img.shields.io/badge/Release-0.0.14-1E1B2E?style=for-the-badge&labelColor=762CB1" alt="Release 0.0.14">
  <img src="https://github.com/craftecosystem-ui/documentation-portal/actions/workflows/checks.yml/badge.svg?branch=main" alt="Checks">
</p>

The **Field Repository** is the documentation portal of the AI Centre of Excellence at IIT Kharagpur.
Researchers record artisans, crafts, workshops, products, tools and processes, run structured
interviews that transcribe and translate themselves, send the work up a review ladder, and export a
research-ready dataset. The web app and the Android app share one API, and the Android app keeps
working where the craft actually happens: in a village with no signal.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/stats-dark.svg">
  <img src="docs/readme-kit/assets/stats-light.svg" width="100%" alt="At a glance: six role tiers, two clients, eight record types, capture offline">
</picture>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/divider-dark.svg">
  <img src="docs/readme-kit/assets/divider-light.svg" width="100%" alt="">
</picture>

## <img src="docs/readme-kit/assets/icons/sparkles.svg" width="32" align="top" alt="">&nbsp; What it does

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/cards-dark.svg">
  <img src="docs/readme-kit/assets/cards-light.svg" width="100%" alt="What the Field Repository does: capture, offline, interviews, transcripts, review and the dataset">
</picture>

| Area | What a researcher gets | Read more |
|---|---|---|
| Records | Artisans, crafts, workshops, products, tools, processes, interviews and media, each linked to the others when it is saved | [WALKTHROUGH.md](docs/WALKTHROUGH.md) |
| Crafts | One master list from the Ministry of Textiles (Annexure I): 9 categories, their sub-categories and every craft with its states and GI status | [CRAFTS.md](docs/CRAFTS.md) |
| Interviews | Questionnaire v2 on one shared engine: sessions, takes, coverage, canonical answers, chips and filters | [questionnaire/API.md](docs/questionnaire/API.md) |
| Transcripts | Scribe v3 words, Gemini 3.8 Flash English, a viewer that follows the audio, Ask, quote cards and a craft glossary | [TRANSCRIPT_PIPELINE.md](docs/TRANSCRIPT_PIPELINE.md) |
| Review | A six-tier ladder; each tier reviews the one below | [PERMISSIONS.md](docs/PERMISSIONS.md) |
| Data | A browser laid out as folders, report workbooks, and a streaming dataset API | [DATASET_API.md](docs/DATASET_API.md) |
| Field app | Android with an offline outbox, on-device dictation and card QR scanning | [android/README.md](android/README.md) |

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/divider-dark.svg">
  <img src="docs/readme-kit/assets/divider-light.svg" width="100%" alt="">
</picture>

## <img src="docs/readme-kit/assets/icons/workflow.svg" width="32" align="top" alt="">&nbsp; How it works

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/pipeline-dark.svg">
  <img src="docs/readme-kit/assets/pipeline-light.svg" width="100%" alt="How a recording travels: capture, sync, transcribe, review, dataset">
</picture>

Both clients call one FastAPI service behind CloudFront. Media never passes through the API: the
client asks for a signed URL and uploads straight to S3, then confirms. A separate queue worker does
the slow work (transcription, translation, measurement), so a request never waits on ffmpeg or a
model.

```mermaid
%%{init: {"theme":"base","fontFamily":"Inter, ui-sans-serif, system-ui, -apple-system, Segoe UI, Roboto, Helvetica, Arial, sans-serif","themeVariables":{"fontSize":"15px","primaryColor":"#F2E9FE","primaryTextColor":"#1E1B2E","primaryBorderColor":"#9148D2","secondaryColor":"#FAEECD","secondaryTextColor":"#1E1B2E","secondaryBorderColor":"#CD9200","tertiaryColor":"#F3F1FA","tertiaryTextColor":"#1E1B2E","tertiaryBorderColor":"#A7A3BC","mainBkg":"#F2E9FE","nodeBorder":"#9148D2","nodeTextColor":"#1E1B2E","lineColor":"#AA69E9","textColor":"#857F9E","edgeLabelBackground":"#F9F5FF","clusterBkg":"#F9F5FF","clusterBorder":"#D6B6FB","titleColor":"#762CB1"}}}%%
flowchart TD
  subgraph Clients
    W["Web<br/>Next.js on Vercel"]
    A["Android<br/>Kotlin + Compose"]
  end
  subgraph AWS["AWS ap-south-1"]
    CF["CloudFront<br/>dual-stack HTTPS"]
    NX["nginx<br/>origin lock"]
    API["FastAPI<br/>blue / green :8000 :8001"]
    Q["Queue worker<br/>fieldrepo-queue"]
    S3[("S3<br/>media + backups")]
  end
  PG[("Supabase Postgres 17")]
  EL["ElevenLabs<br/>Scribe v3"]
  GM["Gemini<br/>3.8 Flash"]
  W -->|proxy.ts, HttpOnly cookie| CF
  A -->|outbox, idempotency keys| CF
  CF --> NX --> API
  API --> PG
  Q --> PG
  W -. signed PUT .-> S3
  A -. signed PUT .-> S3
  Q --> S3
  Q -->|consent re-read| EL
  Q -->|turns to English| GM
  classDef accent fill:#762CB1,stroke:#5F1C93,color:#FFFFFF
  classDef gold fill:#FAEECD,stroke:#CD9200,color:#1E1B2E
  class API accent
  class PG,EL,GM gold
```

| Layer | What runs there | Where it is described |
|---|---|---|
| Web | Next.js 16, Tailwind 4, framer-motion; the session lives in an HttpOnly cookie and every call goes through `frontend/proxy.ts` | [DEPLOYMENT_VERCEL.md](docs/DEPLOYMENT_VERCEL.md) |
| Android | Kotlin, Jetpack Compose, target SDK 37; an outbox that replays with idempotency keys | [android/README.md](android/README.md) |
| Edge | CloudFront, dual-stack so IPv6-only mobile networks reach it; the box answers CloudFront alone | [INFRA_ORIGIN_LOCK.md](docs/INFRA_ORIGIN_LOCK.md) |
| API | FastAPI on CPython 3.15.3, Prisma, two loopback ports behind nginx for zero-downtime releases | [ARCHITECTURE.md](docs/ARCHITECTURE.md) |
| Queue | `python -m app.worker` as its own systemd unit: transcription, translation, measurement, backfill | [MEDIA_PIPELINE.md](docs/MEDIA_PIPELINE.md) |
| Data | Supabase Postgres 17 in ap-south-1 with RLS on every table; media in S3 | [DATA_MODEL.md](docs/DATA_MODEL.md) |

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/divider-dark.svg">
  <img src="docs/readme-kit/assets/divider-light.svg" width="100%" alt="">
</picture>

## <img src="docs/readme-kit/assets/icons/languages.svg" width="32" align="top" alt="">&nbsp; Transcripts and AI

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/pipeline-transcript-dark.svg">
  <img src="docs/readme-kit/assets/pipeline-transcript-light.svg" width="100%" alt="How a recording becomes English: upload, consent, Scribe v3, Gemini, the viewer">
</picture>

Every recording a researcher ticks for **Transcribe and translate** (audio or video) goes through the
same two queue steps, in both portals, from code shared byte for byte with the designer portal.

```mermaid
%%{init: {"theme":"base","fontFamily":"Inter, ui-sans-serif, system-ui, -apple-system, Segoe UI, Roboto, Helvetica, Arial, sans-serif","themeVariables":{"fontSize":"15px","primaryColor":"#F2E9FE","primaryTextColor":"#1E1B2E","primaryBorderColor":"#9148D2","lineColor":"#AA69E9","textColor":"#857F9E","noteBkgColor":"#FAEECD","noteTextColor":"#1E1B2E","noteBorderColor":"#CD9200","actorBkg":"#F2E9FE","actorBorder":"#9148D2","actorTextColor":"#1E1B2E","actorLineColor":"#AA69E9","signalColor":"#AA69E9","signalTextColor":"#857F9E","labelBoxBkgColor":"#F2E9FE","labelBoxBorderColor":"#9148D2","labelTextColor":"#1E1B2E","loopTextColor":"#857F9E","activationBkgColor":"#E7D5FE","activationBorderColor":"#9148D2","sequenceNumberColor":"#FFFFFF"}}}%%
sequenceDiagram
  autonumber
  participant C as Client
  participant API
  participant Q as Queue worker
  participant EL as Scribe v3
  participant GM as Gemini 3.8 Flash
  C->>API: media/complete with TRANSCRIPTION
  API-->>C: Queued
  Q->>Q: Re-read consent, check the budget
  Q->>EL: Audio, or a video's sound only, with key terms
  EL-->>Q: Words and speakers
  Q->>Q: Store a TranscriptVersion of turns
  Q->>GM: Turns not already in English
  GM-->>Q: English per turn, summary, quotes, craft terms
  Note over Q,GM: 3.7 Flash answers when 3.8 returns 404
  C->>API: Open the transcript
  API-->>C: Ready
```

```mermaid
%%{init: {"theme":"base","fontFamily":"Inter, ui-sans-serif, system-ui, -apple-system, Segoe UI, Roboto, Helvetica, Arial, sans-serif","themeVariables":{"fontSize":"15px","primaryColor":"#F2E9FE","primaryTextColor":"#1E1B2E","primaryBorderColor":"#9148D2","lineColor":"#AA69E9","textColor":"#857F9E","transitionColor":"#AA69E9","transitionLabelColor":"#857F9E","stateLabelColor":"#1E1B2E","stateBkg":"#F2E9FE","compositeBackground":"#F9F5FF","compositeTitleBackground":"#F2E9FE"}}}%%
stateDiagram-v2
  [*] --> WaitingForConsent: a subject refused
  [*] --> Queued
  WaitingForConsent --> Queued: consent given
  Queued --> Transcribing: worker picks it up
  Transcribing --> Translating: words stored
  Translating --> Ready: English written
  Transcribing --> NeedsAttention: provider failed
  Translating --> NeedsAttention: declined or failed
  NeedsAttention --> Queued: Retry
  Ready --> [*]
```

| Feature | What it does | Model or engine | Who sees it |
|---|---|---|---|
| Transcription | Words, speakers and timings; key terms from the artisan, the craft, the glossary and the master list | ElevenLabs Scribe v3; Deepgram Nova-3 and Whisper further down the admin-ranked chain | everyone who may read the recording |
| Translation | English for every turn; turns already in English are marked and not sent | Gemini 3.8 Flash, falling back to 3.7 Flash | everyone who may read it |
| Summary and quotes | Five summary lines and up to five key quotes with their English; edit and regenerate on web and Android | Gemini 3.8 Flash | uploader and admins edit |
| Refine | Rewrites a stored transcript as clean dialogue, optionally translated; approve or reject the result | Gemini 3.8 Flash | uploader and content admins |
| Ask | Answers a question from this one transcript, with citations | Gemini 3.8 Flash | readers |
| Autodraft | Drafts answers to a questionnaire take's open questions; a person accepts each one | Gemini 3.8 Flash | researchers |
| Quote cards | An image (and audio clip) of a quote; refused when the artisan withdrew consent | rendered on the server | readers |
| Craft glossary | Craft terms heard across transcripts, with how often | from the Gemini pass | readers |
| Grid measurement | Length and breadth from one top-down photo on a grid sheet, height from a side photo | `gemini-3.5-flash-lite` (`GEMINI_MEASUREMENT_MODEL`), 3.7 Flash on 404 | the form that asked |
| Dictation | Speak into any prose field on Android | this app's own speech pack where one is on for the language, then the phone's on-device pack, then the network recogniser ([SPEECH_PACKS.md](docs/SPEECH_PACKS.md)) | the person typing |
| Card scanning | Reads an artisan card's signed QR | ML Kit barcode scanning, on the phone | Android |
| Voice Isolator | Cleans a transcribed recording into a copy beside the original | ElevenLabs Voice Isolator | built, switched off |

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/cards-ai-dark.svg">
  <img src="docs/readme-kit/assets/cards-ai-light.svg" width="100%" alt="The AI in the Field Repository: transcription, translation, Ask, autodraft, quote cards, consent and budget">
</picture>

**Provider defaults.** Every text job on the deployment's key runs on Gemini first. OpenAI
(`gpt-6-luna`, GPT-6 Luna) and Anthropic (`claude-sonnet-5-5`, Claude Sonnet 5.5) are used only when
an operator sets `AI_TEXT_PROVIDER`, or when a researcher brings their own key and picks them.

**Consent and money.** Consent is re-read immediately before every external send: both queue steps,
retranslate, Ask, autodraft and quote cards. Spend is counted per portal against a monthly budget
(USD 100 by default): admins get one notice at 80 %, and at 100 % transcription pauses and translation
waits. A provider's HTTP 402 holds the job for 15 minutes without spending an attempt. Cost and model
badges are shown to Admin, Master Admin and Ministry Admin only.

### The transcript viewer

| On web and Android | |
|---|---|
| Karaoke | The word being spoken lights up as the audio or video plays |
| Auto-follow | The view scrolls with playback and lets go the moment the reader scrolls |
| Reading mode | Prose without the timing chrome, for reading an interview straight through |
| Marks | Marked points on the timeline, mark bubbles, an all-marks toggle, a colour per speaker |
| Editing | Per-turn edits with history; an edited original marks its English out of date |
| Speakers | Rename once and it applies to every turn, version and copy |
| Copy and download | Original, English or both, as Markdown, Word, SRT or VTT |
| Declined English | When Gemini declines, an editor can paste or type the English |

### Uploads and the admin switches (since 4 Nov 2026)

Each audio or video file carries its own **Transcribe and translate** box at upload, on web and
Android; nothing is queued that nobody asked for. Video is transcribed as its sound only, and the
stored video is never changed. A master admin has three switches, all **off** by default:

| Switch | When on |
|---|---|
| Transcribe and translate all new videos | every new video is queued, whatever the box at upload says |
| Transcribe and translate all new audio | the same for audio |
| Transcribe and translate all previously uploaded media | the queue worker backfills, oldest first, at most 25 open jobs at a time, inside the month's budget, after showing the estimate and asking first |

The backfill switch stays off in production until its dry run has been reviewed (launch list D40).

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/divider-dark.svg">
  <img src="docs/readme-kit/assets/divider-light.svg" width="100%" alt="">
</picture>

## <img src="docs/readme-kit/assets/icons/notebook-pen.svg" width="32" align="top" alt="">&nbsp; Questionnaires

Questionnaire v2 runs on one engine shared with the designer portal: the backend package
`backend/app/questionnaire/`, its Android tree, and the web screens are copied from designer-portal
and pinned by `shared/questionnaire.sha256` and `shared/android-questionnaire.sha256`. Every
feature is registered in `shared/questionnaire-features.json` and tagged by at least one test on
any of the four clients (two webs, two apps).

```mermaid
%%{init: {"theme":"base","fontFamily":"Inter, ui-sans-serif, system-ui, -apple-system, Segoe UI, Roboto, Helvetica, Arial, sans-serif","themeVariables":{"fontSize":"15px","primaryColor":"#F2E9FE","primaryTextColor":"#1E1B2E","primaryBorderColor":"#9148D2","lineColor":"#AA69E9","textColor":"#857F9E","attributeBackgroundColorOdd":"#FFFFFF","attributeBackgroundColorEven":"#F9F5FF","relationColor":"#AA69E9","relationLabelBackground":"#F9F5FF","relationLabelColor":"#1E1B2E"}}}%%
erDiagram
  QUESTIONNAIRE ||--o{ SECTION : has
  SECTION ||--o{ QUESTION : asks
  QUESTIONNAIRE ||--o{ SESSION : "is run as"
  SESSION ||--o{ RECORDING : "holds takes"
  RECORDING ||--o{ TARGET : "answers a section or question"
  SESSION ||--o{ RESPONDENT : "with artisans and guests"
  QUESTION ||--o{ ANSWER : "has one canonical"
  RECORDING ||--o| TRANSCRIPT : "becomes"
```

| | |
|---|---|
| Sessions and takes | A session is one sitting; each take is a recording aimed at a section or a question |
| Coverage | Computed from the takes and answers, never typed; each coverage cell lists its recordings |
| Canonical answers | One answer per question per artisan, with revisions and machine-suggested labels |
| Chips | Every recording carries chips in a fixed order: targets, questionnaire, people, date, captured, workshop, language, duration |
| Filters | The same chips filter sessions and recordings on every surface, searched on the server as you type |
| Offline | Takes stay on the phone in the outbox until they upload; a session started offline syncs whole |

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/divider-dark.svg">
  <img src="docs/readme-kit/assets/divider-light.svg" width="100%" alt="">
</picture>

## <img src="docs/readme-kit/assets/icons/database.svg" width="32" align="top" alt="">&nbsp; Data, exports and the field app

| Capability | Web | Android | How |
|---|:---:|:---:|---|
| Capture every record type with media and GPS | ✓ | ✓ | one form contract per record, shared as JSON |
| Save without signal, sync later | ✓ | ✓ | an outbox (IndexedDB on the web, on-disk on the phone) replayed with idempotency keys |
| Dictate into any prose field | ✓ | ✓ | on Android a speech pack on the phone is tried first |
| Scan an artisan card | ✓ | ✓ | a signed QR; ML Kit on the phone |
| Transcript viewer, edits and downloads | ✓ | ✓ | the shared transcript contract |
| Summary edit and regenerate, Refine | ✓ | ✓ | the same routes and wording |
| Data browser and report workbooks | ✓ | ✓ | `GET /api/data/*` |
| Coverage map with zoom | ✓ | ✓ | per-district counts |

- **Data** (`/data`, since 5 Nov 2026): one search box on top that searches artisans, tools, crafts, recordings
  and transcripts (unified search with This portal / Both portals, filter chips, result-type pills,
  highlighted snippets, *Play from mm:ss* and *Open in Data*; the legacy search answers while the
  unified flag is off). Every review status can be chosen (All, Approved, Pending, Needs revision,
  Rejected). The folder card shows size by type, *Report (.xlsx)* and one *Download folder · size*;
  record details sit under it, then one Files / Tables / Transcripts tab strip, a sticky selection
  bar and a single downloads tray that queues every download, keeps going across tabs, shades saved
  items green and failed ones red, and asks before the tab closes. Reports are fetched, checked for a
  real workbook and only then saved, with a red card, auto retry and *Try now* when a build fails.
  The preview plays audio and video beside the transcript (waveform, speakers with talk time, find
  N of M, Original / English / Side by side, `?t=` time links, a mini player while browsing).
  Ctrl/Cmd+K jumps anywhere; `?` lists the shortcuts. Zips still stream to disk in a background
  worker and Save to a folder resumes. See [DATA_EXPLORER.md](docs/DATA_EXPLORER.md) and
  [DATA_EXPLORER_WEB.md](docs/DATA_EXPLORER_WEB.md).
- **Android data browser**: the *Data* screen puts the tree first with search as its toolbar and one
  *Download* button. Zips run in the background with a notification and Cancel, and keep going when the
  app is left ([Play declaration](docs/ANDROID_BACKGROUND_DOWNLOADS.md)).
- **Tools across workshops** (since 4 Nov 2026): a tool linked to several artisans shows under every workshop
  those artisans belong to, on every read surface: the data browser, reports and `.xlsx`, the folder
  zip, the dataset bundle, the tools filters, both searches and the datasets API. The tool sheet's
  **Linked workshops** column names the tool's own workshop and every workshop of its artisans, and
  **Artisan** names every linked artisan, both pruned to what the reader may see
  ([DATA_MODEL.md](docs/DATA_MODEL.md#where-a-linked-tool-shows-up-added-2026-11-04)).
- **Dataset API** (`/api/datasets`): for machines, behind admin credentials. Streams NDJSON or CSV
  with no row cap, keyset-paged, and sends `X-Dataset-Total` so a client can prove a download is
  complete. Artisan identity numbers are masked by default.
- **Crafts**: 455 crafts in 9 categories and 36 sub-categories, 209 of them GI-tagged, identical in
  both portals and served from `GET /crafts/catalogue` with an `ETag`.
- **For the Ministry**: the craft list is the Ministry of Textiles' own (Annexure I), and this portal
  can feed per-district aggregate counts (no ids, no names) to the designer portal's Ministry coverage
  map through a signed peer route, switched on by `CROSS_PORTAL_COVERAGE_ENABLED` on both servers.
  Artisan identity links and one search across both portals are built the same way, each behind its
  own switch.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/divider-dark.svg">
  <img src="docs/readme-kit/assets/divider-light.svg" width="100%" alt="">
</picture>

## <img src="docs/readme-kit/assets/icons/server.svg" width="32" align="top" alt="">&nbsp; Server, releases and safety

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/cards-ops-dark.svg">
  <img src="docs/readme-kit/assets/cards-ops-light.svg" width="100%" alt="How the Field Repository is run: blue/green releases, backups, origin lock, two-step sign-in, RLS and comment-free code">
</picture>

```mermaid
%%{init: {"theme":"base","fontFamily":"Inter, ui-sans-serif, system-ui, -apple-system, Segoe UI, Roboto, Helvetica, Arial, sans-serif","themeVariables":{"fontSize":"15px","primaryColor":"#F2E9FE","primaryTextColor":"#1E1B2E","primaryBorderColor":"#9148D2","lineColor":"#AA69E9","textColor":"#857F9E","edgeLabelBackground":"#F9F5FF","clusterBkg":"#F9F5FF","clusterBorder":"#D6B6FB","titleColor":"#762CB1"}}}%%
flowchart TD
  P([Push to main]) --> C{Checks green?}
  C -->|no| X[Nothing ships]
  C -->|yes| V["Release venv built on the runner"]
  V --> M["Migrate while the live port serves"]
  M --> I["Start the idle port"]
  I --> H{"/health answers?"}
  H -->|no| K[nginx stays on the old port]
  H -->|yes| S["nginx switches, old port stops"]
  S --> F[Web deploys next]
  classDef accent fill:#762CB1,stroke:#5F1C93,color:#FFFFFF
  class S accent
```

| Server | Value |
|---|---|
| Box | one EC2 `t3.medium` (2 vCPU, 4 GiB) on Ubuntu 26.04, encrypted gp3 root |
| Interpreter | upstream CPython 3.15.3 from a checksum-pinned python-build-standalone build, the release CI tests |
| Releases | blue/green on ports 8000 and 8001 behind nginx; `backend/deploy/blue_green.sh rollback` goes back |
| Release venv | built on the GitHub runner and named after the interpreter, the lock and the schema; a code-only release ships none |
| Prisma | `prisma.types` loads lazily (`backend/app/prisma_lazy_types.py`), so neither process imports 28 MB of TypedDicts at start; migrations run through `python -m app.prisma_cli` |
| Memory | API 211 MB + query engine 42 MB, worker 130 MB + 24 MB (PSS); 785 MB of 1.9 GB used, 56 MB of swap (measured 4 Nov 2026, on the t3.small the t3.medium replaced on 8 Nov) |
| Work files | transcription temp files live in one capped directory (`backend/app/transcription/workdir.py`, 2 GiB, stale after 3 h) and are cleaned up |
| Queries | list pages and the Data page were rewritten to load what they show; report builds are serialised behind a semaphore |
| Backups | `pg_dump` to S3 every night at 03:17 IST, a weekly copy kept for a year, and a freshness check every afternoon that fails loudly |

| Safety | |
|---|---|
| Sign-in | Google, Microsoft, Yahoo or a password; an access roster decides who may enter |
| Two-step | TOTP with recovery codes; secrets sealed with `TWO_FACTOR_ENCRYPTION_KEY`, backed up in SSM |
| Roles | six tiers, enforced on the server; the clients only mirror them |
| Aadhaar | never stored: an HMAC fingerprint, shared with the designer portal, finds duplicates |
| Database | Supabase with RLS on every table and the anon role revoked; the API is the only door |
| Origin | the box answers CloudFront alone (`X-Origin-Verify` plus a prefix-list security group); SSH opens per deploy for one runner |
| Consent | one consent ledger; every external AI send re-reads it |

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/divider-dark.svg">
  <img src="docs/readme-kit/assets/divider-light.svg" width="100%" alt="">
</picture>

## <img src="docs/readme-kit/assets/icons/code.svg" width="32" align="top" alt="">&nbsp; Built with

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://skillicons.dev/icons?i=nextjs,react,ts,tailwind,py,fastapi,postgres,prisma,kotlin,androidstudio,aws,terraform,nginx,githubactions,vercel&theme=dark&perline=15">
    <img src="https://skillicons.dev/icons?i=nextjs,react,ts,tailwind,py,fastapi,postgres,prisma,kotlin,androidstudio,aws,terraform,nginx,githubactions,vercel&theme=light&perline=15" alt="Next.js, React, TypeScript, Tailwind, Python, FastAPI, Postgres, Prisma, Kotlin, Android, AWS, Terraform, nginx, GitHub Actions, Vercel">
  </picture>
</p>

## <img src="docs/readme-kit/assets/icons/terminal.svg" width="32" align="top" alt="">&nbsp; Quick start

Tests and builds run on GitHub Actions; this is for a developer who wants the stack on their own
machine. The full reference is [ENVIRONMENT.md](docs/ENVIRONMENT.md) and [DOCKER.md](docs/DOCKER.md).

1. Start Postgres 17 (on host port `55432`) and the S3 stand-in (`9000`, console `9001`):

   ```sh
   docker compose up -d
   ```

2. Run the API on CPython 3.15 (on Windows, leave `uvloop` out of the lock first):

   ```sh
   cd backend
   cp .env.example .env
   python3.15 -m venv .venv && . .venv/bin/activate
   pip install -r requirements.lock && pip install --no-deps -e .
   python scripts/generate_prisma_client.py --schema prisma/schema.prisma
   python -m app.prisma_cli migrate deploy --schema=prisma/schema.prisma
   python scripts/seed_admin.py
   uvicorn app.main:app --reload --port 8000
   ```

   `ADMIN_PASSWORD` has no default; the seed refuses to run without one. `BACKEND_EXPOSE_DOCS=true`
   opens `/docs` locally; it is off by default so a deployment does not publish its schema.

3. Run the web app on Node 26:

   ```sh
   cd frontend
   cp .env.local.example .env.local
   npm install
   npm run dev
   ```

   `NEXT_PUBLIC_API_URL` is the API's origin only; `lib/api.ts` adds `/api` itself.

4. Open the `android/` folder in Android Studio, or point a build at your machine with
   `apiBaseUrl=http://10.0.2.2:8000/api/` in `android/local.properties`. The release build talks to
   `https://d2b34i3e92al6i.cloudfront.net/api/`.

## <img src="docs/readme-kit/assets/icons/book-open.svg" width="32" align="top" alt="">&nbsp; Documentation

[docs/README.md](docs/README.md) is the index. The ones people reach for first:

| Question | Read |
|---|---|
| How do I hand the app to a researcher? | [RESEARCHER_GUIDE.md](docs/RESEARCHER_GUIDE.md) |
| What does each screen ask for? | [WALKTHROUGH.md](docs/WALKTHROUGH.md) |
| How does the system fit together? | [ARCHITECTURE.md](docs/ARCHITECTURE.md) |
| How does a recording become English? | [TRANSCRIPT_PIPELINE.md](docs/TRANSCRIPT_PIPELINE.md) |
| Which AI features exist, and what do they cost? | [AI_FEATURES.md](docs/AI_FEATURES.md) |
| What is stored? | [DATA_MODEL.md](docs/DATA_MODEL.md) |
| Who may do what? | [PERMISSIONS.md](docs/PERMISSIONS.md) |
| How is it secured? | [SECURITY.md](docs/SECURITY.md) |
| Every environment variable | [ENVIRONMENT.md](docs/ENVIRONMENT.md) |
| How does CI gate a release? | [CI.md](docs/CI.md) |
| Who merges, how commits look, which CI tier runs? | [WAY_OF_WORKING.md](docs/WAY_OF_WORKING.md), [CI.md](docs/CI.md) §1.8 |
| How is the Android app released? | [RELEASING.md](docs/RELEASING.md) |
| How is the API box deployed? | [backend/DEPLOY_AWS.md](backend/DEPLOY_AWS.md) |
| Counts: models, endpoints, tests | [REPO_FACTS.md](docs/REPO_FACTS.md), generated |
| How are these READMEs built? | [readme-kit/README_STYLE.md](docs/readme-kit/README_STYLE.md) |

## <img src="docs/readme-kit/assets/icons/rocket.svg" width="32" align="top" alt="">&nbsp; Status

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/timeline-dark.svg">
  <img src="docs/readme-kit/assets/timeline-light.svg" width="100%" alt="Releases since the 9 Nov 2026 version reset: 0.0.1 the new line, 0.0.2 Scribe v3 everywhere, 0.0.5 the take interview redesign, 0.0.8 field voices for KalaVigyan, 0.0.9 the feature programme, 0.0.10 Android uploads that resume, 0.0.12 traces without surface texture">
</picture>

| Release | Android code | What it brought |
|---|---:|---|
| 0.0.1 | 37 | the version line restarts at 0.0.1 (after 0.0.16; the earlier 0.0.17 branch was never released and is folded in), with versionCodes still rising (DR 42, FR 37) so every phone updates. Questionnaires: opening any form from Forms no longer closes the app (the form view no longer nests its own scroll inside the Forms tab); the sessions home fills the screen with one scroll, so New session and New form sit above the navigation; the filter sheet no longer jitters when swiped; a session's place uses the artisan record's location card, Captured at included, filled from this device on a new session and pre-filled on edit; the artisan picker lists the chosen workshop's or design workshop's artisans first, with Show from all records; a session carries its crafts, filled from its artisans and editable, shown on the session, its lists and the report (migration `session_crafts`, backfilled); the 4th Craft Toolkit Workshop form is shared with everyone; ticks are the one straight mark everywhere; earlier APKs and server slots are cleared at deploy. Migration `20261213100000_session_crafts` |
| 0.0.2 | 38 | speech-to-text moves to ElevenLabs Scribe v3 (`scribe_v3`) on every surface, with `scribe_v2` as the retry when a request is refused; spend counts USD 0.25 an hour with key terms and USD 0.20 without, and a request carries up to 1,000 key terms; Android players fall back to another decoder when one fails; earlier transcripts keep their Scribe v2 badge, and Android shows the badge the server names |
| 0.0.3 | 39 | Android recording fixes: an unsaved clip is deleted only when the researcher discards it (leaving the screen used to delete every unsaved clip); a new take finalises the previous one before it starts, one microphone lock across the app, a microphone permission gate and specific start errors; a stale session edit is refetched and retried instead of a bare 409. Server (live 13 Nov): blank optional text is read as nothing and missing names come from the linked records, so the 0.0.2 app's tool saves no longer return 422; recordings no longer bump the session version; the chosen spoken language is sent to Scribe and the state guess is removed |
| 0.0.4 | 40 | Android sends no empty craft, artisan or place name: the tool and product bodies take the name from the catalogue, the picked artisan or nothing, so the server names it from the link; every refusal reaches the person as the server's own sentence, named by field, for 400, 409, 413 and 422 in snackbars, forms and the outbox, never "HTTP 422"; the web forms send no blank optional text and show refusals per field; a spoken-language picker (automatic, mixed, or a named language, suggested from the artisan's or researcher's last choice) on every recording and upload on web and Android, sent to Scribe as `language_code`, with the detected language and an uncertainty flag on the transcript and "Wrong language? Re-transcribe as…", which keeps the old version and re-runs translation and insights; update requests ignore create-only keys; the `request-contract` CI job validates every Android and web request body, filled and with blank optional text, against its backend model; the API box runs `client-refusals.timer`, which reports bursts of client 409, 413 and 422 refusals and staged-clip deletes from the nginx log |
| 0.0.5 | 41 | Take interview redesign on web and Android in both portals: Record by (Section or Question) on each session, synced and offline; sections open in place as an accordion under a sticky header with question progress; Record and Upload as an equal pair, with a section dock that becomes the recorder; a multi-file upload dialog that flags and skips files already uploaded; progress counts questions, and a section take answers every question in it; Review with Needs you, Still to ask and Finish; a People row with + Add; the session menu holds Record by, Edit details, Join code and QR and the destructive items; the sessions list has an Open today card with Continue at, and All, Open and Finished pills with server counts; Fill from profile in the question menu; Transcribe only switch (no automatic translation), including changes sent by the 0.0.4 app through the general settings. Migration `20261216100000_session_record_by`, no data step |
| 0.0.6 | 42 | Takes play in place: on the session screen, the take sheet and the Read view, on web and Android in both portals, a recorded take opens where it was recorded and plays and reads in the Data explorer's own player, waveform, transcript and states, embedded without its header and nav, one take open at a time with Open full view; a video take opens in the explorer's video stage; an open take stays open and playing when its upload lands, and closes when it leaves the list or Review opens; the explorer's preview, peaks, isolate and transcript routes open to anyone who may read the file; a recording with no speech reads No speech, finished and with no retry, in the transcript view, the data explorer and the data report, and a failed transcription job outranks a QUEUED left on its recording; contributors may fill empty fields and add to multi-value fields on others' records, and the workshop Edit level now edits any field; forms send only the fields that changed and keep their photos when a save is refused; the not-assigned message is checked fresh and gives the real reason; the take sheet's fill-from-recording panel is back; the New session form no longer shifts under a tap; data step: `python scripts/ops/repair_stale_queued_transcripts.py`. No migration |
| 0.0.7 | 43 | Whole-session takes on web and Android in both portals: the session screen lists them in their own Whole session block with Record and Upload as an equal pair; uploaded files show at once where they were attached, with progress, Retry and a confirmation when the batch lands; the Upload sheet says whether a duplicate is already in this list, on this device, in this session or in another one named by its title, with Open; the leave prompt says what happens to uploading and failed takes, and the Android background pass reruns for takes queued mid-pass; Attach to is Sections, A question or Whole session, Sections takes several sections starting on the open one, and every whole-session or section take offers Change sections, a version-checked `PATCH /questionnaire/recordings/{id}`, where clearing every section returns it to the whole session; phones and browsers report the recordings they still hold on every request (`X-Install-Id`, `X-Outbox-Pending`, `X-Outbox-Failed`, `X-Outbox-Oldest`), and admins see Phones holding recordings on the admin hub, oldest first; the Recordings list and search sort by Added or Recorded (`sort=added|recorded`); a tool linked to several artisans names every one, head first and once, on its lists, view, search results, report sheets and pickers, is found by any of their names, and its files count once each for the head and every linked artisan in the data report's Completeness sheet, even when the head has no link row; the report summary's bar charts run onto the next page when a questionnaire has more sections than one page holds; TalkBack ignores the New session form until it settles; `GET /api/cross-portal/peer/crafts` gives KalaVigyan every craft, signed, behind `CROSS_PORTAL_CRAFT_FEED_ENABLED` (off by default, pinned from the Actions variable of the same name); Next.js 16.4.6 for advisory GHSA-mfr8-8qww-v76h; a Data search keeps the organise-by folder path (`path=`) in the address. Migrations `20261217100000_recording_added_order`, `20261217200000_device_outbox_report` and `20261217300000_tool_artisan_search_refresh`, which queues the tools' search documents to be rebuilt; no data step |
| 0.0.8 | 44 | Field voices for KalaVigyan in both portals: full transcripts and craft images over three signed peer routes (`GET /api/cross-portal/peer/field-voices`, `/field-voices/transcripts` and `/field-voices/images`), scrubbed of contact and identity data down to the legal floor, with tombstones for deletions and withdrawals, a refresh ledger the worker keeps current every 15 minutes, and an admin withdraw route; the `PUBLICATION` consent purpose; off until `CROSS_PORTAL_FIELD_VOICES_ENABLED` and `FIELD_VOICES_RIGHTS_HOLDER` are set and the media key is granted `field-voices/*` (docs/RELEASE.md, Field voices for KalaVigyan). Migration `20261218100000_field_voices`; data step: `python -m app.scripts.refresh_field_voices` on each box once the switch is on. The servers and web went live on 19 Nov; Android followed on 13 Dec 2026 (FR 44; DR 50, then 51 the same day) and read `PUBLICATION` as an unknown value until then. |
| 0.0.9 | 45 | Feature programme in both portals, web and Android: Ask the archive (cited answers across transcripts), thematic coding with suggested tags, a field-visit setup wizard and the field-visit report, screen analytics on every screen with a yearly purge, consent ticked by default for usage and for artisans with a refusal clean-up, links in rich text, and the 23 Dec audit fixes (report access by source, sign-in gate for themes, embedded accounts trimmed to id, name, email and role) |
| 0.0.10 | 47 | Android uploads in both portals: the outbox runs one pass at a time inside its own job service, so swiping the app away no longer freezes an upload (the Field Repository moves to the job service the Designer Portal already used); interrupted photos, videos and recordings resume from the last part that landed; each file is marked sent the moment the server accepts it, so none is stored twice; a storage call with no bytes moving for 60 s is retried, and a change of network restarts the part in flight; a record saved while its file is still pre-uploading takes that upload over; an artisan registered inside a questionnaire session gives a home state, district and craft and is placed at the district centre, so the session uploads; a discarded take releases its upload on the server (`POST /api/media/uploads/abandon`), retried through an expired sign-in; merging or deleting a session waits until its takes and answers are sent, on web and Android; a transcript turn that is mostly English with at least 5% of another script is translated. No migration and no data step. First published as 46 on 24 Dec, then rebuilt as 47 and published on 25 Dec with: a discarded take waiting behind a failed sign-in no longer holds its session, so merge and delete go ahead on web and Android, and the release is sent once its owner signs in again; a file whose pre-upload gave up keeps the parts it sent, so a later save carries on from them; a part restarts only when the network it was sent on is lost, so moving from mobile data to Wi-Fi no longer resends it; model downloads, Data screen files and previews and a take's playback link stop with their screen or job instead of hanging on a stalled connection; the main screen's upload loop and the outbox tray hand their pass to the background job when the app is left; the web splits a file from 16 MiB instead of 64 MiB, and an upload cut off mid-file sends only its missing parts, also after a reload; the web proxy forwards `X-Install-Id` and the `X-Outbox-*` headers, so Phones holding recordings lists browsers too; the handset's artisan screen shows On file for the Pehchan number instead of printing it; the terms say which identity details are kept; the Android process form has the What happens in this process box; the release gate re-reads a list's total when paging stops, so an upload during the gate no longer fails it; the newest release of every dependency (among them Next 16.5.3, TypeScript 7.1.2, AndroidX core 1.20.0 and Media3 1.11.2), CPython 3.15.3 on the API box, Amazon Corretto for every Java setup, faster CI and a second test prune. No migration; after the deploy, `ops-settle-workshop-records.yml` settles three workshop records as the owner ruled (Three workshop records settled, in docs/RELEASE.md), then `ops-import-transcript-insights.yml` writes the rebuilt interview summaries of the recordings whose mixed-language turns were translated on 23 December, unedited ones only, through the service layer, as a preview, the apply, then a preview (Interview summaries rebuilt after the mixed-language translation, in docs/RELEASE.md) |
| 0.0.11 | 48 | Media: in the Designer Portal an interview recording can be deleted from the Media page, where it failed with an error before, and the media list no longer shows removed files or files of deleted sessions, as the Field Repository already did. Publishing a tag that already has a GitHub Release updates that Release in both portals. Uploads: a file that breaks off continues from the parts already sent, on the web and on Android, and sending it again never adds a second copy; on Android a part cut off by a lost network goes again at once on the next one, and an upload barely begun on mobile data moves to Wi-Fi. Recordings: deleting a session on the web sends its pending discards first, and Android shows a discard the server refused, with its reason and Send again. Artisans: lists no longer write cards while being read. Server: large workbooks, transcript files and reports no longer hold up other requests, and slow requests are logged. Data step once per box after the release: `python -m scripts.backfill_artisan_cards --apply`. |
| 0.0.12 | 49 | Tracing: a new advanced setting, Ignore surface texture, in both portals on the web and on Android, leaves wood grain, weave and stone marks out of a traced photograph when the drawn lines are clearly stronger. It is off unless someone picks Auto, and off traces every line exactly as before. Auto can leave out faint drawn lines too, so its note says how many lines went and that Off brings them back. Trace engine 1.9.0. No migration and no data step. |
| 0.0.13 | 50 | Dictation without a connection: on Android a person downloads a speech pack in Settings, under Offline dictation, and the phone writes down Hindi, Urdu, Punjabi, Marathi, Bengali, Gujarati, Odia, Assamese, Tamil, Telugu, Kannada, Malayalam and English itself; a switch per language says whether the phone writes first. A recording that was not written down stays on the phone until it is deleted. Drafts: a restored draft shows its notes, and typing adds to them instead of replacing them; every field of the record forms is kept and counts as a change. The app opens only once, also from a recorder's notification. While a session is recorded, a bar with name, clock and Stop stands on every page of the app. The servers hand out the speech packs. No migration; before the tags, the release gate check `speech_packs`. |
| 0.0.14 | 51 | Transcribe recordings: one page for recordings that belong to no record. Many sound or video files, or a ZIP, 7Z, RAR or TAR, are added at once, ticked, and transcribed and translated by the server; the language is found by itself unless one is set. A recording gets a name from what was said and keeps its file's name beside it; it can be renamed, kept private, shared with single people, linked to a record and unlinked, downloaded, and brought back from the bin for 30 days. Search finds what was said. Only who holds the new right in the access list sees the page: administrators always, professors unless it is taken away. Process and interview pages show their files and who uploaded them. Migration `20270101090000_transcribe_recordings`. |

The first version line, 0.0.1 on 21 Oct 2026 to 0.0.16 on 9 Nov 2026, and every data step a release
took are in [RELEASE.md](docs/RELEASE.md).

Every code file in this repository is comment-free: `scripts/tools/strip_comments.py --check` runs in
Checks, and the reasons that used to live in comments live in [docs/](docs/README.md).

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme-kit/assets/footer-dark.svg">
  <img src="docs/readme-kit/assets/footer-light.svg" width="100%" alt="The interview ends. The knowledge is preserved. AI CoE, IIT Kharagpur, Ministry of Textiles.">
</picture>

## How this document is kept true

This file orients; [docs/](docs/README.md) is the authority. When the two disagree, `docs/` wins and
this file is the one to fix.

| Claim class | Kept true by |
|---|---|
| Every link and repository path | `node docs/tools/check-docs.mjs` resolves them |
| The images, the diagrams and the rendered page | `readme-check.yml`: the kit rebuilds byte for byte, every mermaid block renders in mermaid-cli and on github.com (opened with Playwright; an error, a raw tag or entity, or a clipped label fails), GitHub's render keeps every `<picture>` |
| The words inside the SVGs | `docs/readme-kit/kit.json`; never hand-edit `docs/readme-kit/assets/` |
| Counts that change with the code | not stated here; [REPO_FACTS.md](docs/REPO_FACTS.md) is generated |
| The transcript features and models | [TRANSCRIPT_PIPELINE.md](docs/TRANSCRIPT_PIPELINE.md) and `shared/transcript-contract.json`, checked by `backend/tests/test_transcript_contract.py` |
| The questionnaire features | `shared/questionnaire-features.json`, at least one tagged test per feature on any client |
| The release table | [RELEASE.md](docs/RELEASE.md), the GitHub releases and `android/app/build.gradle.kts` (`appVersionName`, `appVersionCode`) |
| Server sizes and memory | read from `infra/terraform/main.tf` and the box on the dates given; re-measure after a resize |

**Review triggers:** a release, a new feature area, a change of model or provider default, a change
to the box or the deploy, or a new top-level directory.
