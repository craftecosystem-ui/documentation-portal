"use client";

import { Download, Link2, Share2 } from "lucide-react";
import { useEffect, useState } from "react";

import { FieldDialog } from "@/components/dialogs/FieldDialog";
import { LINK_TYPES, RecordEntryField, useRecordEntries } from "@/components/forms/RecordEntryField";
import { FieldBlock } from "@/components/tasks/TaskPrimitives";
import { Dropdown } from "@/components/ui/Dropdown";
import { SearchableMultiSelect, type SelectOption } from "@/components/ui/SearchableSelect";
import { apiFetch } from "@/lib/api";
import { countNoun } from "@/lib/format";
import { fileUrl, linkRecordings, shareRecording, zipUrl, type Recording } from "@/lib/recordings/api";
import { saveUrlToDevice } from "@/lib/saveToDevice";

const FILES = [
  { kind: "audio", label: "The recording itself" },
  { kind: "docx", label: "Transcript, Word (.docx)" },
  { kind: "pdf", label: "Transcript, PDF (.pdf)" },
  { kind: "txt", label: "Transcript, plain text (.txt)" },
  { kind: "md", label: "Transcript, Markdown (.md)" },
  { kind: "xlsx", label: "Transcript, table (.xlsx)" },
  { kind: "srt", label: "Subtitles (.srt)" },
  { kind: "vtt", label: "Subtitles (.vtt)" }
];

const LINKABLE = LINK_TYPES.filter((type) => type.value !== "media");

type DialogProps = { recordings: Recording[]; onClose: () => void };
type Changing = DialogProps & { onDone: (changed: Recording[]) => void };

function useSending() {
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const run = async (work: () => Promise<void>) => {
    setBusy(true);
    setProblem(null);
    try {
      await work();
    } catch (error) {
      setProblem(error instanceof Error && error.message ? error.message : "That didn't work. Try again.");
    } finally {
      setBusy(false);
    }
  };
  return { busy, problem, run };
}

function Problem({ children }: { children: string | null }) {
  if (!children) return null;
  return (
    <p role="alert" className="mt-3 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700 dark:border-red-900 dark:bg-red-950/40 dark:text-red-200">
      {children}
    </p>
  );
}

function Footer({ onClose, busy, disabled, label, onPress }: { onClose: () => void; busy: boolean; disabled: boolean; label: string; onPress: () => void }) {
  return (
    <>
      <button type="button" className="field-button-secondary" disabled={busy} onClick={onClose}>
        Cancel
      </button>
      <button type="button" className="field-button" disabled={busy || disabled} onClick={onPress}>
        {busy ? "Working…" : label}
      </button>
    </>
  );
}

const whatFor = (recordings: Recording[]) => (recordings.length === 1 ? "this recording" : countNoun(recordings.length, "recording"));

export function DownloadDialog({ recordings, onClose }: DialogProps) {
  const [files, setFiles] = useState<string[]>(["docx"]);
  const alone = recordings.length === 1 && files.length === 1 && files[0] === "audio";
  const download = () => {
    saveUrlToDevice(alone ? fileUrl(recordings[0].id) : zipUrl(recordings.map((row) => row.id), files), "");
    onClose();
  };
  return (
    <FieldDialog
      open
      onClose={onClose}
      icon={<Download className="h-4 w-4" aria-hidden />}
      title={`Download ${whatFor(recordings)}`}
      description={alone ? undefined : "Everything ticked comes as one ZIP. A recording without a transcript comes without one."}
      footer={<Footer onClose={onClose} busy={false} disabled={!files.length} label="Download" onPress={download} />}
    >
      <ul className="mt-3 grid">
        {FILES.map((file) => (
          <li key={file.kind}>
            <label className="flex min-h-10 cursor-pointer items-center gap-3 text-sm text-ink-900">
              <input
                type="checkbox"
                className="h-[18px] w-[18px] accent-purple-700"
                checked={files.includes(file.kind)}
                onChange={(event) => setFiles((current) => (event.target.checked ? [...current, file.kind] : current.filter((kind) => kind !== file.kind)))}
              />
              {file.label}
            </label>
          </li>
        ))}
      </ul>
    </FieldDialog>
  );
}

export function LinkDialog({ recordings, onClose, onDone }: Changing) {
  const [type, setType] = useState("");
  const [id, setId] = useState("");
  const entries = useRecordEntries(type);
  const { busy, problem, run } = useSending();
  const hidden = recordings.filter((row) => row.private).length;
  const one = recordings.length === 1;
  return (
    <FieldDialog
      open
      onClose={onClose}
      busy={busy}
      icon={<Link2 className="h-4 w-4" aria-hidden />}
      title={`Link ${whatFor(recordings)} to a record`}
      description={
        hidden
          ? `${one ? "This recording is private" : `${countNoun(hidden, "recording")} ${hidden === 1 ? "is" : "are"} private`}. Turn off Private first, then link.`
          : `Everyone who can see the record will then see ${one ? "this recording and its transcript" : "these recordings and their transcripts"}.`
      }
      footer={
        <Footer
          onClose={onClose}
          busy={busy}
          disabled={!type || !id || hidden > 0}
          label="Link"
          onPress={() => void run(async () => onDone((await linkRecordings(recordings.map((row) => row.id), type, id)).items))}
        />
      }
    >
      {hidden ? null : (
        <div className="mt-4 grid gap-4">
          <FieldBlock label="Kind of record">
            <Dropdown
              value={type}
              onChange={(next) => {
                setType(next);
                setId("");
              }}
              options={LINKABLE}
              placeholder="Choose the kind of record"
              ariaLabel="Kind of record"
            />
          </FieldBlock>
          <RecordEntryField type={type} value={id} onChange={setId} entries={entries} label="Record" />
        </div>
      )}
      <Problem>{problem}</Problem>
    </FieldDialog>
  );
}

export function ShareDialog({ recordings, onClose, onDone }: Changing) {
  const [people, setPeople] = useState<SelectOption[] | null>(null);
  const [chosen, setChosen] = useState<string[]>([]);
  const { busy, problem, run } = useSending();
  const [recording] = recordings;
  useEffect(() => {
    let cancelled = false;
    apiFetch<{ id: string; name: string; email?: string }[]>("/users/directory")
      .then((rows) => {
        if (!cancelled) setPeople(rows.map((row) => ({ value: row.id, label: row.name || row.email || "Someone" })));
      })
      .catch(() => {
        if (!cancelled) setPeople([]);
      });
    return () => {
      cancelled = true;
    };
  }, []);
  const have = new Set([recording.uploader?.id, ...recording.shares.map((share) => share.id)]);
  return (
    <FieldDialog
      open
      onClose={onClose}
      busy={busy}
      icon={<Share2 className="h-4 w-4" aria-hidden />}
      title={`Share ${whatFor(recordings)}`}
      description="They can open, play and download this recording, nothing else. They are told at once."
      footer={
        <Footer onClose={onClose} busy={busy} disabled={!chosen.length} label="Share" onPress={() => void run(async () => onDone([await shareRecording(recording.id, chosen)]))} />
      }
    >
      <div className="mt-4">
        <SearchableMultiSelect
          values={chosen}
          onChange={setChosen}
          options={(people ?? []).filter((person) => !have.has(person.value))}
          placeholder={people ? "Choose people" : "Loading…"}
          emptyLabel="Nobody else to choose"
          ariaLabel="People to share with"
          searchable
        />
      </div>
      <Problem>{problem}</Problem>
    </FieldDialog>
  );
}
