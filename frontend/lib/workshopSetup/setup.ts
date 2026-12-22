import { ApiError, apiFetch, buildQuery } from "@/lib/api";

export type SetupAccessLevel = "VIEW" | "CONTRIBUTE" | "EDIT";

export type SetupSourceWorkshop = { id: string; title: string; startDate: string | null; rosterCount: number };

export type SetupSourceQuestionnaire = { id: string; title: string; sections: number; isShared: boolean };

export type SetupSources = {
  workshops: SetupSourceWorkshop[];
  workshopsTotal: number;
  questionnaires: SetupSourceQuestionnaire[];
  questionnairesTotal?: number;
  crafts: { id: string; name: string }[];
};

export type SetupRosterPerson = {
  userId: string;
  name: string | null;
  email: string | null;
  accessLevel: SetupAccessLevel;
};

export type SetupQuestion = { prompt: string; helpText?: string; isRequired: boolean };

export type SetupSection = { title: string; questions: SetupQuestion[] };

export type SetupQuestionnaire =
  | { cloneFromId: string; title?: string }
  | { build: { title: string; sections: SetupSection[] } }
  | null;

export type SetupGrant = { userId: string; accessLevel: SetupAccessLevel };

export type SetupLocation = Record<string, unknown>;

export type SetupRequest = {
  clientKey: string;
  title: string;
  startDate: string;
  endDate?: string;
  place: string;
  location: SetupLocation;
  craftIds: string[];
  questionnaire: SetupQuestionnaire;
  roster: { copyFromWorkshopId?: string; add: SetupGrant[] };
  placeholder: { name: string; craftId?: string } | null;
  announce: { userIds: string[]; message?: string } | null;
};

export type SetupResult = {
  workshop: { id: string; title: string };
  questionnaireId: string | null;
  roster: SetupGrant[];
  placeholderArtisanId: string | null;
  announced: number;
  alreadyAnnounced: number;
};

export type SetupByKey = { workshop: { id: string; title: string } };

export type AnnouncementPreview = { subject: string; text: string };

export type AnnouncementPreviewRequest = {
  title: string;
  startDate?: string;
  endDate?: string;
  place?: string;
  message?: string;
};

export type DirectoryPerson = { id: string; name: string | null; email: string | null; role: string };

export const DIRECTORY_CEILING = 500;

export const ANNOUNCE_MESSAGE_MAX = 2000;

export function fetchSetupSources(search?: string): Promise<SetupSources> {
  return apiFetch<SetupSources>(`/workshops/setup/sources${buildQuery({ search: search?.trim() || undefined })}`);
}

export async function fetchSourceRoster(workshopId: string): Promise<SetupRosterPerson[]> {
  const answer = await apiFetch<{ roster: SetupRosterPerson[] }>(
    `/workshops/setup/sources/${encodeURIComponent(workshopId)}/roster`
  );
  return answer.roster;
}

export function fetchDirectory(search?: string): Promise<DirectoryPerson[]> {
  return apiFetch<DirectoryPerson[]>(`/users/directory${buildQuery({ search: search?.trim() || undefined })}`);
}

export function previewAnnouncement(body: AnnouncementPreviewRequest): Promise<AnnouncementPreview> {
  return apiFetch<AnnouncementPreview>("/workshops/setup/preview", { method: "POST", body: JSON.stringify(body) });
}

export function submitSetup(body: SetupRequest): Promise<SetupResult> {
  return apiFetch<SetupResult>("/workshops/setup", {
    method: "POST",
    body: JSON.stringify(body),
    headers: { "Idempotency-Key": body.clientKey }
  });
}

const REUSED_KEY_CODE = "IDEMPOTENCY_KEY_REUSED";

export function isReusedSetupKey(error: unknown): boolean {
  if (!(error instanceof ApiError) || error.status !== 422) return false;
  const payload = error.payload;
  return typeof payload === "object" && payload !== null && (payload as { code?: unknown }).code === REUSED_KEY_CODE;
}

export function fetchSetupByKey(clientKey: string): Promise<SetupByKey> {
  return apiFetch<SetupByKey>(`/workshops/setup/by-key/${encodeURIComponent(clientKey)}`);
}

export function newSetupKey(): string {
  const random =
    typeof crypto !== "undefined" && typeof crypto.randomUUID === "function"
      ? crypto.randomUUID()
      : `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}`;
  return `web-setup-${random}`;
}
