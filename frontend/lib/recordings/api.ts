import type { TranscriptSummary } from "@/lib/dataExplorer/preview";
import { apiFetch, buildQuery, listResource } from "@/lib/api";
import type { PageResult } from "@/lib/types";

export const RECORDINGS_PATH = "/transcribe-recordings";

export type Person = { id: string; name: string };

export type Recording = {
  id: string;
  title: string;
  named: boolean;
  originalFilename: string;
  mediaType: "AUDIO" | "VIDEO";
  sizeBytes: number;
  createdAt: string;
  removedAt: string | null;
  daysLeft: number | null;
  foundIn: { startMs: number; text: string; english: boolean } | null;
  uploader: Person | null;
  private: boolean;
  mayChange: boolean;
  language: { code: string; label: string; detected: boolean } | null;
  link: { type: string; id: string; name: string } | null;
  shares: (Person & { sharedBy: Person | null })[];
  transcript: TranscriptSummary | null;
};

export type Shown = "mine" | "all" | "shared" | "bin";
export type AlreadyHere = { id: string; title: string; uploader: Person | null };
export type DownloadNote = { who: Person | null; what: string; at: string };

const one = (id: string) => `${RECORDINGS_PATH}/${encodeURIComponent(id)}`;
const send = (method: string, body?: unknown): RequestInit => ({ method, body: body === undefined ? undefined : JSON.stringify(body) });

export const listRecordings = (query: { show: Shown; q?: string; state?: string; page: number }): Promise<PageResult<Recording>> =>
  listResource<Recording>(RECORDINGS_PATH, { ...query, q: query.q || undefined, state: query.state || undefined, pageSize: 20 });

export const fetchRecording = (id: string) => apiFetch<Recording>(one(id));

export const checkRecordings = (sha256: string[]) =>
  apiFetch<{ items: Record<string, AlreadyHere> }>(`${RECORDINGS_PATH}/check`, send("POST", { sha256 }));

export const changeRecording = (id: string, change: { title?: string | null; private?: boolean }) => apiFetch<Recording>(one(id), send("PATCH", change));

export const retryRecordings = (show: "mine" | "all") => apiFetch<{ count: number }>(`${RECORDINGS_PATH}/retry`, send("POST", { show }));

export const deleteRecording = (id: string) => apiFetch<void>(one(id), send("DELETE"));

export const eraseRecording = (id: string) => apiFetch<void>(`${one(id)}?forGood=true`, send("DELETE"));

export const restoreRecording = (id: string) => apiFetch<Recording>(`${one(id)}/restore`, send("POST"));

export const shareRecording = (id: string, userIds: string[]) => apiFetch<Recording>(`${one(id)}/shares`, send("POST", { userIds }));

export const unshareRecording = (id: string, userId: string) => apiFetch<Recording>(`${one(id)}/shares/${encodeURIComponent(userId)}`, send("DELETE"));

export const linkRecordings = (ids: string[], linkedRecordType: string, linkedRecordId: string) =>
  apiFetch<{ items: Recording[] }>(`${RECORDINGS_PATH}/link`, send("POST", { ids, linkedRecordType, linkedRecordId }));

export const unlinkRecording = (id: string) => apiFetch<Recording>(`${one(id)}/unlink`, send("POST"));

export const downloadHistory = (id: string) => apiFetch<{ items: DownloadNote[] }>(`${one(id)}/downloads`);

export const fileUrl = (id: string) => `/api${one(id)}/file`;

export const zipUrl = (ids: string[], files: string[]) => `/api${RECORDINGS_PATH}/zip${buildQuery({ ids: ids.join(","), files: files.join(",") })}`;
