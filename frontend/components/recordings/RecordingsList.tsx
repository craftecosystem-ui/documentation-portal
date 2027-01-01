"use client";

import Link from "next/link";
import { useCallback, useEffect, useMemo, useState } from "react";

import { ROW_BUTTON, ROW_RETRY, Snippet, transcriptLine, TranscriptRow } from "@/components/dataExplorer/TranscriptsTab";
import { SelectionBar } from "@/components/dataExplorer/SelectionBar";
import { deleteConfirm, useConfirm } from "@/components/dialogs/ConfirmDialog";
import { EmptyState } from "@/components/EmptyState";
import { useListMemory } from "@/components/hooks/useListMemory";
import { Pagination } from "@/components/Pagination";
import { SearchInput } from "@/components/SearchInput";
import { Badge } from "@/components/ui/Badge";
import { Dropdown } from "@/components/ui/Dropdown";
import { Skeleton } from "@/components/ui/Skeleton";
import { SegmentedChoice } from "@/components/ui/SegmentedChoice";
import { rowState, speakersLine } from "@/lib/dataExplorer/preview";
import type { SelectedItem } from "@/lib/dataExplorer/selection";
import { countNoun, formatDateTime } from "@/lib/format";
import { eraseRecording, listRecordings, RECORDINGS_PATH, restoreRecording, retryRecordings, type Recording, type Shown } from "@/lib/recordings/api";
import { retryTranscript } from "@/lib/transcript/api";
import type { PageResult } from "@/lib/types";

import { DownloadDialog, LinkDialog, ShareDialog } from "./RecordingDialogs";
import { RecordingChips, TICK } from "./RecordingChips";

const TABS: { value: Shown; label: string }[] = [
  { value: "mine", label: "My uploads" },
  { value: "all", label: "All uploads" },
  { value: "bin", label: "Bin" }
];
const STATES = [
  { value: "", label: "Any status" },
  { value: "ready", label: "Ready" },
  { value: "waiting", label: "Waiting" },
  { value: "failed", label: "Failed" },
  { value: "silent", label: "No speech" }
];
const EMPTY: Record<Shown, [string, string]> = {
  mine: ["No recordings yet", "Choose files above. Each one is saved and transcribed by itself."],
  all: ["No recordings yet", "What anyone uploads here appears in this list, except private recordings."],
  shared: ["Nothing shared with you", "Recordings people share with you appear here."],
  bin: ["The bin is empty", "Deleted recordings stay here for 30 days."]
};
const POLL_MS = 15_000;
const PICK_MAX = 50;
const BAR_BUTTON = "min-h-10 rounded-full border border-white/25 px-3.5 text-[13px] hover:bg-white/10 max-sm:min-h-12 max-sm:flex-1 max-sm:rounded-md pointer-coarse:min-h-11";

let wentBackTo: string | null = null;
if (typeof window !== "undefined") window.addEventListener("popstate", () => (wentBackTo = window.location.pathname));

export function RecordingsList({ shared = false, fresh = 0, onSelecting }: { shared?: boolean; fresh?: number; onSelecting?: (selecting: boolean) => void }) {
  const [show, setShow] = useState<Shown>(shared ? "shared" : "mine");
  const [typed, setTyped] = useState("");
  const [q, setQ] = useState("");
  const [state, setState] = useState("");
  const [page, setPage] = useState(1);
  const [data, setData] = useState<PageResult<Recording> | null>(null);
  const [problem, setProblem] = useState<{ text: string; loading: boolean } | null>(null);
  const [seen, setSeen] = useState(!shared);
  const [reload, setReload] = useState(0);
  const [picked, setPicked] = useState<ReadonlyMap<string, Recording>>(new Map());
  const confirm = useConfirm();
  const [dialog, setDialog] = useState<"download" | "link" | "share" | null>(null);

  const memory = useListMemory("transcribe-recordings", { query: typed, applied: q, page, filters: { show: show === "mine" ? "" : show, state } }, !shared && data !== null);
  const [placed, setPlaced] = useState(shared);
  useEffect(() => {
    if (shared) return;
    const returned = window.location.search || wentBackTo === window.location.pathname;
    wentBackTo = null;
    if (!returned) memory.startAfresh();
    const before = returned ? memory.recall() : null;
    if (before) {
      setShow(TABS.find((tab) => tab.value === before.filters?.show)?.value ?? "mine");
      setState(STATES.find((entry) => entry.value === before.filters?.state)?.value ?? "");
      setTyped(before.applied ?? "");
      setQ(before.applied ?? "");
      setPage(before.page ?? 1);
    }
    setPlaced(true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (typed.trim() === q) return;
    const timer = window.setTimeout(() => {
      setQ(typed.trim());
      setPage(1);
    }, 300);
    return () => window.clearTimeout(timer);
  }, [typed, q]);

  useEffect(() => {
    if (!placed) return;
    let cancelled = false;
    listRecordings({ show, q, state, page })
      .then((found) => {
        if (cancelled) return;
        setData(found);
        if (found.items.length) setSeen(true);
        setProblem(null);
      })
      .catch((error: unknown) => {
        if (cancelled) return;
        setSeen(true);
        setProblem({ text: error instanceof Error && error.message ? error.message : "The recordings didn't load.", loading: true });
      });
    return () => {
      cancelled = true;
    };
  }, [placed, show, q, state, page, reload, fresh]);

  const rows = useMemo(
    () => (data?.items ?? []).map((recording) => ({ recording, mediaId: recording.id, mediaType: recording.mediaType, summary: recording.transcript, state: show === "bin" ? null : rowState(recording.transcript?.status ?? null, false) })),
    [data, show]
  );
  const moving = show !== "bin" && rows.some((row) => row.state === "working" || row.state === "waiting");
  useEffect(() => {
    if (!moving) return;
    const timer = window.setInterval(() => setReload((count) => count + 1), POLL_MS);
    return () => window.clearInterval(timer);
  }, [moving]);

  const act = useCallback(async (work: () => Promise<unknown>) => {
    setProblem(null);
    try {
      await work();
      setReload((count) => count + 1);
    } catch (error) {
      setProblem({ text: error instanceof Error && error.message ? error.message : "That didn't work. Try again.", loading: false });
    }
  }, []);

  async function erase(recording: Recording) {
    if (await confirm(deleteConfirm("Delete this recording for good?", `“${recording.title}” and its transcript are deleted now and can't be brought back.`))) await act(() => eraseRecording(recording.id));
  }

  const chosen = [...picked.values()];
  const selection = new Map<string, SelectedItem>(chosen.map((row) => [row.id, { key: row.id, kind: "file", name: row.title, path: "", mediaId: row.id, entry: null }]));
  const tick = (row: Recording, on: boolean) =>
    setPicked((current) => {
      const next = new Map(current);
      if (on) next.set(row.id, row);
      else next.delete(row.id);
      return next;
    });
  const filtered = Boolean(q || state);
  const again = (show === "mine" || show === "all") && rows.some((row) => row.state === "failed" && row.recording.mayChange) ? show : null;
  const selecting = chosen.length > 0;
  useEffect(() => onSelecting?.(selecting), [onSelecting, selecting]);
  if (!seen) return null;

  return (
    <>
      <section className={`panel overflow-hidden ${shared ? "mb-5" : ""}`} aria-label={shared ? "Recordings shared with you" : "Recordings"} data-testid="recordings-list">
        <div className="grid gap-3 border-b border-line-200 p-4">
          {shared ? (
            <h2 className="font-display font-bold text-lg text-ink">Recordings shared with you</h2>
          ) : (
            <SegmentedChoice
              label="Which recordings"
              value={show}
              options={TABS}
              onChange={(next) => {
                setShow(next as Shown);
                setPage(1);
                setData(null);
                setPicked(new Map());
              }}
            />
          )}
          <div className={`grid gap-3 ${again ? "sm:grid-cols-[minmax(0,1fr)_12rem_auto]" : "sm:grid-cols-[minmax(0,1fr)_12rem]"}`}>
            <SearchInput value={typed} onChange={setTyped} placeholder={show === "all" ? "Search by name, uploader or what was said" : "Search by name or what was said"} />
            <Dropdown
              value={state}
              onChange={(next) => {
                setState(next);
                setPage(1);
              }}
              options={STATES}
              ariaLabel="Status"
            />
            {again ? (
              <button type="button" className={ROW_RETRY} onClick={() => void act(() => retryRecordings(again))}>
                Try all failed again
              </button>
            ) : null}
          </div>
        </div>
        {problem ? (
          <p role="alert" className="mx-4 mt-4 flex flex-wrap items-center gap-2 rounded-md bg-error-100 px-4 py-2 text-sm text-red-900">
            <span className="flex-1">{problem.text}</span>
            {problem.loading ? (
              <button type="button" className={ROW_BUTTON} onClick={() => setReload((count) => count + 1)}>
                Try now
              </button>
            ) : null}
          </p>
        ) : null}
        {picked.size >= PICK_MAX ? (
          <p role="status" className="px-4 pt-4 text-sm text-ink-500">
            {PICK_MAX} recordings are selected, the most at one time.
          </p>
        ) : null}
        {data && !rows.length ? (
          <div className="p-4">
            <EmptyState title={filtered ? "Nothing matches" : EMPTY[show][0]} body={filtered ? "Try other words or another status." : EMPTY[show][1]} />
          </div>
        ) : (
          <ul aria-busy={!data || undefined}>
            {data || problem
              ? null
              : [0, 1, 2].map((row) => (
                  <li key={row} className="border-b border-line-200 px-[18px] py-3.5 last:border-b-0">
                    <Skeleton className="h-11 w-full" />
                  </li>
                ))}
            {rows.map((row) => {
              const { recording } = row;
              return (
                <TranscriptRow
                  key={row.mediaId}
                  row={row}
                  title={<span className="whitespace-normal [overflow-wrap:anywhere]">{recording.title}</span>}
                  tick={
                    show === "bin" ? null : (
                      <label className="-m-[13px] grid h-11 w-11 place-items-center">
                        <input
                          type="checkbox"
                          className={TICK}
                          aria-label={`Select ${recording.title}`}
                          checked={picked.has(recording.id)}
                          disabled={picked.size >= PICK_MAX && !picked.has(recording.id)}
                          onChange={(event) => tick(recording, event.target.checked)}
                        />
                      </label>
                    )
                  }
                  line={
                    <span className="block whitespace-normal [overflow-wrap:anywhere]">
                      {recording.foundIn ? (
                        <span className="block">
                          <Snippet text={recording.foundIn.text} needle={q} />
                          {recording.foundIn.english ? <span className="block">{recording.foundIn.english}</span> : null}
                        </span>
                      ) : null}
                      {recording.named ? <span className="block truncate">{recording.originalFilename}</span> : null}
                      <span className="block">
                        {[show === "mine" ? null : recording.uploader?.name, formatDateTime(recording.removedAt ?? recording.createdAt), recording.daysLeft !== null ? `${countNoun(recording.daysLeft, "day")} left` : row.state === "ready" ? speakersLine(row.summary?.speakerCount ?? 0) : null].filter(Boolean).join(" · ")}
                      </span>
                      {row.state && row.state !== "ready" ? <span className="block">{transcriptLine(row)}</span> : null}
                      <span className="mt-1 flex flex-wrap gap-1.5 empty:hidden">
                        {recording.language ? <Badge>{recording.language.detected ? `${recording.language.label}, detected` : recording.language.label}</Badge> : null}
                        <RecordingChips recording={recording} />
                      </span>
                    </span>
                  }
                >
                  {show === "bin" ? (
                    <>
                      <button type="button" className={ROW_BUTTON} onClick={() => void act(() => restoreRecording(recording.id))}>
                        Put back
                      </button>
                      <button type="button" className={ROW_BUTTON} onClick={() => void erase(recording)}>
                        Delete for good
                      </button>
                    </>
                  ) : (
                    <>
                      {row.state === "failed" && recording.mayChange ? (
                        <button type="button" className={ROW_RETRY} onClick={() => void act(() => retryTranscript(recording.id))}>
                          Try again
                        </button>
                      ) : null}
                      <Link className={`${ROW_BUTTON} inline-flex items-center`} href={`${RECORDINGS_PATH}/${recording.id}`}>
                        Open
                      </Link>
                    </>
                  )}
                </TranscriptRow>
              );
            })}
          </ul>
        )}
        {data ? <Pagination page={data.page} pages={data.pages} total={data.total} noun="recording" onPage={setPage} /> : null}
      </section>
      {chosen.length ? <div className="h-24 sm:hidden" aria-hidden /> : null}
      <SelectionBar hint="tap boxes" selection={selection} sized={null} onClear={() => setPicked(new Map())} onDownload={() => setDialog("download")}>
        {!shared && chosen.every((row) => row.mayChange || !row.private) ? (
          <button type="button" className={BAR_BUTTON} onClick={() => setDialog("share")}>
            Share
          </button>
        ) : null}
        {chosen.every((row) => row.mayChange && !row.link) ? (
          <button type="button" className={BAR_BUTTON} onClick={() => setDialog("link")}>
            Link
          </button>
        ) : null}
      </SelectionBar>
      {dialog === "download" ? <DownloadDialog recordings={chosen} onClose={() => setDialog(null)} /> : null}
      {dialog === "link" || dialog === "share"
        ? [dialog === "link" ? LinkDialog : ShareDialog].map((Dialog) => (
            <Dialog
              key={dialog}
              recordings={chosen}
              onClose={() => setDialog(null)}
              onDone={() => {
                setDialog(null);
                setPicked(new Map());
                setReload((count) => count + 1);
              }}
            />
          ))
        : null}
    </>
  );
}
