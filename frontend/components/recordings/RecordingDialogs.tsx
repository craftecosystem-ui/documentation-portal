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
import { fetchTranscriptFile, saveBlob, TRANSCRIPT_ROUTES } from "@/lib/transcript/api";
import type { DownloadFormat } from "@/lib/transcript/contract";

import { Problem, TICK } from "./RecordingChips";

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

const footer = ({ onClose, busy, disabled, label, onPress }: { onClose: () => void; busy: boolean; disabled: boolean; label: string; onPress: () => void }) => (
  <>
    <button type="button" className="field-button-secondary" disabled={busy} onClick={onClose}>
      Cancel
    </button>
    <button type="button" className="field-button" disabled={busy || disabled} onClick={onPress}>
      {busy ? "Working…" : label}
    </button>
  </>
);

const whatFor = (recordings: Recording[]) => (recordings.length === 1 ? "this recording" : countNoun(recordings.length, "recording"));

const ROW = "flex min-h-10 w-full items-center gap-3 text-left text-sm text-ink-900";

export function DownloadDialog({ recordings, onClose }: DialogProps) {
  const written = recordings.some((row) => row.transcript?.status === "READY" || (recordings.length > 1 && row.transcript?.status === "TRANSLATING"));
  const [files, setFiles] = useState<string[]>([written ? "docx" : "audio"]);
  const { busy, problem, run } = useSending();
  const one = recordings.length === 1 ? recordings[0] : null;
  const choices = written ? FILES : FILES.slice(0, 1);
  const download = () => {
    saveUrlToDevice(zipUrl(recordings.map((row) => row.id), files), "");
    onClose();
  };
  const downloadOne = (id: string, kind: string) =>
    run(async () => {
      if (kind === "audio") saveUrlToDevice(fileUrl(id), "");
      else {
        const format = kind as DownloadFormat;
        const file = await fetchTranscriptFile(TRANSCRIPT_ROUTES.download(id, format, "both"), `transcript.${format}`);
        saveBlob(file.blob, file.fileName);
      }
      onClose();
    });
  return (
    <FieldDialog
      open
      onClose={onClose}
      busy={busy}
      icon={<Download className="h-4 w-4" aria-hidden />}
      title={`Download ${whatFor(recordings)}`}
      description={one ? undefined : "Everything ticked comes as one ZIP. A recording without a transcript comes without one."}
      footer={one ? undefined : footer({ onClose, busy: false, disabled: !files.length, label: "Download", onPress: download })}
    >
      <ul className="mt-3 grid">
        {choices.map((file) => (
          <li key={file.kind}>
            {one ? (
              <button type="button" className={`${ROW} rounded-md px-2 hover:bg-surface-50`} disabled={busy} onClick={() => void downloadOne(one.id, file.kind)}>
                <Download className="h-4 w-4 text-ink-500" aria-hidden />
                {file.label}
              </button>
            ) : (
              <label className={`${ROW} cursor-pointer`}>
                <input
                  type="checkbox"
                  className={TICK}
                  checked={files.includes(file.kind)}
                  onChange={(event) => setFiles((current) => (event.target.checked ? [...current, file.kind] : current.filter((kind) => kind !== file.kind)))}
                />
                {file.label}
              </label>
            )}
          </li>
        ))}
      </ul>
      <div className="mt-3 empty:hidden">
        <Problem>{problem}</Problem>
      </div>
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
        footer({
          onClose,
          busy,
          disabled: !type || !id || hidden > 0,
          label: "Link",
          onPress: () => void run(async () => onDone((await linkRecordings(recordings.map((row) => row.id), type, id)).items))
        })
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
      <div className="mt-3 empty:hidden">
        <Problem>{problem}</Problem>
      </div>
    </FieldDialog>
  );
}

export function ShareDialog({ recordings, onClose, onDone }: Changing) {
  const [people, setPeople] = useState<SelectOption[] | null>(null);
  const [chosen, setChosen] = useState<string[]>([]);
  const [unread, setUnread] = useState(false);
  const { busy, problem, run } = useSending();
  useEffect(() => {
    let cancelled = false;
    apiFetch<{ id: string; name: string; email?: string }[]>("/users/directory")
      .then((rows) => {
        if (!cancelled) setPeople(rows.map((row) => ({ value: row.id, label: row.name || row.email || "Someone" })));
      })
      .catch(() => {
        if (!cancelled) setUnread(true);
      });
    return () => {
      cancelled = true;
    };
  }, []);
  const have = (id: string) => recordings.every((row) => row.uploader?.id === id || row.shares.some((share) => share.id === id));
  return (
    <FieldDialog
      open
      onClose={onClose}
      busy={busy}
      icon={<Share2 className="h-4 w-4" aria-hidden />}
      title={`Share ${whatFor(recordings)}`}
      description={`They can open, play and download ${recordings.length === 1 ? "this recording" : "these recordings"}, nothing else. They are told at once.`}
      footer={
        footer({
          onClose,
          busy,
          disabled: !chosen.length,
          label: "Share",
          onPress: () => void run(async () => onDone(await Promise.all(recordings.map((row) => shareRecording(row.id, chosen)))))
        })
      }
    >
      <div className="mt-4">
        <SearchableMultiSelect
          values={chosen}
          onChange={setChosen}
          options={(people ?? []).filter((person) => !have(person.value))}
          placeholder={people ? "Choose people" : unread ? "The list of people didn't load." : "Loading…"}
          emptyLabel={unread ? "The list of people didn't load. Close this and try again." : "Nobody else to choose"}
          ariaLabel="People to share with"
          searchable
        />
      </div>
      <div className="mt-3 empty:hidden">
        <Problem>{problem}</Problem>
      </div>
    </FieldDialog>
  );
}
