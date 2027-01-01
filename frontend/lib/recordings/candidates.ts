import { sha256Hex } from "@/lib/questionnaire/hashFile";
import { SPOKEN_AUTO } from "@/lib/transcript/spokenLanguage";
import { transcribableKind } from "@/lib/transcript/uploadChoice";

import type { AlreadyHere } from "./api";
import { archiveKind, listArchive, plainName } from "./archive";

export const RECORDING_MAX_BYTES = 1024 * 1024 * 1024;

const TYPES: Record<string, string> = {
  m4a: "audio/mp4", mp3: "audio/mpeg", wav: "audio/wav", aac: "audio/aac", ogg: "audio/ogg", oga: "audio/ogg", opus: "audio/ogg",
  flac: "audio/flac", amr: "audio/amr", weba: "audio/webm", mp4: "video/mp4", m4v: "video/mp4", mov: "video/quicktime",
  webm: "video/webm", mkv: "video/x-matroska", "3gp": "video/3gpp", avi: "video/x-msvideo"
};

export type Step = "checking" | "listed" | "sending" | "saved" | "failed";

export type Candidate = {
  key: string;
  name: string;
  size: number;
  kind: "AUDIO" | "VIDEO" | null;
  recordedAt: Date | null;
  open: () => Promise<Blob>;
  refused: string | null;
  note: string | null;
  here: AlreadyHere | null;
  sha256: string | null;
  ticked: boolean;
  language: string;
  step: Step;
  fraction: number;
  error: string | null;
};

export function typeOf(name: string, given = ""): string {
  if (given && given !== "application/octet-stream") return given;
  return TYPES[name.split(".").pop()?.toLowerCase() ?? ""] ?? given;
}

export function dayInName(name: string): Date | null {
  const match = /(?:^|\D)(20\d\d)[-_.]?(0[1-9]|1[0-2])[-_.]?(0[1-9]|[12]\d|3[01])(?:\D|$)/.exec(name);
  if (!match) return null;
  const day = new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]), 12);
  return day.getDate() === Number(match[3]) && day.getTime() <= Date.now() ? day : null;
}

function refusal(name: string, size: number, kind: Candidate["kind"], inArchive: boolean): string | null {
  if (inArchive && archiveKind(name)) return "An archive inside the archive. Unpack it first, then add it.";
  if (!kind) return "Not a sound recording or a video.";
  if (size === 0) return "This file is empty.";
  if (kind === "AUDIO" && size > RECORDING_MAX_BYTES) return "Larger than 1 GB. Split it into shorter parts.";
  return null;
}

let counter = 0;

function candidate(name: string, size: number, given: string, recordedAt: Date | null, inArchive: boolean, open: () => Promise<Blob>): Candidate {
  const type = typeOf(name, given);
  const kind = transcribableKind({ name, size, type, lastModified: 0 });
  const refused = refusal(name, size, kind, inArchive);
  counter += 1;
  return {
    key: `candidate-${counter}`,
    name,
    size,
    kind,
    recordedAt: dayInName(name) ?? recordedAt,
    open,
    refused,
    note: !refused && size > RECORDING_MAX_BYTES ? "Larger than 1 GB: only its sound is taken." : null,
    here: null,
    sha256: null,
    ticked: !refused,
    language: SPOKEN_AUTO,
    step: refused ? "listed" : "checking",
    fraction: 0,
    error: null
  };
}

export async function candidatesOf(files: readonly File[]): Promise<Candidate[]> {
  const found: Candidate[] = [];
  for (const file of files) {
    if (!archiveKind(file.name)) {
      found.push(candidate(plainName(file.name), file.size, file.type, file.lastModified ? new Date(file.lastModified) : null, false, async () => file));
      continue;
    }
    for (const entry of await listArchive(file)) found.push(candidate(entry.name, entry.size, "", entry.modified, true, entry.open));
  }
  return found;
}

export async function fileOf(row: Candidate): Promise<File> {
  const blob = await row.open();
  const lastModified = row.recordedAt?.getTime() ?? Date.now();
  if (blob instanceof File && blob.name === row.name && blob.type) return blob;
  return new File([blob], row.name, { type: typeOf(row.name, blob.type), lastModified });
}

export const fingerprint = (file: Blob, onProgress?: (fraction: number) => void) => sha256Hex(file, onProgress);
