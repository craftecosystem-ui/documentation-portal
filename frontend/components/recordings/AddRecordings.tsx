"use client";

import { Loader2, Lock, LockOpen, Mic, RotateCw, Upload } from "lucide-react";
import { useCallback, useEffect, useRef, useState } from "react";

import { UnsavedFiles } from "@/components/media/UnsavedFiles";
import { rowAction } from "@/components/RowActions";
import { SpokenLanguagePicker } from "@/components/transcript/SpokenLanguagePicker";
import { Badge } from "@/components/ui/Badge";
import { ProgressBar } from "@/components/ui/ProgressBar";
import { bytes, countNoun } from "@/lib/format";
import { runPool, UPLOAD_CONCURRENCY, uploadMediaFile } from "@/lib/media";
import { StoragePutError } from "@/lib/partUploads";
import { sha256Hex } from "@/lib/questionnaire/hashFile";
import { checkRecordings } from "@/lib/recordings/api";
import { ArchiveProblem, closeArchives } from "@/lib/recordings/archive";
import { candidatesOf, fileOf, RECORDING_MAX_BYTES, type Candidate } from "@/lib/recordings/candidates";
import { NoSound, soundOf } from "@/lib/recordings/sound";
import { SPOKEN_AUTO } from "@/lib/transcript/spokenLanguage";
import { setSpokenLanguages } from "@/lib/transcript/uploadChoice";
import { useUploads } from "@/lib/uploads";

import { Problem, TICK } from "./RecordingChips";

const ACCEPT = "audio/*,video/*,.m4a,.opus,.amr,.zip,.7z,.rar,.tar,.tar.gz,.tgz";
const SECTION = "recordings";

const cutOff = (error: unknown) => error instanceof TypeError || (error instanceof StoragePutError && error.failure === "network");

function messageOf(error: unknown, otherwise: string): string {
  if (cutOff(error)) return navigator.onLine ? "The connection was lost. Try again." : "Waiting for the connection.";
  return error instanceof Error && error.message ? error.message : otherwise;
}

function stepLine(row: Candidate, sending: boolean): string {
  if (row.refused) return row.refused;
  if (sending && row.ticked && (row.step === "listed" || row.step === "checking")) return "Waiting to upload";
  if (row.here && row.step === "listed") return `Already here as “${row.here.title}”${row.here.uploader ? `, from ${row.here.uploader.name}` : ""}`;
  if (row.step === "failed") return row.error ?? "This file wasn't saved.";
  if (row.step === "saved") return row.size > RECORDING_MAX_BYTES ? "Saved, but only its sound. Keep the video." : "Saved";
  if (row.step === "sending") return `Uploading, ${Math.round(row.fraction * 100)}%`;
  if (row.step === "checking") return "Checking whether it is here already";
  return row.note ?? bytes(row.size);
}

export function AddRecordings({ onSaved, selecting }: { onSaved: () => void; selecting: boolean }) {
  const { reportSection } = useUploads();
  const [rows, setRows] = useState<Candidate[]>([]);
  const [consent, setConsent] = useState(true);
  const [language, setLanguage] = useState(SPOKEN_AUTO);
  const [opening, setOpening] = useState(false);
  const [sending, setSending] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const [dragging, setDragging] = useState(false);
  const inputRef = useRef<HTMLInputElement | null>(null);
  const latest = useRef(rows);
  const stop = useRef(new AbortController());
  const checks = useRef(Promise.resolve());
  const begun = useRef({ at: 0, bytes: 0 });

  const patch = useCallback((key: string, change: Partial<Candidate>) => {
    latest.current = latest.current.map((row) => (row.key === key ? { ...row, ...change } : row));
    setRows(latest.current);
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    stop.current = controller;
    return () => controller.abort();
  }, []);

  const open = rows.filter((row) => row.ticked && !row.refused && row.step !== "saved");

  const check = useCallback(
    async (row: Candidate) => {
      if (stop.current.signal.aborted) return;
      try {
        const large = row.size > RECORDING_MAX_BYTES;
        const sha256 = large ? null : await sha256Hex(await fileOf(row));
        const twin = sha256 ? latest.current.find((other) => other.key !== row.key && other.sha256 === sha256) : undefined;
        const here = sha256 ? ((await checkRecordings([sha256])).items[sha256] ?? null) : null;
        const now = latest.current.find((other) => other.key === row.key);
        if (now?.step !== "checking") return;
        patch(row.key, { sha256, here, step: "listed", note: twin ? `The same file as ${twin.name}` : row.note, ticked: now.ticked && !here && !twin });
      } catch (error) {
        patch(row.key, error instanceof ArchiveProblem ? { refused: error.message, ticked: false, step: "listed" } : { step: "listed" });
      }
    },
    [patch]
  );

  async function add(files: File[]) {
    if (!files.length) return;
    setProblem(null);
    setOpening(true);
    try {
      const refused: string[] = [];
      const found = await candidatesOf(files, (name, error) => refused.push(`${name}: ${messageOf(error, "This file couldn't be opened.")}`));
      setProblem(refused.join("\n") || null);
      const kept = latest.current.filter((row) => row.step !== "saved");
      const spoken = kept.length ? language : SPOKEN_AUTO;
      setLanguage(spoken);
      const added = found.map((row) => ({ ...row, language: spoken }));
      latest.current = [...kept, ...added];
      setRows(latest.current);
      checks.current = checks.current.then(async () => {
        for (const row of added) if (!row.refused) await check(row);
      });
    } finally {
      setOpening(false);
    }
  }

  async function sendOne(row: Candidate) {
    if (stop.current.signal.aborted) return;
    patch(row.key, { step: "sending", fraction: 0, error: null });
    try {
      let file = await fileOf(row);
      const large = file.size > RECORDING_MAX_BYTES;
      if (large) {
        file = await soundOf(file, (fraction) => patch(row.key, { fraction: fraction / 2 })).catch((error: unknown) => {
          if (error instanceof NoSound) throw error;
          throw new Error("This browser can't take the sound out of this video. Take it out with another program and add the sound.");
        });
        if (file.size > RECORDING_MAX_BYTES) throw new Error("Its sound alone is larger than 1 GB. Split the video into shorter parts.");
      }
      const checksum = (!large && row.sha256) || (await sha256Hex(file));
      if (!row.sha256) {
        patch(row.key, { sha256: checksum });
        const twin = latest.current.find((other) => other.key !== row.key && other.sha256 === checksum && (other.step === "sending" || other.step === "saved"));
        const here = twin ? null : ((await checkRecordings([checksum])).items[checksum] ?? null);
        if (twin || here) {
          patch(row.key, { here, ticked: false, step: "listed", note: twin ? `The same file as ${twin.name}` : row.note });
          return;
        }
      }
      setSpokenLanguages([file], row.language);
      await uploadMediaFile({
        file,
        alwaysTranscribe: true,
        recording: { checksum, private: row.private },
        signal: stop.current.signal,
        onProgress: (loaded, total) => patch(row.key, { fraction: large ? 0.5 + loaded / total / 2 : loaded / total })
      });
      patch(row.key, { step: "saved", fraction: 1 });
      onSaved();
    } catch (error) {
      if (!stop.current.signal.aborted) patch(row.key, { sha256: row.sha256, step: "failed", error: messageOf(error, "This file wasn't saved. Try again.") });
    }
  }

  async function start(chosen: Candidate[]) {
    if (sending || !consent || !chosen.length) return;
    begun.current = { at: Date.now(), bytes: latest.current.reduce((sum, row) => sum + (row.step === "saved" ? row.size : 0), 0) };
    setSending(true);
    setProblem(null);
    try {
      await runPool(chosen, UPLOAD_CONCURRENCY, async (row) => {
        const now = latest.current.find((other) => other.key === row.key);
        if (now?.ticked) await sendOne(now);
      });
    } finally {
      setSending(false);
    }
  }

  const again = useRef(() => undefined as void);
  useEffect(() => {
    again.current = () => void start(latest.current.filter((row) => row.step === "failed" && row.ticked));
  });
  useEffect(() => {
    const online = () => again.current();
    window.addEventListener("online", online);
    return () => window.removeEventListener("online", online);
  }, []);

  const totals = {
    size: open.reduce((sum, row) => sum + row.size, 0),
    saved: rows.filter((row) => row.step === "saved").length,
    failed: rows.filter((row) => row.step === "failed").length
  };

  useEffect(() => {
    if (!sending) {
      reportSection(SECTION, "Recordings", null);
      return;
    }
    const all = rows.filter((row) => row.ticked && !row.refused);
    const totalBytes = all.reduce((sum, row) => sum + row.size, 0) || 1;
    const uploadedBytes = Math.round(all.reduce((sum, row) => sum + row.size * (row.step === "saved" ? 1 : row.step === "sending" ? row.fraction : 0), 0));
    const moved = uploadedBytes - begun.current.bytes;
    reportSection(SECTION, "Recordings", {
      fileIndex: Math.min(all.filter((row) => row.step === "saved").length, Math.max(0, all.length - 1)),
      fileCount: all.length,
      uploadedBytes,
      totalBytes,
      fraction: uploadedBytes / totalBytes,
      etaSeconds: moved > 0 ? Math.round((((Date.now() - begun.current.at) / 1000) * (totalBytes - uploadedBytes)) / moved) : null,
      currentFileName: all.find((row) => row.step === "sending")?.name ?? ""
    });
  }, [reportSection, rows, sending]);
  useEffect(() => () => reportSection(SECTION, "Recordings", null), [reportSection]);

  const tickable = rows.filter((row) => !row.refused && !row.here && (row.step === "listed" || row.step === "checking" || row.step === "failed"));
  const shown = sending ? rows : rows.filter((row) => row.step !== "saved");
  const unfinished = opening || shown.length > 0;
  useEffect(() => {
    if (!unfinished) closeArchives();
  }, [unfinished]);
  useEffect(() => closeArchives, []);
  const left = shown.filter((row) => !row.ticked).length;
  const allTicked = tickable.length > 0 && tickable.every((row) => row.ticked);
  const sent = rows.filter((row) => row.ticked && !row.refused).length;
  const allPrivate = open.length > 0 && open.every((row) => row.private);

  return (
    <section
      className={`panel mb-5 grid gap-4 p-4 ${dragging ? "border-purple-500 bg-purple-50 dark:bg-purple-950/40" : ""}`}
      aria-label="Add recordings"
      onDragOver={(event) => {
        event.preventDefault();
        setDragging(true);
      }}
      onDragLeave={() => setDragging(false)}
      onDrop={(event) => {
        event.preventDefault();
        setDragging(false);
        void add([...event.dataTransfer.files]);
      }}
    >
      <UnsavedFiles place="recordings" names={open.map((row) => row.name)} sending={sending} />

      <div className="flex flex-wrap items-center gap-3">
        <button type="button" className={shown.length ? "field-button-secondary" : "field-button"} disabled={opening} onClick={() => inputRef.current?.click()}>
          {opening ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden /> : <Upload className="h-4 w-4" aria-hidden />}
          {opening ? "Opening…" : shown.length ? "Add more" : "Choose files or an archive"}
        </button>
        <p className="text-sm text-ink-500">Sound or video, one file or many. ZIP, 7Z, RAR and TAR are opened here.</p>
        <input
          ref={inputRef}
          type="file"
          multiple
          accept={ACCEPT}
          className="hidden"
          data-testid="recordings-input"
          onChange={(event) => {
            const files = [...(event.target.files ?? [])];
            event.target.value = "";
            void add(files);
          }}
        />
      </div>

      <Problem>{problem}</Problem>

      {totals.saved && !sending ? (
        <p role="status" className="rounded-md border border-success-600/30 bg-success-100 px-3 py-2 text-sm text-success-600 dark:text-green-300">
          {countNoun(totals.saved, "recording")} saved. The transcripts appear below as they are ready.
        </p>
      ) : null}

      {shown.length ? (
        <>
          {sending ? (
            <p role="status" className="text-sm font-medium text-ink-900">
              {totals.saved.toLocaleString("en-IN")} of {sent.toLocaleString("en-IN")} saved
            </p>
          ) : null}
          {sending || !tickable.length ? null : <div className="flex flex-wrap items-end justify-between gap-3">
            <label className="flex min-h-10 items-center gap-3 text-sm font-medium text-ink-900">
              <input
                type="checkbox"
                className={TICK}
                checked={allTicked}
                onChange={(event) => {
                  const keys = new Set(tickable.map((row) => row.key));
                  latest.current = latest.current.map((row) => (keys.has(row.key) ? { ...row, ticked: event.target.checked } : row));
                  setRows(latest.current);
                }}
              />
              {tickable.length === 1 ? "" : "All "}{countNoun(tickable.length, "recording")}
            </label>
            <label className="flex min-h-10 items-center gap-3 text-sm text-ink-900 sm:ml-auto">
              <input
                type="checkbox"
                className={TICK}
                checked={allPrivate}
                disabled={!open.length}
                onChange={(event) => {
                  const keys = new Set(open.map((row) => row.key));
                  latest.current = latest.current.map((row) => (keys.has(row.key) ? { ...row, private: event.target.checked } : row));
                  setRows(latest.current);
                }}
              />
              All ticked are private
            </label>
            <SpokenLanguagePicker
              className="w-full sm:w-72"
              label="Language of all ticked"
              value={language}
              onChange={(value) => {
                setLanguage(value);
                latest.current = latest.current.map((row) => (row.ticked && row.step !== "saved" ? { ...row, language: value } : row));
                setRows(latest.current);
              }}
            />
          </div>}

          <ul className="overflow-hidden rounded-lg border border-line-200" aria-label="Files to transcribe" data-testid="recordings-candidates">
            {shown.map((row) => {
              const bad = row.step === "failed";
              const free = !row.refused && row.step !== "sending" && row.step !== "saved";
              return (
                <li key={row.key} className="grid grid-cols-[18px_minmax(0,1fr)] items-center gap-3.5 border-b border-line-200 px-4 py-3 last:border-b-0 sm:grid-cols-[18px_minmax(0,1fr)_23rem]" data-step={row.step}>
                  <label className="contents">
                    <input type="checkbox" className={TICK} aria-label={row.name} checked={row.ticked} disabled={!free || sending} onChange={(event) => patch(row.key, { ticked: event.target.checked })} />
                    <div className="min-w-0">
                      <p className={`truncate text-sm font-semibold ${row.refused ? "text-ink-500" : "text-ink-900"}`} title={row.name}>
                        {row.name}
                      </p>
                      {row.private && !free ? <Badge tone="attention">Private</Badge> : null}
                      <p className={`text-xs ${bad ? "text-red-700 dark:text-red-300" : row.step === "saved" ? "text-success-600 dark:text-green-300" : "text-ink-500"}`}>{stepLine(row, sending)}</p>
                      {row.step === "sending" ? <ProgressBar percent={Math.round(row.fraction * 100)} className="mt-1.5 max-w-60" fillClassName="transition-all" /> : null}
                    </div>
                  </label>
                  {free && (!row.here || row.ticked) ? (
                    <div className="col-start-2 flex flex-wrap items-center justify-end gap-2 sm:col-start-3">
                      {bad && !sending ? (
                        <button type="button" className={rowAction("neutral", "min-h-10")} disabled={!consent || !row.ticked} onClick={() => void start([row])}>
                          <RotateCw className="h-3.5 w-3.5" aria-hidden />
                          Try again
                        </button>
                      ) : null}
                      <button
                        type="button"
                        className={rowAction(row.private ? "edit" : "neutral", `min-h-10 ${row.private ? "bg-purple-50 dark:bg-purple-950/40" : ""}`)}
                        aria-label={`${row.private ? "Private" : "Make private"}: ${row.name}`}
                        title={row.private ? "Private. Press to let everyone with this page see it." : "Press to make it private."}
                        disabled={sending}
                        onClick={() => patch(row.key, { private: !row.private })}
                      >
                        {row.private ? <Lock className="h-3.5 w-3.5" aria-hidden /> : <LockOpen className="h-3.5 w-3.5" aria-hidden />}
                        {row.private ? "Private" : "Make private"}
                      </button>
                      <SpokenLanguagePicker className="grow basis-full sm:basis-40 [&>label]:sr-only" label={`Language of ${row.name}`} value={row.language} disabled={sending} onChange={(value) => patch(row.key, { language: value })} />
                    </div>
                  ) : null}
                </li>
              );
            })}
          </ul>

          {left && !sending ? (
            <button
              type="button"
              className={rowAction("neutral", "min-h-10 justify-self-start")}
              onClick={() => {
                latest.current = latest.current.filter((row) => row.ticked);
                setRows(latest.current);
              }}
            >
              Take the {left.toLocaleString("en-IN")} unticked off the list
            </button>
          ) : null}

          {sending || selecting || !(tickable.length || open.length) ? null : (
            <div className="sticky bottom-[calc(var(--bottom-nav-h,0px)+0.75rem)] z-20 flex flex-wrap items-center gap-3 rounded-lg border border-line-200 bg-card p-3 shadow-lg">
              <label className="flex min-w-0 flex-1 basis-72 items-start gap-3 text-sm text-ink-700">
                <input type="checkbox" className={`${TICK} mt-0.5 shrink-0`} checked={consent} onChange={(event) => setConsent(event.target.checked)} />
                The people in these recordings agreed to be recorded and transcribed.
              </label>
              <span className="text-sm text-ink-500">
                {totals.failed ? `${countNoun(totals.failed, "file")} not saved · ` : ""}
                {open.length.toLocaleString("en-IN")} ticked · {bytes(totals.size)}
              </span>
              <button type="button" className="field-button max-sm:w-full" disabled={!open.length || !consent} onClick={() => void start(open)}>
                <Mic className="h-4 w-4" aria-hidden />
                Transcribe {open.length.toLocaleString("en-IN")}
              </button>
            </div>
          )}
        </>
      ) : null}

    </section>
  );
}
