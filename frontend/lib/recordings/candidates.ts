import { SPOKEN_AUTO } from "@/lib/transcript/spokenLanguage";
import { transcribableKind } from "@/lib/transcript/uploadChoice";

import type { AlreadyHere } from "./api";
import { archiveKind, ArchiveProblem, listArchive, plainName } from "./archive";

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
  open: () => Promise<Blob>;
  refused: string | null;
  note: string | null;
  here: AlreadyHere | null;
  sha256: string | null;
  ticked: boolean;
  language: string;
  private: boolean;
  step: Step;
  fraction: number;
  error: string | null;
};

export function typeOf(name: string, given = ""): string {
  if (given && given !== "application/octet-stream") return given;
  return TYPES[name.split(".").pop()?.toLowerCase() ?? ""] ?? given;
}

function refusal(name: string, size: number, kind: Candidate["kind"], inArchive: boolean): string | null {
  if (inArchive && archiveKind(name)) return "An archive inside the archive. Unpack it first, then add it.";
  if (!kind) return "Not a sound recording or a video.";
  if (size === 0) return "This file is empty.";
  if (kind === "AUDIO" && size > RECORDING_MAX_BYTES) return "Larger than 1 GB. Split it into shorter parts.";
  return null;
}

let counter = 0;

function candidate(name: string, size: number, given: string, inArchive: boolean, open: () => Promise<Blob>, barred?: string): Candidate {
  const type = typeOf(name, given);
  const kind = transcribableKind({ name, size, type, lastModified: 0 });
  const refused = barred ?? refusal(name, size, kind, inArchive);
  counter += 1;
  return {
    key: `candidate-${counter}`,
    name,
    size,
    kind,
    open,
    refused,
    note: !refused && size > RECORDING_MAX_BYTES ? "Larger than 1 GB: only its sound is taken." : null,
    here: null,
    sha256: null,
    ticked: !refused,
    language: SPOKEN_AUTO,
    private: false,
    step: refused ? "listed" : "checking",
    fraction: 0,
    error: null
  };
}

export async function candidatesOf(files: readonly File[], onRefused: (name: string, error: unknown) => void): Promise<Candidate[]> {
  const found: Candidate[] = [];
  for (const file of files) {
    if (!archiveKind(file.name)) {
      found.push(candidate(plainName(file.name), file.size, file.type, false, async () => file));
      continue;
    }
    try {
      const entries = await listArchive(file);
      if (!entries.length) throw new ArchiveProblem("There is no file in this archive.");
      for (const entry of entries) found.push(candidate(entry.name, entry.size, "", true, entry.open, entry.refused));
    } catch (error) {
      onRefused(plainName(file.name), error);
    }
  }
  return found;
}

export async function fileOf(row: Candidate): Promise<File> {
  const blob = await row.open();
  const type = typeOf(row.name, blob.type);
  if (blob instanceof File && blob.name === row.name && blob.type === type) return blob;
  return new File([blob], row.name, { type });
}
