import { questionnaireStrings } from "@/lib/questionnaire/strings";

export const WEB_ONLY_STRINGS = {
  loading: "Loading…",
  listDescription: "Interview sessions, newest first.",
  searchSessions: "Search sessions",
  listLoadError: "Couldn't load sessions.",
  showMore: "Show more",
  builder: "Builder",
  builderLocked: "Managers only",
  builderLockedBody: "Ask a professor or an admin to change the questionnaire.",
  deleteQuestionnaire: "Delete questionnaire",
  deleteQuestionnaireNote: "Its sessions and answers are kept. You or an admin can restore it.",
  deletedQuestionnaires: "Deleted questionnaires",
  restoreQuestionnaire: "Restore",
  downloadWorkbook: "Download .xlsx",
  reuploadWorkbook: "Re-upload",
  colResearchers: "Researchers",
  colCoverage: "Coverage",
  colStatus: "Status",
  listCoverage: "{sections} sections · {takes} takes",
  fieldArtisan: "Artisan",
  startNeeds: "Choose the questionnaire, date and artisans.",
  consentSaved: "Switched back on.",
  consentRefusedSaved: "Switched off.",
  coverageTitle: "Coverage",
  coverageDescription: "Sections recorded per artisan.",
  inboxEmpty: "Nothing to sort out.",
  sessionLoadError: "Couldn't load the session.",
  legend: "● recorded  ●2 twice  ◐ partial  ◎ uploading  ⚠ needs decision  ○ none",
  stateNotRecorded: "Not recorded",
  stateRecorded: "Recorded",
  statePartial: "Partial",
  stateViaSection: "Via section take",
  stateUploading: "Uploading",
  stateMarkedComplete: "Marked complete",
  stateNeedsRedo: "Needs redo",
  download: "Download",
  transcriptQueued: "Queued",
  transcriptionFailed: "Transcription failed",
  flagsNoEstimate: "{repeats} repeats · {decisions} needs a decision",
  inboxUnnamedClip: "Unnamed clip",
  inboxDecisionRow: "Takes for {names}, {when}",
  inboxNoOneNamed: "no one named",
  inboxLegacyRow: "Recorded {date}. The question has changed since.",
  inboxPrimaryRow: "A main take changed after a late upload, {date}",
  inboxPickArtisans: "Who was there",
  fileItTarget: "Question or section",
  takeNotSaved: "The take wasn't saved on this device. Keep it from the prompt to try again.",
  answerPinned: "{name}'s answer to {code} is pinned",
  inboxBadge: "{count} in the inbox",
  returnNoteLabel: "What needs changing?",
  returnNeedsNote: "Say what needs changing.",
  continueSplit: "Sessions",
  colSection: "Section",
  chooseRecording: "Which recording?",
  takesLoadError: "Couldn't load the recordings. Try again.",
  coverageLoadError: "Couldn't load coverage. Try again.",
  coverageNoArtisans: "No artisans in this workshop yet.",
  mergeSendFirst: "Send this session's takes and answers first, then merge.",
  deleteSendFirst: "Send this session's takes and answers first, then delete.",
  addressDiffers: "The address here is {here}, but the workshop {workshop} is in {there}.",
  addressTake: "Take the workshop's address",
  addressKeep: "Keep mine",
  addressAndPoint: "The address is from the workshop. The point was measured here by this device.",
  addressSavedWithPlace: "Without a location below, this address is saved with the place. A pin needs a location.",
  addressTooLong: "The place is too long with this address. Shorten the place.",
  unsavedTitle: "Unsaved changes",
  unsavedBody: "What you changed here is not saved yet.",
  keepEditing: "Keep editing"
} as const;

type SharedKey = keyof typeof questionnaireStrings;
type WebKey = keyof typeof WEB_ONLY_STRINGS;
export type QsKey = SharedKey | WebKey;
type Vars = Record<string, string | number>;

export function qs(key: QsKey, vars: Vars = {}): string {
  const shared = (questionnaireStrings as unknown as Record<string, string | ((v: Vars) => string)>)[key];
  if (typeof shared === "function") return shared(vars);
  const text = typeof shared === "string" ? shared : WEB_ONLY_STRINGS[key as WebKey];
  return text.replace(/\{(\w+)\}/g, (whole, name: string) => (name in vars ? String(vars[name]) : whole));
}

export const PURPOSE_KEY = { FIRST_SITTING: "purposeFirstSitting", FOLLOW_UP: "purposeFollowUp", REDO: "purposeRedo" } as const satisfies Record<string, QsKey>;
export const REASON_KEY = { REDO: "reasonRedo", FOLLOW_UP: "reasonFollowUp", RE_INTERVIEW: "reasonReInterview", NEW_SETTING: "reasonNewSetting" } as const satisfies Record<string, QsKey>;
