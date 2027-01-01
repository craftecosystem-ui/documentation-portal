"use client";

import { Download, Link2, Link2Off, Pencil, Share2, Trash2, X } from "lucide-react";
import { useParams, useRouter } from "next/navigation";
import { useEffect, useState } from "react";

import { useAuth } from "@/components/AuthProvider";
import { deleteConfirm, useConfirm } from "@/components/dialogs/ConfirmDialog";
import { FieldDialog } from "@/components/dialogs/FieldDialog";
import { PageHeader } from "@/components/PageHeader";
import { DownloadDialog, LinkDialog, ShareDialog } from "@/components/recordings/RecordingDialogs";
import { Problem, RecordingChips } from "@/components/recordings/RecordingChips";
import { rowAction } from "@/components/RowActions";
import { LINK_TYPE_LABEL } from "@/components/forms/RecordEntryField";
import { TranscriptViewer } from "@/components/transcript/TranscriptViewer";
import { Skeleton } from "@/components/ui/Skeleton";
import { Toggle } from "@/components/ui/Toggle";
import { bytes, formatDateTime } from "@/lib/format";
import { isAdmin } from "@/lib/permissions";
import {
  changeRecording,
  deleteRecording,
  downloadHistory,
  fetchRecording,
  RECORDINGS_PATH,
  unlinkRecording,
  unshareRecording,
  type DownloadNote,
  type Recording
} from "@/lib/recordings/api";

const HEADING = "font-display font-bold text-lg text-ink";

export default function RecordingPage() {
  const { id } = useParams<{ id: string }>();
  const router = useRouter();
  const confirm = useConfirm();
  const { user } = useAuth();
  const [recording, setRecording] = useState<Recording | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  const [dialog, setDialog] = useState<"download" | "link" | "share" | "name" | null>(null);
  const [name, setName] = useState("");
  const [history, setHistory] = useState<DownloadNote[] | null>(null);
  const admin = isAdmin(user);
  const right = Boolean(user?.mayTranscribeRecordings);

  useEffect(() => {
    let cancelled = false;
    fetchRecording(id)
      .then((found) => {
        if (!cancelled) setRecording(found);
      })
      .catch((error: unknown) => {
        if (!cancelled) setProblem(error instanceof Error && error.message ? error.message : "This recording didn't load.");
      });
    return () => {
      cancelled = true;
    };
  }, [id]);

  useEffect(() => {
    if (!admin) return;
    let cancelled = false;
    downloadHistory(id)
      .then((found) => {
        if (!cancelled) setHistory(found.items);
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [id, admin]);

  async function act(work: () => Promise<Recording | void>) {
    setProblem(null);
    try {
      const changed = await work();
      if (changed) setRecording(changed);
    } catch (error) {
      setProblem(error instanceof Error && error.message ? error.message : "That didn't work. Try again.");
    }
  }

  function saveName() {
    setDialog(null);
    void act(() => changeRecording(id, { title: name.trim() }));
  }

  async function togglePrivate(on: boolean) {
    if (!recording) return;
    if (on) {
      const keep = recording.shares.filter((share) => share.sharedBy?.id === recording.uploader?.id).map((share) => share.name);
      const lose = recording.shares.filter((share) => share.sharedBy?.id !== recording.uploader?.id).map((share) => share.name);
      const ok = await confirm({
        title: "Make this recording private?",
        body: `Only ${[recording.uploader?.name ?? "its uploader", ...keep].join(", ")} and the administrators will see it.`,
        note: lose.length ? `${lose.join(", ")} will no longer see it: someone else shared it with them.` : undefined,
        confirmLabel: "Make private"
      });
      if (!ok) return;
    }
    await act(() => changeRecording(id, { private: on }));
  }

  async function remove() {
    if (!recording) return;
    const where = recording.link ? ` It is linked to ${(LINK_TYPE_LABEL.get(recording.link.type) ?? "the record").toLowerCase()} “${recording.link.name}” and disappears there too.` : "";
    if (!(await confirm(deleteConfirm("Delete this recording?", `It goes to the bin for 30 days, with its transcript.${where}`)))) return;
    await act(async () => {
      await deleteRecording(id);
      router.push(RECORDINGS_PATH);
    });
  }

  const title = recording?.title ?? "Recording";
  const facts = recording ? [recording.named ? recording.originalFilename : null, recording.uploader?.name, formatDateTime(recording.createdAt), bytes(recording.sizeBytes)] : [];

  return (
    <>
      <PageHeader
        title={title}
        description={facts.filter(Boolean).join(" · ") || undefined}
        actions={
          recording ? (
            <>
              <button type="button" className="field-button" onClick={() => setDialog("download")}>
                <Download className="h-4 w-4" aria-hidden />
                Download
              </button>
              {right ? (
                <button type="button" className="field-button-secondary" disabled={recording.private && !recording.mayChange} onClick={() => setDialog("share")}>
                  <Share2 className="h-4 w-4" aria-hidden />
                  Share
                </button>
              ) : null}
            </>
          ) : undefined
        }
      />
      <div className="mb-5 empty:hidden">
        <Problem>{problem}</Problem>
      </div>
      {recording || problem ? null : (
        <div className="grid gap-5" role="status" aria-label="Loading the recording">
          <Skeleton className="h-28 w-full" />
          <Skeleton className="h-64 w-full" />
        </div>
      )}
      {recording ? (
        <>
          {recording.mayChange || recording.private || recording.link || recording.shares.length ? <section className="panel mb-5 grid gap-4 p-4">
            <div className="flex flex-wrap items-center gap-2 empty:hidden">
              <RecordingChips recording={recording} />
            </div>
            {recording.mayChange ? (
              <>
                <div className="flex flex-wrap gap-2">
                  <button
                    type="button"
                    className={rowAction("edit")}
                    onClick={() => {
                      setName(recording.title);
                      setDialog("name");
                    }}
                  >
                    <Pencil className="h-3.5 w-3.5" aria-hidden />
                    Rename
                  </button>
                  {recording.named ? (
                    <button type="button" className={rowAction()} onClick={() => void act(() => changeRecording(id, { title: null }))}>
                      Use the original name
                    </button>
                  ) : null}
                  {recording.link ? (
                    <button type="button" className={rowAction()} onClick={() => void act(() => unlinkRecording(id))}>
                      <Link2Off className="h-3.5 w-3.5" aria-hidden />
                      Unlink
                    </button>
                  ) : (
                    <button type="button" className={rowAction()} onClick={() => setDialog("link")}>
                      <Link2 className="h-3.5 w-3.5" aria-hidden />
                      Link to a record
                    </button>
                  )}
                  <button type="button" className={rowAction("danger")} onClick={() => void remove()}>
                    <Trash2 className="h-3.5 w-3.5" aria-hidden />
                    Delete
                  </button>
                </div>
                <Toggle
                  label="Private"
                  description={recording.link ? "Unlink it first. A linked recording can't be private." : `Only ${recording.uploader && recording.uploader.id !== user?.id ? `${recording.uploader.name}, the people they choose` : "you, the people you choose"} and the administrators see it.`}
                  checked={recording.private}
                  disabled={Boolean(recording.link)}
                  onChange={(on) => void togglePrivate(on)}
                />
              </>
            ) : null}
            {recording.shares.length ? (
              <div>
                <h2 className={HEADING}>Shared with</h2>
                <ul className="mt-2 flex flex-wrap gap-2">
                  {recording.shares.map((share) => (
                    <li key={share.id} className="inline-flex items-center gap-1 rounded-full border border-line-200 bg-surface-50 py-1 pr-1 pl-3 text-sm text-ink-900">
                      {share.name}
                      <button type="button" aria-label={`Stop sharing with ${share.name}`} className="grid h-7 w-7 place-items-center rounded-full text-ink-500 hover:bg-error-100 hover:text-error-600 pointer-coarse:h-11 pointer-coarse:w-11" onClick={() => void act(() => unshareRecording(id, share.id))}>
                        <X className="h-4 w-4" aria-hidden />
                      </button>
                    </li>
                  ))}
                </ul>
              </div>
            ) : null}
          </section> : null}
          <section className="panel mb-5 p-4">
            <h2 className={HEADING}>Transcript</h2>
            <TranscriptViewer mediaId={id} video={recording.mediaType === "VIDEO"} downloads={false} />
          </section>
          {history ? (
            <section className="panel p-4">
              <h2 className={HEADING}>Downloads</h2>
              {history.length ? (
                <ul className="mt-2 divide-y divide-line-200 text-sm text-ink-700">
                  {history.map((note, index) => (
                    <li key={index} className="flex flex-wrap justify-between gap-x-4 py-2">
                      <span>
                        {note.who?.name ?? "Someone"} · {note.what === "audio" ? "recording" : note.what.replace(/\baudio\b/, "recording")}
                      </span>
                      <span className="text-ink-500">{formatDateTime(note.at)}</span>
                    </li>
                  ))}
                </ul>
              ) : (
                <p className="mt-2 text-sm text-ink-500">Nobody has downloaded it yet.</p>
              )}
            </section>
          ) : null}
          {dialog === "download" ? <DownloadDialog recordings={[recording]} onClose={() => setDialog(null)} /> : null}
          {dialog === "link" || dialog === "share"
            ? [dialog === "link" ? LinkDialog : ShareDialog].map((Dialog) => (
                <Dialog
                  key={dialog}
                  recordings={[recording]}
                  onClose={() => setDialog(null)}
                  onDone={([changed]) => {
                    setDialog(null);
                    setRecording(changed);
                  }}
                />
              ))
            : null}
          <FieldDialog
            open={dialog === "name"}
            onClose={() => setDialog(null)}
            title="Rename this recording"
            description={`The file's own name stays: ${recording.originalFilename}`}
            footer={
              <>
                <button type="button" className="field-button-secondary" onClick={() => setDialog(null)}>
                  Cancel
                </button>
                <button
                  type="button"
                  className="field-button"
                  disabled={!name.trim()}
                  onClick={saveName}
                >
                  Save
                </button>
              </>
            }
          >
            <input
              className="field-input mt-4"
              aria-label="Name"
              maxLength={200}
              value={name}
              onChange={(event) => setName(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === "Enter" && !event.nativeEvent.isComposing && name.trim()) {
                  event.preventDefault();
                  saveName();
                }
              }}
            />
          </FieldDialog>
        </>
      ) : null}
    </>
  );
}
