import { locationFromForm, requiredText, textValue } from "@/lib/forms";
import {
  ANNOUNCE_MESSAGE_MAX,
  type SetupAccessLevel,
  type SetupGrant,
  type SetupLocation,
  type SetupQuestionnaire,
  type SetupRequest,
  type SetupRosterPerson,
  type SetupSection
} from "@/lib/workshopSetup/setup";

export const SETUP_STEPS = [
  { key: "visit", label: "Visit" },
  { key: "place", label: "Place" },
  { key: "crafts", label: "Crafts" },
  { key: "questionnaire", label: "Questionnaire" },
  { key: "team", label: "Team" },
  { key: "interviewee", label: "Interviewee" },
  { key: "announce", label: "Announce" }
] as const;

export type SetupStepKey = (typeof SETUP_STEPS)[number]["key"];

export type QuestionnaireMode = "none" | "copy" | "build";

export type TeamMember = {
  userId: string;
  name: string | null;
  email: string | null;
  accessLevel: SetupAccessLevel;
  copiedLevel: SetupAccessLevel | null;
};

export type SetupDraft = {
  craftIds: string[];
  questionnaireMode: QuestionnaireMode;
  cloneFromId: string;
  cloneTitle: string;
  buildTitle: string;
  sections: SetupSection[];
  copyFromWorkshopId: string;
  copiedRemoved: boolean;
  team: TeamMember[];
  placeholderOn: boolean;
  placeholderName: string;
  placeholderCraftId: string;
  announceOn: boolean;
  recipients: string[];
  recipientsTouched: boolean;
  message: string;
};

export type SetupFields = {
  title: string;
  place: string;
  startDate: string;
  endDate: string;
  location: SetupLocation | null;
};

export type StoredSetup = {
  clientKey: string;
  step: number;
  reached: number;
  draft: SetupDraft;
  fields: SetupFields;
};

export const SECTIONS_MAX = 60;
export const QUESTIONS_MAX = 120;

const STORED_SETUP_VERSION = 1;

function storedSetupKey(userId: string): string {
  return `workshop-setup-draft:${userId}`;
}

function sessionStore(): Storage | null {
  try {
    return typeof window === "undefined" ? null : window.sessionStorage;
  } catch {
    return null;
  }
}

export function fieldsOf(form: FormData): SetupFields {
  return {
    title: textValue(form, "title") ?? "",
    place: textValue(form, "place") ?? "",
    startDate: textValue(form, "startDate") ?? "",
    endDate: textValue(form, "endDate") ?? "",
    location: locationFromForm(form) ?? null
  };
}

export function readStoredSetup(userId: string): StoredSetup | null {
  try {
    const raw = sessionStore()?.getItem(storedSetupKey(userId));
    if (!raw) return null;
    const stored = JSON.parse(raw) as StoredSetup & { v?: number };
    if (stored?.v !== STORED_SETUP_VERSION || typeof stored.clientKey !== "string" || !stored.draft || !stored.fields) {
      return null;
    }
    return {
      clientKey: stored.clientKey,
      step: Number(stored.step) || 0,
      reached: Number(stored.reached) || 0,
      draft: { ...emptyDraft(), ...stored.draft },
      fields: stored.fields
    };
  } catch {
    return null;
  }
}

export function writeStoredSetup(userId: string, stored: StoredSetup): boolean {
  try {
    sessionStore()?.setItem(storedSetupKey(userId), JSON.stringify({ v: STORED_SETUP_VERSION, ...stored }));
    return true;
  } catch {
    return false;
  }
}

export function clearStoredSetup(userId: string): boolean {
  try {
    sessionStore()?.removeItem(storedSetupKey(userId));
    return true;
  } catch {
    return false;
  }
}

export function mergeById<T extends { id: string }>(base: T[], extra: T[]): T[] {
  if (!extra.length) return base;
  const seen = new Set(base.map((item) => item.id));
  return [...base, ...extra.filter((item) => !seen.has(item.id))];
}

export function blankSection(): SetupSection {
  return { title: "", questions: [{ prompt: "", isRequired: false }] };
}

export function emptyDraft(): SetupDraft {
  return {
    craftIds: [],
    questionnaireMode: "copy",
    cloneFromId: "",
    cloneTitle: "",
    buildTitle: "",
    sections: [blankSection()],
    copyFromWorkshopId: "",
    copiedRemoved: false,
    team: [],
    placeholderOn: false,
    placeholderName: "",
    placeholderCraftId: "",
    announceOn: true,
    recipients: [],
    recipientsTouched: false,
    message: ""
  };
}

export function withCopiedTeam(team: TeamMember[], copied: SetupRosterPerson[]): TeamMember[] {
  const added = team.filter((member) => member.copiedLevel === null);
  const addedIds = new Set(added.map((member) => member.userId));
  const fromSource = copied
    .filter((person) => !addedIds.has(person.userId))
    .map((person) => ({
      userId: person.userId,
      name: person.name,
      email: person.email,
      accessLevel: person.accessLevel,
      copiedLevel: person.accessLevel
    }));
  return [...fromSource, ...added];
}

export function withoutCopiedTeam(team: TeamMember[]): TeamMember[] {
  return team.filter((member) => member.copiedLevel === null);
}

export function teamRecipients(team: TeamMember[], selfId: string | null | undefined): string[] {
  return team.map((member) => member.userId).filter((userId) => userId !== selfId);
}

export function questionnaireOf(draft: SetupDraft): SetupQuestionnaire {
  if (draft.questionnaireMode === "copy" && draft.cloneFromId) {
    const title = draft.cloneTitle.trim();
    return title ? { cloneFromId: draft.cloneFromId, title } : { cloneFromId: draft.cloneFromId };
  }
  if (draft.questionnaireMode === "build") {
    return {
      build: {
        title: draft.buildTitle.trim(),
        sections: draft.sections.map((section) => ({
          title: section.title.trim(),
          questions: section.questions.map((question) => ({
            prompt: question.prompt.trim(),
            isRequired: question.isRequired
          }))
        }))
      }
    };
  }
  return null;
}

export function rosterOf(draft: SetupDraft): { copyFromWorkshopId?: string; add: SetupGrant[] } {
  const copying = Boolean(draft.copyFromWorkshopId) && !draft.copiedRemoved;
  const add = draft.team
    .filter((member) => !copying || member.copiedLevel === null || member.copiedLevel !== member.accessLevel)
    .map((member) => ({ userId: member.userId, accessLevel: member.accessLevel }));
  return copying ? { copyFromWorkshopId: draft.copyFromWorkshopId, add } : { add };
}

export function stepProblem(step: SetupStepKey, draft: SetupDraft, form: FormData): string | null {
  if (step === "place") {
    const location = locationFromForm(form);
    if (!location) return "Drop a pin on the map.";
    if (!location.state || !location.district) return "Choose the state and district.";
    return null;
  }
  if (step === "questionnaire") {
    if (draft.questionnaireMode === "copy" && !draft.cloneFromId) return "Choose a questionnaire to copy.";
    if (draft.questionnaireMode === "build") {
      if (!draft.buildTitle.trim()) return "Give the questionnaire a title.";
      if (draft.sections.some((section) => !section.title.trim())) return "Give every section a title.";
      if (draft.sections.some((section) => !section.questions.length)) return "Add a question to every section.";
      if (draft.sections.some((section) => section.questions.some((question) => !question.prompt.trim()))) {
        return "Fill in every question.";
      }
    }
    return null;
  }
  if (step === "interviewee" && draft.placeholderOn && !draft.placeholderName.trim()) {
    return "Enter the interviewee's name.";
  }
  if (step === "announce" && draft.announceOn) {
    if (!draft.recipients.length) return "Choose who gets the announcement.";
    if (draft.message.length > ANNOUNCE_MESSAGE_MAX) return `Keep the message under ${ANNOUNCE_MESSAGE_MAX} characters.`;
  }
  return null;
}

export function setupRequest(form: FormData, draft: SetupDraft, clientKey: string): SetupRequest {
  const endDate = textValue(form, "endDate");
  const message = draft.message.trim();
  return {
    clientKey,
    title: requiredText(form, "title"),
    startDate: requiredText(form, "startDate"),
    ...(endDate ? { endDate } : {}),
    place: requiredText(form, "place"),
    location: locationFromForm(form) ?? {},
    craftIds: draft.craftIds,
    questionnaire: questionnaireOf(draft),
    roster: rosterOf(draft),
    placeholder: draft.placeholderOn
      ? {
          name: draft.placeholderName.trim(),
          ...(draft.placeholderCraftId ? { craftId: draft.placeholderCraftId } : {})
        }
      : null,
    announce: draft.announceOn && draft.recipients.length
      ? { userIds: draft.recipients, ...(message ? { message } : {}) }
      : null
  };
}

export function memberName(person: { name: string | null; email: string | null }): string {
  return person.name?.trim() || person.email?.trim() || "Unknown user";
}

export function personLabel(person: { name: string | null; email: string | null }): string {
  const name = person.name?.trim();
  const email = person.email?.trim();
  return name && email ? `${name} · ${email}` : memberName(person);
}
