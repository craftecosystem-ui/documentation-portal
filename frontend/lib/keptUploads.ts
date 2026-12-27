import type { PartResume, PartUpload } from "@/lib/partUploads";

const unfinished = new Map<string, PartUpload>();
const landed = new Map<string, PartUpload>();
const claimed = new Set<string>();
const handedOver = new Set<string>();
let ready = new WeakMap<File, PartUpload>();

export type KeptUpload = PartResume & { close: (sent: boolean) => void };

export type RecordLink = { linkedRecordType?: string | null; linkedRecordId?: string | null };

export function signatureOf(file: File): string {
  return `${file.size}:${file.lastModified}:${file.type}`;
}

function landingKey(file: File, link: RecordLink): string {
  return `${signatureOf(file)}|${link.linkedRecordType ?? ""}:${link.linkedRecordId ?? ""}`;
}

export function claimKeptUpload(file: File, link: RecordLink | null): KeptUpload | null {
  const signature = signatureOf(file);
  if (claimed.has(signature)) return null;
  claimed.add(signature);
  const landing = link ? landingKey(file, link) : null;
  const clear = () => {
    unfinished.delete(signature);
    if (landing !== null) landed.delete(landing);
  };
  return {
    saved: (landing !== null ? landed.get(landing) : undefined) ?? unfinished.get(signature) ?? null,
    save: async (upload) => {
      clear();
      if (!upload) return;
      if (upload.assembled && landing !== null) landed.set(landing, upload);
      else unfinished.set(signature, upload);
    },
    close: (sent) => {
      claimed.delete(signature);
      if (sent) clear();
    }
  };
}

export function keptUploadFor(file: File, link: RecordLink): PartUpload | null {
  const signature = signatureOf(file);
  if (claimed.has(signature)) return null;
  return landed.get(landingKey(file, link)) ?? ready.get(file) ?? unfinished.get(signature) ?? null;
}

export function noteReadyUpload(file: File, upload: PartUpload | null): void {
  if (upload) ready.set(file, upload);
  else ready.delete(file);
}

export function handOverKeptUpload(file: File, upload: PartUpload): void {
  handedOver.add(upload.objectKey);
  ready.delete(file);
  for (const kept of [unfinished, landed]) {
    for (const [key, held] of kept) if (held.objectKey === upload.objectKey) kept.delete(key);
  }
}

export function takeUnfinishedUpload(file: File): PartUpload | null {
  const signature = signatureOf(file);
  const held = claimed.has(signature) ? undefined : unfinished.get(signature);
  if (!held) return null;
  unfinished.delete(signature);
  return held;
}

export function wasHandedOver(objectKey: string): boolean {
  return handedOver.has(objectKey);
}

export function forgetKeptUploads(): void {
  unfinished.clear();
  landed.clear();
  handedOver.clear();
  ready = new WeakMap();
}

export function keepsUnfinishedObject(objectKey: string): boolean {
  return [...unfinished.values()].some((held) => held.objectKey === objectKey);
}
