<!-- GENERATED FILE — do not edit by hand.
     Regenerate with:  node docs/tools/check-docs.mjs --write
     Every count in this documentation set lives here and nowhere else, so that a migration or a new
     route makes exactly one file wrong and a scripted run makes it right again. -->

# Repository facts (generated)

Counts derived from the working tree by `docs/tools/check-docs.mjs`. **Do not restate these numbers
in prose** — link here instead. If a document quotes a count, that count is already rotting.

These figures describe the **working tree**, which is not the same thing as production. The deployed
API lags the tree by however many commits have not been deployed; see
[the deployed-versus-tree note](#deployed-versus-tree).

## Data model

| | Count |
|---|---|
| Prisma models | **117** |
| Prisma enums | **48** |
| `@@index` declarations | 231 |
| `@@unique` declarations | 43 |

Models: `User`, `PasswordResetToken`, `PasswordResetRequest`, `AccessRoster`, `AssignedTask`, `TaskStatusChange`, `Feedback`, `UserPreference`, `AppRelease`, `AppClientVersion`, `DeviceOutboxReport`, `CraftCategory`, `CraftSubCategory`, `Craft`, `CraftCode`, `CraftSpelling`, `ArtisanSharingConsent`, `CrossPortalArtisanLink`, `ArtisanCard`, `ArtisanCardEvent`, `CrossPortalAccessLog`, `GeoAlias`, `Location`, `Artisan`, `Workshop`, `WorkshopArtisan`, `WorkshopCraft`, `ProductDocumentation`, `ToolDocumentation`, `ToolArtisan`, `ToolCraft`, `MediaFile`, `TranscriptInsight`, `MediaProcessingJob`, `Questionnaire`, `QuestionnaireSection`, `QuestionnaireSectionStatus`, `QuestionnaireQuestion`, `QuestionnaireInterview`, `QuestionnaireInterviewArtisan`, `QuestionnaireInterviewResearcher`, `QuestionnaireRecording`, `QuestionnaireRecordingTarget`, `QuestionnaireRecordingSubject`, `QuestionnaireRecordingEvent`, `QuestionnaireAnswer`, `QuestionnaireAnswerRevision`, `QuestionnaireTakeDraft`, `QuestionnaireRespondent`, `QuestionnaireRecordingRespondent`, `QuestionnaireBinding`, `QuestionnaireTypeDefault`, `MediaUploadIntent`, `Consent`, `QuestionnaireResponse`, `QuestionnaireAnswerDraft`, `Process`, `ProcessStep`, `ReviewLog`, `AppSetting`, `ArtisanMerge`, `WorkshopAssignment`, `ManagedSecret`, `SecretTestResult`, `DataAccessGrant`, `DataAccessScopeItem`, `EntryComment`, `RecordRevision`, `UserAiCredential`, `EmailMessage`, `TwoFactorChallenge`, `IdempotencyKey`, `Notification`, `WeeklyDigest`, `SearchDocument`, `SearchIndexQueue`, `ArtisanDuplicateCandidate`, `SttProviderState`, `SttUsage`, `SttBudget`, `TranscriptionChunk`, `TranscriptCache`, `RecordingConsent`, `TranscriptVersion`, `TranscriptTurn`, `TranscriptTurnEdit`, `TranscriptSpeaker`, `TranscriptSpend`, `PaidAiSpend`, `TranscriptGlossaryTerm`, `TranscriptGlossarySighting`, `TranscriptDraftCitation`, `UsageEvent`, `UsageConsentDecision`, `DataReportPreference`, `DataFolderVisit`, `DataSavedView`, `DataReportShare`, `DataReportShareView`, `DataReportSchedule`, `MediaWaveform`, `DataBundle`, `FieldVoiceItem`, `FieldVoiceRefresh`, `FieldVoiceCopyRelease`, `FieldVoiceChange`, `FieldVoiceGoneMark`, `ScreenEvent`, `ArchiveAnswer`, `ThemeCodebook`, `Theme`, `ThemeTag`, `ThemeSuggestionRun`, `FieldVisitReport`, `TranscribeRecording`, `TranscribeRecordingShare`, `TranscribeRecordingDownload`.

Enums: `UserRole`, `AuthProvider`, `AccessStatus`, `RecordStatus`, `WorkshopType`, `MediaType`, `ProductType`, `MarketDemand`, `MakerType`, `TraditionType`, `ReviewRecordType`, `MediaProcessingJobType`, `ConsentState`, `ConsentSubjectType`, `ConsentPurpose`, `ConsentBasis`, `SessionState`, `SessionPurpose`, `SessionOrigin`, `ResearcherRole`, `SubjectRole`, `RepeatReason`, `TakeFlag`, `CapturedAtSource`, `RecordingFiling`, `RecordingProvenance`, `AnswerOrigin`, `AnswerAttribution`, `SectionStatus`, `RespondentKind`, `SessionSource`, `RecordBy`, `MediaProcessingJobStatus`, `ProcessStepType`, `DataAccessTier`, `DataAccessStatus`, `CredentialLinkPurpose`, `GiStatus`, `CraftStatus`, `DuplicateKind`, `DuplicateStatus`, `DuplicateSource`, `UsageConsent`, `UsageConsentBasis`, `QueuedJobStatus`, `ThemeScope`, `ThemeTagOrigin`, `ThemeTagStatus`.

## API surface

**459 operations** in the working tree — 228 GET, 148 POST, 34 DELETE,
26 PATCH, 23 PUT. 2 of them (`/health`, `/health/ready`) are declared
on the app rather than on a router; the rest are spread across `backend/app/api/routes/`:

| Route module | Operations |
|---|---|
| `questionnaire_v2.py` | 53 |
| `media.py` | 23 |
| `data_explorer.py` | 22 |
| `transcripts.py` | 21 |
| `workshops.py` | 21 |
| `themes.py` | 18 |
| `transcribe_recordings.py` | 14 |
| `data_access.py` | 13 |
| `tasks.py` | 13 |
| `usage.py` | 13 |
| `auth.py` | 11 |
| `cross_portal.py` | 11 |
| `review.py` | 10 |
| `crafts.py` | 9 |
| `tools.py` | 8 |
| `users.py` | 8 |
| `artisans.py` | 7 |
| `craft_categories.py` | 7 |
| `data_report_schedule.py` | 7 |
| `notifications.py` | 7 |
| `two_factor.py` | 7 |
| `ai_keys.py` | 6 |
| `archive.py` | 6 |
| `artisan_cards.py` | 6 |
| `map_coverage.py` | 6 |
| `workshop_setup.py` | 6 |
| `access_roster.py` | 5 |
| `answer_drafts.py` | 5 |
| `artisan_duplicates.py` | 5 |
| `artisan_merge.py` | 5 |
| `data_report_share.py` | 5 |
| `datasets.py` | 5 |
| `processes.py` | 5 |
| `products.py` | 5 |
| `secrets.py` | 5 |
| `settings.py` | 5 |
| `transcription_admin.py` | 5 |
| `craft_codes.py` | 4 |
| `data_browser.py` | 4 |
| `field_visit_reports.py` | 4 |
| `preferences.py` | 4 |
| `recording_consent.py` | 4 |
| `screen_events.py` | 4 |
| `transcript_insights.py` | 4 |
| `app_release.py` | 3 |
| `cross_portal_field_voices.py` | 3 |
| `data_report.py` | 3 |
| `export.py` | 3 |
| `feedback.py` | 3 |
| `model_artifacts.py` | 3 |
| `reference.py` | 3 |
| `search.py` | 3 |
| `app_versions.py` | 2 |
| `cross_portal_search.py` | 2 |
| `field_voices_admin.py` | 2 |
| `map_points.py` | 2 |
| `transcript_data.py` | 2 |
| `badges.py` | 1 |
| `completeness.py` | 1 |
| `cross_portal_crafts.py` | 1 |
| `cross_portal_explore.py` | 1 |
| `dashboard.py` | 1 |
| `data_report_pack.py` | 1 |
| `public.py` | 1 |
| `questionnaire.py` | 0 |

### Deployed versus tree

The number above counts decorators in this checkout. The number that matters operationally is what
the running API actually serves, which you read from the deployed schema rather than from the source:

```bash
curl -s https://d2b34i3e92al6i.cloudfront.net/openapi.json \
  | python -c "import json,sys,collections; d=json.load(sys.stdin); \
      c=collections.Counter(m for p in d['paths'].values() for m in p if m in ('get','post','put','patch','delete')); \
      print(sum(c.values()), dict(c))"
```

A gap between the two is normal and means "not deployed yet". A gap in the other direction means
someone deployed from a branch.

> Note: that command only works while `BACKEND_EXPOSE_DOCS` is true on the deployment. The default
> is **false**, and production answers 404 there (read on 2026-12-28) — see [SECURITY.md](SECURITY.md)
> — so for production, count from a checkout of the deployed commit instead.

## Role ladder

- `CROWDSOURCE_VOLUNTEER` — rank **10**
- `FIELD_CONTRIBUTOR` — rank **20**
- `RESEARCHER` — rank **30**
- `PROFESSOR` — rank **40**
- `ADMIN` — rank **50**
- `MASTER_ADMIN` — rank **60**

Source of truth: `ROLE_RANK` in `backend/app/core/roles.py`, mirrored in
`frontend/lib/permissions.ts`. The two are checked against each other by this script.

## Transcription provider chain

Default order: 1. `elevenlabs`  2. `deepgram`  3. `whisper`  4. `muse` — `DEFAULT_STT_PROVIDER_ORDER`
in `backend/app/services/app_settings.py`. A master admin can reorder it at runtime; a provider with
no key is skipped wherever it sits.

## Automated tests

| Surface | Files | Cases | Runner |
|---|---|---|---|
| Backend unit (`backend/tests/`) | 271 | 1379 `def test_` | `python -m pytest -q` from `backend/` |
| Web end-to-end (`frontend/e2e/`) | 153 | 525 `test(` | Playwright, `frontend/playwright.config.ts` |
| Android unit (`android/app/src/test/`) | 189 | 655 `@Test` | `./gradlew :app:testDebugUnitTest` from `android/` |
| Android instrumented | 46 | 107 `@Test` | needs a device; on demand only (`.github/workflows/android-emulator.yml`), never a gate |

The backend case count is `def test_` occurrences; pytest reports a larger number because
parametrised cases expand. **The backend suite and the web unit specs gate both deploys, and three gate checks guard
a merge.** `Backend tests` — the job that runs the whole pytest suite — `Web typecheck, lint and
unit specs`, which runs `npm run test:unit`, and `Docs check` are the three names in the
`GATING_JOBS` list that `deploy-backend.yml` and `deploy-frontend.yml` each poll for at the SHA
being shipped, and neither workflow hands over to its `deploy` job until all three have concluded
green. `test:unit` is every `*-unit.spec.ts`; of the specs that drive a real screen, a chosen set runs in the `Browser specs` jobs of the full tier of
Checks, and the rest do not run there. Merging is a separate question, answered by branch protection,
which no file in a checkout can prove: read on 2026-12-28, `main` requires `Checks gate`, `Design
fidelity gate` and `Android gate`, and does not enforce them on administrators. See [CI.md](CI.md) §1 and §5, and [QA_AUDIT.md](QA_AUDIT.md).

## Code volume

| Area | Tracked files | Tracked lines | Tree files | Tree lines |
|---|---|---|---|---|
| `backend/app` | 455 | 119,458 | 455 | 119,458 |
| `frontend/app` | 107 | 18,830 | 107 | 18,830 |
| `frontend/components` | 443 | 85,542 | 443 | 85,542 |
| `frontend/lib` | 274 | 54,477 | 274 | 54,477 |
| `android/app/src/main/java` | 497 | 133,761 | 497 | 133,761 |

Two columns because the two numbers get quoted interchangeably and disagree by however much work is
uncommitted. **Tracked** is `git ls-files`, which is the figure to use in a write-up — it is
reproducible from a clone. **Tree** includes files not yet committed, which is the figure to use when
reasoning about what is running locally. Neither is wrong; they answer different questions.
