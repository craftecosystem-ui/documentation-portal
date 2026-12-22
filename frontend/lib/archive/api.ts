import { ApiError, apiFetch, buildQuery } from "@/lib/api";

export type ArchiveScopeKind = "WORKSHOP" | "DESIGN_WORKSHOP" | "CRAFT" | "ARTISAN" | "INTERVIEWS" | "RECORDINGS" | "ALL";

export type ArchiveStatus = "QUEUED" | "RUNNING" | "DONE" | "FAILED";

export type ArchiveCitation = {
  mediaId: string;
  turnId: string;
  startMs: number;
  endMs: number;
  quote: string | null;
  openPath: string;
  recording: { title: string; recorded: string; mediaType: string | null };
};

export type ArchiveAnswer = {
  id: string;
  status: ArchiveStatus;
  sectionId: string | null;
  question: string;
  covered: boolean;
  answer: string;
  retrieval: string | null;
  model: string | null;
  shared: boolean;
  mine: boolean;
  error: string | null;
  scope: { kind: ArchiveScopeKind; id: string | null; ids: string[]; label: string };
  citations: ArchiveCitation[];
  recordings: number;
  passages: number;
  withheld: number;
  truncated: boolean;
  costUsd: number | null;
  askedBy: { id: string; name: string };
  askedAt: string | null;
  finishedAt: string | null;
  canShare: boolean;
  canDelete: boolean;
};

export type ArchivePage = { items: ArchiveAnswer[]; nextCursor: string | null; total: number; capped: boolean };

export type ArchiveScope = { kind: ArchiveScopeKind; id?: string | null; ids?: string[]; label: string };

export const ARCHIVE_QUESTION_MIN = 3;
export const ARCHIVE_QUESTION_MAX = 500;
export const ARCHIVE_IDS_MAX = 200;
export const ARCHIVE_POLL_MS = 3000;
export const ARCHIVE_POLL_LIMIT_MS = 5 * 60 * 1000;

const ARCHIVE = "/archive";
const ANSWERS = `${ARCHIVE}/answers`;

export function isPending(answer: Pick<ArchiveAnswer, "status">): boolean {
  return answer.status === "QUEUED" || answer.status === "RUNNING";
}

export function askArchive(scope: ArchiveScope, question: string): Promise<ArchiveAnswer> {
  return apiFetch<ArchiveAnswer>(`${ARCHIVE}/ask`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      scope: { kind: scope.kind, id: scope.id ?? null, ids: scope.ids ?? [] },
      question: question.trim()
    })
  });
}

export function fetchArchiveAnswers(params: {
  scopeKind?: ArchiveScopeKind | null;
  scopeId?: string | null;
  cursor?: string | null;
  limit?: number;
}): Promise<ArchivePage> {
  const scoped = Boolean(params.scopeKind && params.scopeId);
  return apiFetch<ArchivePage>(
    `${ANSWERS}${buildQuery({
      scopeKind: scoped ? (params.scopeKind ?? undefined) : undefined,
      scopeId: scoped ? (params.scopeId ?? undefined) : undefined,
      cursor: params.cursor ?? undefined,
      limit: params.limit
    })}`
  );
}

export function fetchArchiveAnswer(id: string): Promise<ArchiveAnswer> {
  return apiFetch<ArchiveAnswer>(`${ANSWERS}/${encodeURIComponent(id)}`);
}

export function shareArchiveAnswer(id: string, shared: boolean): Promise<ArchiveAnswer> {
  return apiFetch<ArchiveAnswer>(`${ANSWERS}/${encodeURIComponent(id)}`, {
    method: "PATCH",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ shared })
  });
}

export async function deleteArchiveAnswer(id: string): Promise<void> {
  await apiFetch<unknown>(`${ANSWERS}/${encodeURIComponent(id)}`, { method: "DELETE" });
}

let availability: Promise<boolean> | null = null;
let knownAvailable: boolean | null = null;

export function archiveKnownAvailable(): boolean | null {
  return knownAvailable;
}

export function archiveAvailable(): Promise<boolean> {
  if (!availability) {
    availability = fetchArchiveAnswers({ limit: 1 })
      .then(() => {
        knownAvailable = true;
        return true;
      })
      .catch((error: unknown) => {
        if (error instanceof ApiError && error.status === 404) {
          knownAvailable = false;
          return false;
        }
        availability = null;
        return true;
      });
  }
  return availability;
}

const RECORD_SCOPES: Readonly<Record<string, ArchiveScopeKind>> = { workshop: "WORKSHOP", craft: "CRAFT", artisan: "ARTISAN" };

export function recordScope(recordType: string, id: string, label: string): ArchiveScope | null {
  const kind = RECORD_SCOPES[recordType];
  return kind && id ? { kind, id, label } : null;
}

export function answerHref(id: string): string {
  return `/ask/${encodeURIComponent(id)}`;
}
