"use client";

const DB_NAME = "field-repo-drafts";
const DB_VERSION = 1;
const STORE = "drafts";

export type FormDraftRecord = {
  key: string;
  account: string;
  formKind: string;
  recordKey: string;
  label: string;
  savedAt: string;
  fields: Record<string, unknown>;
  parentId: string | null;
  parentLabel: string | null;
};

const IDENTITY_KEY = /aadhaar|pehchan/i;

export function stripIdentity(fields: Record<string, unknown>): Record<string, unknown> {
  return Object.fromEntries(Object.entries(fields).filter(([key]) => !IDENTITY_KEY.test(key)));
}

export function newDraftPrefix(parentId: string | null | undefined): string {
  return `new-${parentId ? `p_${parentId.replace(/[^A-Za-z0-9_-]/g, "_")}` : "none"}-`;
}

export function newRecordKey(parentId: string | null | undefined): string {
  const c = typeof globalThis !== "undefined" ? (globalThis.crypto as Crypto | undefined) : undefined;
  const id = c && typeof c.randomUUID === "function" ? c.randomUUID() : `${Date.now().toString(36)}${Math.random().toString(36).slice(2)}`;
  return newDraftPrefix(parentId) + id;
}

export function editRecordKey(recordId: string): string {
  return `rec-${recordId}`;
}

export function besideRecordKey(recordId: string): string {
  return `${editRecordKey(recordId)}-beside-${newRecordKey(null).slice(newDraftPrefix(null).length)}`;
}

export function draftStoreKey(account: string, formKind: string, recordKey: string): string {
  return `${account}|${formKind}|${recordKey}`;
}

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

export function draftOfferSentence(draft: Pick<FormDraftRecord, "label" | "savedAt" | "parentLabel">): string {
  const at = new Date(draft.savedAt);
  const when = Number.isFinite(at.getTime())
    ? `${at.getDate()} ${MONTHS[at.getMonth()]}, ${String(at.getHours()).padStart(2, "0")}:${String(at.getMinutes()).padStart(2, "0")}`
    : "";
  return (
    "Unsaved draft" +
    (draft.parentLabel?.trim() ? ` for ${draft.parentLabel.trim()}` : "") +
    (draft.label.trim() ? ` (“${draft.label.trim()}”)` : "") +
    (when ? `, last changed ${when}.` : ".")
  );
}

export function waitingDrafts(
  drafts: readonly FormDraftRecord[],
  account: string,
  formKind: string,
  recordId: string | null,
  parentId: string | null | undefined
): FormDraftRecord[] {
  const own = recordId ? editRecordKey(recordId) : newDraftPrefix(parentId);
  return drafts
    .filter((draft) => draft.account === account && draft.formKind === formKind)
    .filter((draft) =>
      recordId ? draft.recordKey === own || draft.recordKey.startsWith(`${own}-beside-`) : draft.recordKey.startsWith(own)
    )
    .sort((a, b) => b.savedAt.localeCompare(a.savedAt));
}

export type DraftsOnForm = {
  recordKey: string;
  offers: FormDraftRecord[];
  inHand: FormDraftRecord | null;
};

export function openWithDrafts(recordId: string | null, parentId: string | null | undefined, waiting: FormDraftRecord[] | null): DraftsOnForm {
  const free = recordId ? (waiting?.length === 0 ? editRecordKey(recordId) : besideRecordKey(recordId)) : newRecordKey(parentId);
  return { recordKey: free, offers: waiting ?? [], inHand: null };
}

export function takeDraft(held: DraftsOnForm, chosen: FormDraftRecord, typed: FormDraftRecord | null): DraftsOnForm {
  const before = typed ?? held.inHand;
  const others = held.offers.filter((offer) => offer.recordKey !== chosen.recordKey);
  return { recordKey: chosen.recordKey, inHand: chosen, offers: before ? [before, ...others] : others };
}

export function dropOffer(held: DraftsOnForm, unwanted: FormDraftRecord): DraftsOnForm {
  return { ...held, offers: held.offers.filter((offer) => offer.recordKey !== unwanted.recordKey) };
}

export function forgetDraft(held: DraftsOnForm, recordId: string | null, parentId: string | null | undefined): DraftsOnForm {
  return { ...held, inHand: null, recordKey: recordId ? besideRecordKey(recordId) : newRecordKey(parentId) };
}

let dbPromise: Promise<IDBDatabase> | null = null;

function openDb(): Promise<IDBDatabase> {
  if (typeof indexedDB === "undefined") return Promise.reject(new Error("IndexedDB unavailable"));
  if (!dbPromise) {
    dbPromise = new Promise((resolve, reject) => {
      const request = indexedDB.open(DB_NAME, DB_VERSION);
      request.onupgradeneeded = () => {
        const db = request.result;
        if (!db.objectStoreNames.contains(STORE)) db.createObjectStore(STORE, { keyPath: "key" });
      };
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error ?? new Error("Cannot open drafts"));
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
        const request = run(db.transaction(STORE, mode).objectStore(STORE));
        request.onsuccess = () => resolve(request.result);
        request.onerror = () => reject(request.error ?? new Error("Draft write failed"));
      })
  );
}

export async function writeDraft(draft: Omit<FormDraftRecord, "key">): Promise<void> {
  const record: FormDraftRecord = {
    ...draft,
    fields: stripIdentity(draft.fields),
    key: draftStoreKey(draft.account, draft.formKind, draft.recordKey)
  };
  await tx("readwrite", (store) => store.put(record));
}

export async function readWaitingDrafts(
  account: string,
  formKind: string,
  recordId: string | null,
  parentId: string | null | undefined
): Promise<FormDraftRecord[]> {
  const all = await tx<FormDraftRecord[]>("readonly", (store) => store.getAll() as IDBRequest<FormDraftRecord[]>);
  return waitingDrafts(all, account, formKind, recordId, parentId);
}

export async function deleteDraft(account: string, formKind: string, recordKey: string): Promise<void> {
  await tx("readwrite", (store) => store.delete(draftStoreKey(account, formKind, recordKey)));
}

export const DRAFT_PAUSE_MS = 700;
export const DRAFT_LONGEST_UNSAVED_MS = 5000;

export function draftSaveDelay(unsavedSince: number, now: number): number {
  return Math.max(0, Math.min(DRAFT_PAUSE_MS, unsavedSince + DRAFT_LONGEST_UNSAVED_MS - now));
}

export function workshopFromDraft(fields: Record<string, unknown>): string | null {
  const id = fields.workshopId;
  if (typeof id !== "string") return null;
  return id || fields.workshopTouched === true ? id : null;
}
