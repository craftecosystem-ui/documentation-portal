"use client";

import { ApiError, apiErrorMessage, apiFetch, noteRequestSucceeded } from "@/lib/api";
import { holdFromPayload } from "@/lib/duplicates";
import { setSpokenLanguages, spokenLanguagesOf, transcribeFlags } from "@/lib/transcript/uploadChoice";
import { writeBody } from "@/lib/writeBody";
import { countNoun } from "@/lib/format";
import { forgetKeptUploads, handOverKeptUpload, keptUploadFor } from "@/lib/keptUploads";
import { editedFields } from "@/lib/recordDiff";
import type { DerivationPayload } from "@/lib/types";
import type { PartResume, PartUpload } from "@/lib/partUploads";

const DB_NAME = "field-repo-outbox";
const DB_VERSION = 1;
const STORE = "entries";

export const CLIENT_KEY_ENDPOINTS: readonly string[] = ["/workshops", "/products", "/tools", "/processes"];

export function endpointTakesClientKey(endpoint: string): boolean {
  const path = endpoint.split("?")[0].replace(/\/+$/, "");
  return CLIENT_KEY_ENDPOINTS.includes(path);
}

export function mintClientKey(): string {
  const c = typeof globalThis !== "undefined" ? (globalThis.crypto as Crypto | undefined) : undefined;
  if (c && typeof c.randomUUID === "function") return c.randomUUID();
  return `k-${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}${Math.random().toString(36).slice(2)}`;
}

function bodyWithClientKey(endpoint: string, method: "POST" | "PATCH", body: unknown): unknown {
  if (method !== "POST") return body;
  if (!endpointTakesClientKey(endpoint)) return body;
  if (typeof body !== "object" || body === null || Array.isArray(body)) return body;
  if ("clientKey" in (body as Record<string, unknown>)) return body;
  return { ...(body as Record<string, unknown>), clientKey: mintClientKey() };
}

export type OutboxMediaBatch = {
  files: File[];
  linkedRecordType: string;
  caption?: string;
  location?: unknown;
  recordedAt?: string | null;
  recordedTimezone?: string | null;
  extraMetadata?: Record<string, unknown>;
  transcribeAudio?: boolean;
  alwaysTranscribe?: boolean;
  transcribe?: boolean[];
  spokenLanguages?: (string | null)[];
  stepIndex?: number;
  linkedRecordId?: string | null;
  derivedFromId?: string | null;
  derivation?: DerivationPayload | null;
  uploads?: (PartUpload | null)[];
};

export function withTranscribeFlags(batch: OutboxMediaBatch): OutboxMediaBatch {
  const flagged = batch.transcribe ? batch : { ...batch, transcribe: transcribeFlags(batch.files) };
  return flagged.spokenLanguages ? flagged : { ...flagged, spokenLanguages: spokenLanguagesOf(batch.files) };
}

export function restoreSpokenLanguages(batch: OutboxMediaBatch): void {
  batch.files.forEach((file, position) => {
    const chosen = batch.spokenLanguages?.[position];
    if (chosen) setSpokenLanguages([file], chosen);
  });
}

export function transcribeFlagsFor(batch: OutboxMediaBatch, subset: readonly File[]): boolean[] {
  return subset.map((file) => {
    const position = batch.files.indexOf(file);
    return position >= 0 ? Boolean(batch.transcribe?.[position]) : false;
  });
}

export function uploadsFor(batch: OutboxMediaBatch, subset: readonly File[]): (PartUpload | null)[] {
  return subset.map((file) => {
    const position = batch.files.indexOf(file);
    return position >= 0 ? (batch.uploads?.[position] ?? null) : null;
  });
}

function narrowedBatch(batch: OutboxMediaBatch, files: File[]): OutboxMediaBatch {
  return {
    ...batch,
    files,
    transcribe: transcribeFlagsFor(batch, files),
    spokenLanguages: files.map((file) => batch.spokenLanguages?.[batch.files.indexOf(file)] ?? null),
    uploads: uploadsFor(batch, files)
  };
}

export type OutboxEntry = {
  id?: number;
  label: string;
  createdAt: number;
  endpoint: string;
  method: "POST" | "PATCH";
  body: string;
  media: OutboxMediaBatch[];
  attempts: number;
  failure: string | null;
  created?: boolean;
  createdId?: string | null;
  createdStepIds?: string[];
  uploadedBatches?: number[];
  mediaOnly?: boolean;
  possibleDuplicate?: {
    message: string;
    candidates: Array<{ id: string; name: string; place?: string | null; craft?: string | null }>;
  } | null;
  attachedToExisting?: boolean;
  ownerUserId?: string | null;
};

export function possibleDuplicateSentence(entry: Pick<OutboxEntry, "possibleDuplicate">): string | null {
  const first = entry.possibleDuplicate?.candidates?.[0];
  if (!first) return null;
  return `Not saved yet. This looks like ${first.name}${first.place ? ` (${first.place})` : ""}.`;
}

export function samePersonEntry(entry: OutboxEntry, candidateId: string): OutboxEntry {
  return {
    ...entry,
    created: true,
    createdId: candidateId,
    attachedToExisting: true,
    possibleDuplicate: null,
    failure: null
  };
}

export function differentPersonEntry(entry: OutboxEntry): OutboxEntry {
  const ids = (entry.possibleDuplicate?.candidates ?? []).map((candidate) => candidate.id);
  let body: Record<string, unknown> = {};
  try {
    const parsed = JSON.parse(entry.body);
    if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) body = parsed as Record<string, unknown>;
  } catch {
    body = {};
  }
  const previous = Array.isArray(body.duplicateAcknowledged) ? (body.duplicateAcknowledged as string[]) : [];
  const acknowledged = Array.from(new Set([...previous, ...ids])).slice(0, 20);
  return {
    ...entry,
    body: JSON.stringify({ ...body, duplicateAcknowledged: acknowledged }),
    possibleDuplicate: null,
    failure: null
  };
}

let dbPromise: Promise<IDBDatabase> | null = null;

function openDb(): Promise<IDBDatabase> {
  if (typeof indexedDB === "undefined") return Promise.reject(new Error("IndexedDB unavailable"));
  if (!dbPromise) {
    dbPromise = new Promise((resolve, reject) => {
      const request = indexedDB.open(DB_NAME, DB_VERSION);
      request.onupgradeneeded = () => {
        const db = request.result;
        if (!db.objectStoreNames.contains(STORE)) {
          db.createObjectStore(STORE, { keyPath: "id", autoIncrement: true });
        }
      };
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error ?? new Error("Cannot open the offline outbox"));
    });
    dbPromise.catch(() => {
      dbPromise = null;
    });
  }
  return dbPromise;
}

function tx<T>(mode: IDBTransactionMode, run: (store: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  return openDb().then(
    (db) =>
      new Promise<T>((resolve, reject) => {
        const transaction = db.transaction(STORE, mode);
        const request = run(transaction.objectStore(STORE));
        request.onsuccess = () => resolve(request.result);
        request.onerror = () => reject(request.error ?? new Error("Offline outbox write failed"));
      })
  );
}

function updateEntry(id: number, apply: (row: OutboxEntry) => OutboxEntry | null): Promise<void> {
  return openDb().then(
    (db) =>
      new Promise<void>((resolve, reject) => {
        const transaction = db.transaction(STORE, "readwrite");
        const store = transaction.objectStore(STORE);
        const read = store.get(id) as IDBRequest<OutboxEntry | undefined>;
        read.onsuccess = () => {
          const next = read.result ? apply(read.result) : null;
          if (next) store.put(next);
        };
        transaction.oncomplete = () => resolve();
        transaction.onerror = () => reject(transaction.error ?? new Error("Offline outbox write failed"));
        transaction.onabort = () => reject(transaction.error ?? new Error("Offline outbox write failed"));
      })
  );
}

async function saveHeldUpload(id: number, batchIndex: number, position: number, upload: PartUpload | null): Promise<void> {
  await updateEntry(id, (row) => {
    const batch = row.media[batchIndex];
    if (!batch || position < 0 || position >= batch.files.length) return null;
    const uploads = batch.files.map((_, at) => batch.uploads?.[at] ?? null);
    uploads[position] = upload;
    return { ...row, media: row.media.map((queued, at) => (at === batchIndex ? { ...queued, uploads } : queued)) };
  });
}

const listeners = new Set<() => void>();
let cache: OutboxEntry[] = [];

function publish() {
  listeners.forEach((listener) => listener());
}

export function subscribeOutbox(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function getOutboxSnapshot(): OutboxEntry[] {
  return cache;
}

const SERVER_SNAPSHOT: OutboxEntry[] = [];
export function getServerOutboxSnapshot(): OutboxEntry[] {
  return SERVER_SNAPSHOT;
}

let outboxSessionUserId: string | null = null;

export function setOutboxSessionUser(userId: string | null): void {
  if (outboxSessionUserId === userId) return;
  if (outboxSessionUserId !== null) forgetKeptUploads();
  outboxSessionUserId = userId;
  publish();
}

export function outboxSessionUser(): string | null {
  return outboxSessionUserId;
}

export function outboxEntryIsForAnotherAccount(
  ownerUserId: string | null | undefined,
  signedInUserId: string | null
): boolean {
  if (!signedInUserId || !ownerUserId) return false;
  return ownerUserId !== signedInUserId;
}

export function outboxEntryIsHeld(ownerUserId: string | null | undefined, signedInUserId: string | null): boolean {
  return !signedInUserId || !ownerUserId || ownerUserId !== signedInUserId;
}

export function outboxEntriesForThisAccount(entries: readonly OutboxEntry[], signedInUserId: string | null): OutboxEntry[] {
  return entries.filter((entry) => !outboxEntryIsHeld(entry.ownerUserId, signedInUserId));
}

export function outboxEntriesForAnotherAccount(entries: readonly OutboxEntry[], signedInUserId: string | null): number {
  return entries.filter((entry) => outboxEntryIsForAnotherAccount(entry.ownerUserId, signedInUserId)).length;
}

export function outboxEntriesWithoutOwner(entries: readonly OutboxEntry[], signedInUserId: string | null): number {
  return signedInUserId ? entries.filter((entry) => !entry.ownerUserId).length : 0;
}

export async function refreshOutbox(): Promise<OutboxEntry[]> {
  try {
    const rows = await tx<OutboxEntry[]>("readonly", (store) => store.getAll() as IDBRequest<OutboxEntry[]>);
    cache = rows.sort((a, b) => a.createdAt - b.createdAt);
  } catch {
    cache = [];
  }
  publish();
  return cache;
}

function withKeptUploads(
  batch: OutboxMediaBatch,
  linkedRecordId: string | null | undefined,
  taken: Set<string>
): OutboxMediaBatch {
  const link = { linkedRecordType: batch.linkedRecordType, linkedRecordId };
  const uploads = batch.files.map((file, index) => batch.uploads?.[index] ?? keptUploadFor(file, link));
  const distinct = uploads.map((upload) => {
    if (!upload || taken.has(upload.objectKey)) return null;
    taken.add(upload.objectKey);
    return upload;
  });
  return distinct.some(Boolean) ? { ...batch, uploads: distinct } : batch;
}

async function handOverKeptUploads(media: OutboxMediaBatch[]): Promise<void> {
  const handed: string[] = [];
  for (const batch of media) {
    batch.uploads?.forEach((upload, index) => {
      if (!upload) return;
      handOverKeptUpload(batch.files[index], upload);
      handed.push(upload.objectKey);
    });
  }
  if (!handed.length) return;
  await import("@/lib/media").then(
    ({ forgetStagedObject }) => handed.forEach(forgetStagedObject),
    () => undefined
  );
}

export async function queueOffline(
  entry: Omit<OutboxEntry, "id" | "createdAt" | "attempts" | "failure" | "ownerUserId">
): Promise<void> {
  const taken = new Set<string>();
  const media = (entry.media ?? [])
    .map(withTranscribeFlags)
    .map((batch) => withKeptUploads(batch, batch.linkedRecordId ?? entry.createdId, taken));
  await tx("readwrite", (store) =>
    store.add({
      ...entry,
      media,
      createdAt: Date.now(),
      attempts: 0,
      failure: null,
      ownerUserId: outboxSessionUserId
    } as OutboxEntry)
  );
  await handOverKeptUploads(media);
  await refreshOutbox();
}

const sendingEntries = new Map<number, AbortController>();

function heldUploads(entry: OutboxEntry | undefined): PartUpload[] {
  if (!entry) return [];
  const sent = new Set(entry.uploadedBatches ?? []);
  return entry.media.flatMap((batch, index) =>
    sent.has(index) ? [] : (batch.uploads ?? []).filter((upload): upload is PartUpload => upload !== null)
  );
}

export async function discardOutboxEntry(id: number): Promise<void> {
  sendingEntries.get(id)?.abort();
  const entry = await tx("readonly", (store) => store.get(id) as IDBRequest<OutboxEntry | undefined>);
  await tx("readwrite", (store) => store.delete(id));
  await refreshOutbox();
  const held = heldUploads(entry);
  if (!held.length) return;
  const { releaseHeldUpload } = await import("@/lib/media");
  await Promise.all(held.map((upload) => releaseHeldUpload(upload)));
}

export async function claimUnownedOutboxEntries(): Promise<void> {
  const owner = outboxSessionUserId;
  if (!owner) return;
  for (const entry of await refreshOutbox()) {
    if (entry.ownerUserId || entry.id === undefined) continue;
    await tx("readwrite", (store) => store.put({ ...entry, ownerUserId: owner }));
  }
  await refreshOutbox();
}

export async function discardHeldOutboxEntries(): Promise<void> {
  const owner = outboxSessionUserId;
  if (!owner) return;
  for (const id of outboxEntryIdsToDiscard(await refreshOutbox())) {
    await tx("readwrite", (store) => store.delete(id));
  }
  await refreshOutbox();
}

async function markFailure(entry: OutboxEntry, failure: string, extra: Partial<OutboxEntry> = {}): Promise<void> {
  await updateEntry(entry.id!, () => ({ ...entry, ...extra, attempts: entry.attempts + 1, failure }));
}

export async function resolvePossibleDuplicate(
  entry: OutboxEntry,
  choice: "same" | "different",
  candidateId?: string
): Promise<SyncResult> {
  const target = candidateId ?? entry.possibleDuplicate?.candidates?.[0]?.id;
  const next = choice === "same" && target ? samePersonEntry(entry, target) : differentPersonEntry(entry);
  await persistProgress(next);
  await refreshOutbox();
  return syncOutbox();
}

async function persistProgress(entry: OutboxEntry): Promise<void> {
  await updateEntry(entry.id!, () => entry);
}

function pendingFileCount(entry: OutboxEntry): number {
  return entry.media.reduce((sum, batch) => sum + batch.files.length, 0);
}

function isTransient(error: unknown): boolean {
  if (error instanceof ApiError) return error.status >= 500 || error.status === 408 || error.status === 429;
  return true;
}

function passesForNow(cause: unknown): boolean {
  const status = (cause as { status?: unknown } | null)?.status;
  return typeof status === "number" ? status >= 500 || status === 408 || status === 429 : true;
}

export function uploadFailureIsOffline(error: unknown): boolean {
  return isTransient(error) && !(error instanceof ApiError);
}

export type SyncResult = { synced: number; failed: number; remaining: number; stoppedOffline: boolean; trouble: string | null };

export function uploadTrouble(error: unknown): string {
  const status = error instanceof ApiError ? error.status : (error as { status?: unknown } | null)?.status;
  const why =
    typeof status !== "number"
      ? "the connection broke off."
      : status === 429
        ? "the server asks for a pause."
        : status === 408
          ? "the server took too long to answer."
          : `the server has a fault of its own (${status}).`;
  return `Not sent yet: ${why} It stays on this device.`;
}

let syncing: Promise<SyncResult> | null = null;

export function syncOutbox(): Promise<SyncResult> {
  if (syncing) return syncing;
  syncing = runSync().finally(() => {
    syncing = null;
  });
  return syncing;
}

async function runSync(): Promise<SyncResult> {
  const entries = await refreshOutbox();
  let synced = 0;
  let failed = 0;
  let stoppedOffline = false;
  let trouble: string | null = null;
  const sessionUserId = outboxSessionUserId;

  for (const entry of entries) {
    if (entry.failure) continue;
    if (outboxEntryIsHeld(entry.ownerUserId, sessionUserId)) continue;
    const progress: OutboxEntry = { ...entry };
    const sending = new AbortController();
    sendingEntries.set(progress.id!, sending);
    try {
      if (progress.mediaOnly) {
        progress.created = true;
      }
      if (!progress.created) {
        try {
          const saved = await apiFetch<{ id: string; steps?: Array<{ id: string }> }>(
            progress.endpoint,
            { method: progress.method, body: progress.body },
            { replay: true }
          );
          const createdId = typeof saved?.id === "string" && saved.id ? saved.id : null;
          if (!createdId) {
            const files = pendingFileCount(progress);
            await markFailure(
              progress,
              `Couldn’t confirm this save. Kept on this device${files ? ` with ${countNoun(files, "file")}` : ""} — check the record arrived before discarding.`
            );
            failed += 1;
            continue;
          }
          progress.created = true;
          progress.createdId = createdId;
          progress.createdStepIds = (saved?.steps ?? []).map((step) => step.id);
        } catch (error) {
          if (error instanceof ApiError && error.status === 409) {
            const files = pendingFileCount(progress);
            const hold = holdFromPayload(error.payload);
            if (hold) {
              const possibleDuplicate = {
                message: hold.message,
                candidates: hold.candidates.slice(0, 5).map((candidate) => ({
                  id: candidate.artisan.id,
                  name: candidate.artisan.name,
                  place: candidate.artisan.place ?? null,
                  craft: candidate.artisan.craft ?? null
                }))
              };
              await markFailure(progress, possibleDuplicateSentence({ possibleDuplicate }) ?? hold.message, { possibleDuplicate });
              failed += 1;
              continue;
            }
            await markFailure(
              progress,
              `Possible duplicate. ${error.message} Kept on this device${files ? ` with ${countNoun(files, "file")}` : ""}.`
            );
            failed += 1;
            continue;
          }
          throw error;
        }
        await persistProgress(progress);
      }

      const mediaFailed: Array<{ name: string }> = [];
      const uploaded = new Set(progress.uploadedBatches ?? []);
      if (progress.createdId || progress.mediaOnly) {
        for (const [index, batch] of progress.media.entries()) {
          if (uploaded.has(index) || !batch.files.length) continue;
          const linkedRecordId = progress.mediaOnly
            ? (batch.linkedRecordId ?? null)
            : batch.stepIndex === undefined
              ? progress.createdId
              : (progress.createdStepIds?.[batch.stepIndex] ?? null);
          if (!linkedRecordId && !progress.mediaOnly) {
            mediaFailed.push(...batch.files.map((file) => ({ name: file.name })));
            continue;
          }
          restoreSpokenLanguages(batch);
          const uploads = uploadsFor(batch, batch.files);
          progress.media = progress.media.map((queued, position) => (position === index ? { ...queued, uploads } : queued));
          const resumeFor = (position: number): PartResume => ({
            saved: uploads[position] ?? null,
            save: async (upload) => {
              uploads[position] = upload;
              await saveHeldUpload(progress.id!, index, position, upload);
            }
          });
          const { uploadMediaBatch } = await import("@/lib/media");
          const result = await uploadMediaBatch({
            files: batch.files,
            linkedRecordType: batch.linkedRecordType,
            linkedRecordId,
            caption: batch.caption,
            location: batch.location,
            recordedAt: batch.recordedAt ?? undefined,
            recordedTimezone: batch.recordedTimezone ?? undefined,
            extraMetadata: batch.extraMetadata,
            alwaysTranscribe: batch.alwaysTranscribe ?? batch.transcribeAudio === true,
            transcribe: transcribeFlagsFor(batch, batch.files),
            derivedFromId: batch.derivedFromId,
            derivation: batch.derivation,
            resumeFor,
            signal: sending.signal
          });
          if (sending.signal.aborted) break;
          const outstanding = batch.files.filter((_, position) => !result.uploadedByIndex[position]);
          if (outstanding.length) {
            const queued = progress.media[index];
            progress.media = progress.media.map((entryBatch, position) =>
              position === index ? narrowedBatch(queued, outstanding) : entryBatch
            );
          } else {
            uploaded.add(index);
            progress.media = progress.media.map((entryBatch, position) =>
              position === index ? { ...entryBatch, uploads: undefined } : entryBatch
            );
          }
          progress.uploadedBatches = Array.from(uploaded);
          await persistProgress(progress);
          const later = result.failed.find((failure) => passesForNow(failure.cause));
          if (later && result.failed.every((failure) => passesForNow(failure.cause))) throw later.cause;
          mediaFailed.push(...result.failed);
        }
      }
      if (sending.signal.aborted) continue;
      if (mediaFailed.length) {
        await markFailure(
          progress,
          `Saved, but ${countNoun(mediaFailed.length, "file")} didn’t upload: ${mediaFailed.map((f) => f.name).join(", ")}. Re-attach them.`
        );
        failed += 1;
        await refreshOutbox();
        continue;
      }

      await tx("readwrite", (store) => store.delete(progress.id!));
      await refreshOutbox();
      synced += 1;
    } catch (error) {
      if (sending.signal.aborted) continue;
      if (isTransient(error)) {
        stoppedOffline = true;
        trouble = uploadTrouble(error);
        break;
      }
      await markFailure(progress, apiErrorMessage(error, "This entry couldn’t be saved."));
      failed += 1;
    } finally {
      sendingEntries.delete(progress.id!);
    }
  }

  const remaining = outboxEntriesForThisAccount(await refreshOutbox(), sessionUserId).length;
  return { synced, failed, remaining, stoppedOffline, trouble };
}

export async function queueMediaOnly({ label, media }: { label: string; media: OutboxMediaBatch[] }): Promise<void> {
  await queueOffline({
    label,
    endpoint: "",
    method: "POST",
    body: "",
    media: media.filter((batch) => batch.files.length),
    mediaOnly: true,
    created: true,
    createdId: null
  });
}

const IDENTITY_NUMBER_KEYS = ["aadhaarNumber", "pehchanCardNumber"] as const;

export const IDENTITY_NEEDS_SIGNAL_MESSAGE =
  "This artisan has an Aadhaar or Pehchan card number, which is never kept on this device. Nothing was saved and the form is kept as it is. Save again when you are online.";

export const IDENTITY_SEND_DROPPED_MESSAGE =
  "The connection dropped while this artisan was being saved, so it may or may not have been saved. When you are online, look for the artisan in the list before saving again; add the photos there if it is already recorded.";

export function bodyCarriesIdentityNumber(payload: string): boolean {
  let parsed: unknown;
  try {
    parsed = JSON.parse(payload);
  } catch {
    return false;
  }
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return false;
  const record = parsed as Record<string, unknown>;
  return IDENTITY_NUMBER_KEYS.some((key) => typeof record[key] === "string" && record[key] !== "");
}

export function outboxEntryIdsToDiscard(entries: readonly OutboxEntry[]): number[] {
  return entries.filter((entry) => entry.id !== undefined && !entry.ownerUserId).map((entry) => entry.id as number);
}

export type SaveOutcome<T> = { queued: true } | { queued: false; saved: T };

export async function saveOrQueue<T extends { id: string }>({
  label,
  endpoint,
  method,
  body,
  media,
  base
}: {
  label: string;
  endpoint: string;
  method: "POST" | "PATCH";
  body: unknown;
  media?: OutboxMediaBatch[];
  base?: object | null;
}): Promise<SaveOutcome<T>> {
  if (method === "PATCH" && base && body && typeof body === "object") body = editedFields(body as Record<string, unknown>, base);
  const payload = JSON.stringify(bodyWithClientKey(endpoint, method, writeBody(body, method)));
  const queue = async (afterSend: boolean) => {
    if (bodyCarriesIdentityNumber(payload)) throw new Error(afterSend ? IDENTITY_SEND_DROPPED_MESSAGE : IDENTITY_NEEDS_SIGNAL_MESSAGE);
    await queueOffline({
      label,
      endpoint,
      method,
      body: payload,
      media: (media ?? []).filter((batch) => batch.files.length)
    });
    noteRequestSucceeded(method, endpoint);
    return { queued: true } as const;
  };

  if (typeof navigator !== "undefined" && navigator.onLine === false) return queue(false);

  try {
    return { queued: false, saved: await apiFetch<T>(endpoint, { method, body: payload }) };
  } catch (error) {
    if (isTransient(error) && !(error instanceof ApiError)) return queue(true);
    throw error;
  }
}
