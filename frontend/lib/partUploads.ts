export const MULTIPART_THRESHOLD = 16 * 1024 * 1024;
export const STORAGE_STALL_MS = 60_000;
export const STORAGE_FINALIZE_MS = 5 * 60_000;
export const PART_MAX_ATTEMPTS = 3;
export const PART_COMPLETE_RESTART_AFTER = 3;
const PART_RETRY_STEP_MS = 800;

export type StorageFailure = "refused" | "stalled" | "cancelled" | "unreachable" | "network";

const STORAGE_FAILURE_WORDS: Record<StorageFailure, (status: number | null) => string> = {
  refused: (status) => `Upload refused (${status}).`,
  stalled: () => `The upload stalled: nothing was sent for ${STORAGE_STALL_MS / 1000} seconds.`,
  cancelled: () => "Upload cancelled",
  unreachable: () => "The upload didn't finish: the connection dropped.",
  network: () => "The connection changed, so the upload sends that part again."
};

export type StoragePutFacts = { status?: number | null; sentBytes: number; totalBytes: number; target?: string | null };

export class StoragePutError extends Error {
  readonly failure: StorageFailure;
  readonly status: number | null;
  readonly sentBytes: number;
  readonly totalBytes: number;
  readonly target: string | null;

  constructor(failure: StorageFailure, facts: StoragePutFacts) {
    super(STORAGE_FAILURE_WORDS[failure](facts.status ?? null));
    this.name = "StoragePutError";
    this.failure = failure;
    this.status = facts.status ?? null;
    this.sentBytes = facts.sentBytes;
    this.totalBytes = facts.totalBytes;
    this.target = facts.target ?? null;
  }
}

function withoutQuery(url: string): string | null {
  try {
    const parsed = new URL(url);
    return `${parsed.origin}${parsed.pathname}`;
  } catch {
    return null;
  }
}

export class PartUploadGone extends Error {
  constructor() {
    super("Storage no longer holds this upload, so it starts again.");
    this.name = "PartUploadGone";
  }
}

export class PartTagUnreadable extends Error {
  constructor() {
    super("The upload server did not return a part tag.");
    this.name = "PartTagUnreadable";
  }
}

export function browserOffline(): boolean {
  return typeof navigator !== "undefined" && navigator.onLine === false;
}

function cancelled(): StoragePutError {
  return new StoragePutError("cancelled", { sentBytes: 0, totalBytes: 0 });
}

function watchNetwork(onChange: () => void): () => void {
  if (typeof window === "undefined") return () => undefined;
  window.addEventListener("online", onChange);
  window.addEventListener("offline", onChange);
  return () => {
    window.removeEventListener("online", onChange);
    window.removeEventListener("offline", onChange);
  };
}

export function pause(ms: number, signal?: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) return reject(cancelled());
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", onAbort);
      resolve();
    }, ms);
    const onAbort = () => {
      clearTimeout(timer);
      reject(cancelled());
    };
    signal?.addEventListener("abort", onAbort, { once: true });
  });
}

export type StoragePut = {
  url: string;
  body: Blob;
  headers?: Record<string, string>;
  onProgress?: (sent: number, total: number) => void;
  signal?: AbortSignal;
};

export type StorageTransport = (put: StoragePut) => Promise<{ etag: string | null }>;

export const putToStorage: StorageTransport = ({ url, body, headers, onProgress, signal }) =>
  new Promise((resolve, reject) => {
    const total = body.size;
    let sent = 0;
    const fail = (failure: StorageFailure, status: number | null = null) =>
      reject(new StoragePutError(failure, { status, sentBytes: sent, totalBytes: total, target: withoutQuery(url) }));
    if (signal?.aborted) return fail("cancelled");
    const xhr = new XMLHttpRequest();
    let ending: StorageFailure = "cancelled";
    let watchdog: ReturnType<typeof setTimeout> | null = null;
    const end = (failure: StorageFailure) => {
      ending = failure;
      xhr.abort();
    };
    const arm = (ms: number) => {
      if (watchdog !== null) clearTimeout(watchdog);
      watchdog = setTimeout(() => end("stalled"), ms);
    };
    const onAbort = () => end("cancelled");
    const unwatch = watchNetwork(() => end("network"));
    const settle = (finish: () => void) => {
      if (watchdog !== null) clearTimeout(watchdog);
      watchdog = null;
      unwatch();
      signal?.removeEventListener("abort", onAbort);
      finish();
    };
    xhr.open("PUT", url, true);
    Object.entries(headers ?? {}).forEach(([key, value]) => xhr.setRequestHeader(key, value));
    xhr.timeout = 0;
    xhr.upload.onprogress = (event) => {
      arm(STORAGE_STALL_MS);
      if (event.loaded > 0) sent = event.loaded;
      if (event.lengthComputable) onProgress?.(event.loaded, event.total);
    };
    xhr.upload.onload = () => arm(STORAGE_FINALIZE_MS);
    xhr.onload = () =>
      settle(() => {
        if (xhr.status < 200 || xhr.status >= 300) return fail("refused", xhr.status);
        onProgress?.(total, total);
        resolve({ etag: (xhr.getResponseHeader("ETag") ?? "").replace(/"/g, "") || null });
      });
    xhr.onerror = () => settle(() => fail(browserOffline() ? "network" : "unreachable"));
    xhr.onabort = () => settle(() => fail(ending));
    signal?.addEventListener("abort", onAbort, { once: true });
    arm(STORAGE_STALL_MS);
    xhr.send(body);
  });

export type SentPart = { partNumber: number; etag: string };

export type PartUpload = {
  objectKey: string;
  uploadId: string;
  bucket: string;
  partSize: number;
  sizeBytes: number;
  lastModified: number | null;
  partsDone: SentPart[];
  completeFailures: number;
  assembled: boolean;
  publicUrl: string | null;
};

export type PartResume = { saved: PartUpload | null; save: (upload: PartUpload | null) => Promise<void> };

export type PartStore = {
  start: () => Promise<PartUpload>;
  sign: (upload: PartUpload, partNumbers: number[]) => Promise<Record<string, string> | null | undefined>;
  assemble: (upload: PartUpload) => Promise<PartUpload>;
  discard: (upload: PartUpload) => Promise<void>;
};

function lastModifiedOf(file: Blob): number | null {
  const stamp = (file as Partial<File>).lastModified;
  return typeof stamp === "number" ? stamp : null;
}

export function startedUpload(
  fields: { objectKey: string; uploadId: string; bucket?: string | null; partSize: number; partsDone?: SentPart[] | null },
  file: Blob
): PartUpload {
  return {
    objectKey: fields.objectKey,
    uploadId: fields.uploadId,
    bucket: fields.bucket ?? "",
    partSize: fields.partSize,
    sizeBytes: file.size,
    lastModified: lastModifiedOf(file),
    partsDone: mergeParts([], fields.partsDone ?? []),
    completeFailures: 0,
    assembled: false,
    publicUrl: null
  };
}

export function landedUpload(fields: { objectKey: string; bucket: string; publicUrl?: string | null }, file: Blob): PartUpload {
  return {
    ...startedUpload({ objectKey: fields.objectKey, uploadId: "", bucket: fields.bucket, partSize: file.size }, file),
    assembled: true,
    publicUrl: fields.publicUrl ?? null
  };
}

export function sameSource(upload: Pick<PartUpload, "sizeBytes" | "lastModified">, file: Blob): boolean {
  return upload.sizeBytes === file.size && (upload.lastModified ?? null) === lastModifiedOf(file);
}

export function landedFor(resume: PartResume | undefined, file: Blob): PartUpload | null {
  const saved = resume?.saved;
  return saved && saved.assembled && sameSource(saved, file) ? saved : null;
}

export function mergeParts(a: SentPart[], b: SentPart[]): SentPart[] {
  const byNumber = new Map<number, SentPart>();
  for (const part of [...a, ...b]) byNumber.set(part.partNumber, part);
  return [...byNumber.values()].sort((x, y) => x.partNumber - y.partNumber);
}

export function missingParts(upload: Pick<PartUpload, "sizeBytes" | "partSize" | "partsDone">): number[] {
  const count = Math.max(1, Math.ceil(upload.sizeBytes / upload.partSize));
  const done = new Set(upload.partsDone.map((part) => part.partNumber));
  return Array.from({ length: count }, (_, index) => index + 1).filter((partNumber) => !done.has(partNumber));
}

function serialSaves(resume: PartResume): (upload: PartUpload | null) => Promise<void> {
  let chain: Promise<void> = Promise.resolve();
  return (upload) => {
    const write = () => resume.save(upload);
    chain = chain.then(write, write);
    return chain;
  };
}

type PartVerdict = "resign" | "now" | "again" | "gone" | "stop";

function partVerdict(error: unknown, resigned: boolean, failures: number): PartVerdict {
  if (!(error instanceof StoragePutError) || error.failure === "cancelled") return "stop";
  if (error.failure === "network") return browserOffline() ? "stop" : "now";
  if (error.status === 404) return "gone";
  if (error.status === 403 && !resigned) return "resign";
  const lasting = error.status !== null && error.status < 500 && error.status !== 408 && error.status !== 429;
  if (lasting) return "stop";
  return failures + 1 >= PART_MAX_ATTEMPTS ? "stop" : "again";
}

type PartSend = {
  store: PartStore;
  transport: StorageTransport;
  upload: PartUpload;
  partNumber: number;
  body: Blob;
  url: string | undefined;
  onSent: (sent: number) => void;
  signal?: AbortSignal;
};

async function signOne(store: PartStore, upload: PartUpload, partNumber: number): Promise<string> {
  const url = (await store.sign(upload, [partNumber]))?.[String(partNumber)];
  if (!url) throw new Error("The upload server did not sign every part.");
  return url;
}

async function sendPart({ store, transport, upload, partNumber, body, url, onSent, signal }: PartSend): Promise<string> {
  let target = url ?? (await signOne(store, upload, partNumber));
  let resigned = false;
  let failures = 0;
  for (;;) {
    try {
      const { etag } = await transport({ url: target, body, onProgress: (sent) => onSent(sent), signal });
      if (!etag) throw new PartTagUnreadable();
      return etag;
    } catch (error) {
      onSent(0);
      const verdict = partVerdict(error, resigned, failures);
      if (verdict === "stop") throw error;
      if (verdict === "gone") throw new PartUploadGone();
      if (verdict === "resign") {
        resigned = true;
        target = await signOne(store, upload, partNumber);
      } else if (verdict === "again") {
        failures += 1;
        await pause(PART_RETRY_STEP_MS * failures, signal);
      }
    }
  }
}

async function runParts(numbers: number[], width: number, send: (partNumber: number) => Promise<void>): Promise<void> {
  let cursor = 0;
  let failure: { error: unknown } | null = null;
  const lane = async () => {
    while (cursor < numbers.length && failure === null) {
      const partNumber = numbers[cursor];
      cursor += 1;
      try {
        await send(partNumber);
      } catch (error) {
        failure ??= { error };
      }
    }
  };
  await Promise.all(Array.from({ length: Math.max(1, Math.min(width, numbers.length)) }, lane));
  if (failure !== null) throw (failure as { error: unknown }).error;
}

export type ResumableSend = {
  file: Blob;
  resume: PartResume;
  store: PartStore;
  transport?: StorageTransport;
  concurrency?: number;
  onProgress?: (sent: number, total: number) => void;
  signal?: AbortSignal;
};

async function sendMissingParts(start: PartUpload, job: ResumableSend, save: (upload: PartUpload) => Promise<void>): Promise<PartUpload> {
  const { file, store, transport = putToStorage, concurrency = 1, onProgress, signal } = job;
  let upload = start;
  const moving = new Map<number, number>();
  const report = () => {
    const landed = upload.partsDone.reduce((sum, part) => sum + Math.min(upload.partSize, file.size - (part.partNumber - 1) * upload.partSize), 0);
    const inFlight = [...moving.values()].reduce((sum, sent) => sum + sent, 0);
    onProgress?.(Math.min(file.size, landed + inFlight), file.size);
  };
  const missing = missingParts(upload);
  const urls = missing.length ? ((await store.sign(upload, missing)) ?? {}) : {};
  const sendOne = async (partNumber: number) => {
    const offset = (partNumber - 1) * upload.partSize;
    const body = file.slice(offset, Math.min(file.size, offset + upload.partSize));
    const onSent = (sent: number) => {
      moving.set(partNumber, sent);
      report();
    };
    const etag = await sendPart({ store, transport, upload, partNumber, body, url: urls[String(partNumber)], onSent, signal });
    moving.delete(partNumber);
    upload = { ...upload, partsDone: mergeParts(upload.partsDone, [{ partNumber, etag }]) };
    report();
    await save(upload);
  };
  report();
  const probe = !upload.partsDone.length && missing.length ? missing.slice(0, 1) : [];
  if (probe.length) await sendOne(probe[0]);
  await runParts(missing.slice(probe.length), concurrency, sendOne);
  return upload;
}

async function restartParts(upload: PartUpload, store: PartStore, save: (upload: PartUpload | null) => Promise<void>): Promise<void> {
  await store.discard(upload).catch(() => undefined);
  await save(null);
}

async function assembleParts(upload: PartUpload, job: ResumableSend, save: (upload: PartUpload | null) => Promise<void>): Promise<PartUpload> {
  let assembled: PartUpload;
  try {
    assembled = await job.store.assemble(upload);
  } catch (failure) {
    if (job.signal?.aborted || browserOffline()) throw failure;
    const tries = upload.completeFailures + 1;
    if (tries >= PART_COMPLETE_RESTART_AFTER) await restartParts(upload, job.store, save);
    else await save({ ...upload, completeFailures: tries });
    throw failure;
  }
  const done: PartUpload = { ...assembled, assembled: true, completeFailures: 0 };
  await save(done);
  return done;
}

export async function sendResumableParts(job: ResumableSend): Promise<PartUpload> {
  const save = serialSaves(job.resume);
  const saved = job.resume.saved;
  const kept = saved && sameSource(saved, job.file) ? saved : null;
  if (saved && !kept) await restartParts(saved, job.store, save);
  if (kept?.assembled) return kept;
  let upload = kept ?? (await job.store.start());
  if (!kept) await save(upload);
  try {
    upload = await sendMissingParts(upload, job, save);
  } catch (error) {
    if (error instanceof PartUploadGone) await save(null);
    throw error;
  }
  return assembleParts(upload, job, save);
}
