"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { Sparkles } from "lucide-react";

import { FieldDialog } from "@/components/dialogs/FieldDialog";
import { apiErrorMessage } from "@/lib/api";
import {
  codebookRecordings,
  newClientKey,
  requestSuggestions,
  SUGGEST_MEDIA_MAX,
  type RecordingSource,
  type SuggestionRun
} from "@/lib/themes/api";

import { ThemeSearchMultiSelect } from "./ThemeSelects";

const SEARCH_DELAY_MS = 250;

function hint(recording: RecordingSource): string | undefined {
  const parts = [recording.recordedAt?.slice(0, 10), recording.artisans.slice(0, 2).join(", ")].filter(Boolean);
  if (recording.counts.accepted) parts.push(`${recording.counts.accepted} tagged`);
  return parts.length ? parts.join(" · ") : undefined;
}

export function SuggestDialog({
  open,
  codebookId,
  onClose,
  onStarted
}: {
  open: boolean;
  codebookId: string;
  onClose: () => void;
  onStarted: (run: SuggestionRun) => void;
}) {
  const [term, setTerm] = useState("");
  const [found, setFound] = useState<RecordingSource[]>([]);
  const [known, setKnown] = useState<Record<string, RecordingSource>>({});
  const [truncated, setTruncated] = useState(false);
  const [pending, setPending] = useState(false);
  const [chosen, setChosen] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const clientKey = useRef<string>(newClientKey());

  useEffect(() => {
    if (!open) return;
    let cancelled = false;
    setPending(true);
    const timer = window.setTimeout(() => {
      codebookRecordings(codebookId, term, null)
        .then((page) => {
          if (cancelled) return;
          setFound(page.items);
          setTruncated(page.nextCursor !== null);
          setKnown((current) => ({ ...current, ...Object.fromEntries(page.items.map((item) => [item.mediaId, item])) }));
        })
        .catch((err: unknown) => {
          if (!cancelled) setError(apiErrorMessage(err, "Couldn't load the recordings."));
        })
        .finally(() => {
          if (!cancelled) setPending(false);
        });
    }, term ? SEARCH_DELAY_MS : 0);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [open, codebookId, term]);

  const options = useMemo(() => {
    const seen = new Set(found.map((item) => item.mediaId));
    const pinned = chosen.filter((id) => !seen.has(id) && known[id]).map((id) => known[id]);
    return [...pinned, ...found].map((item) => ({ value: item.mediaId, label: item.title, hint: hint(item) }));
  }, [found, chosen, known]);

  function close() {
    if (busy) return;
    setChosen([]);
    setTerm("");
    setError(null);
    onClose();
  }

  async function start() {
    if (!chosen.length) return;
    setBusy(true);
    setError(null);
    try {
      const run = await requestSuggestions(codebookId, chosen, clientKey.current);
      clientKey.current = newClientKey();
      setChosen([]);
      onStarted(run);
    } catch (err) {
      setError(apiErrorMessage(err, "Couldn't start. Try again."));
    } finally {
      setBusy(false);
    }
  }

  return (
    <FieldDialog
      open={open}
      onClose={close}
      busy={busy}
      title="Suggest tags"
      description="Passages are suggested for you to accept or reject."
      icon={<Sparkles className="h-4 w-4" aria-hidden />}
      className="max-w-xl"
      footer={
        <>
          <button type="button" className="field-button-secondary" onClick={close} disabled={busy}>
            Cancel
          </button>
          <button type="button" className="field-button" onClick={() => void start()} disabled={busy || chosen.length === 0} data-testid="suggest-start">
            {busy ? "Starting…" : "Suggest tags"}
          </button>
        </>
      }
    >
      <div className="grid gap-3">
        {error ? (
          <p role="alert" className="rounded-md border border-error-600/30 bg-error-100 px-3 py-2 text-sm leading-6 text-red-800">
            {error}
          </p>
        ) : null}
        <div className="grid gap-1">
          <span className="field-label">Recordings</span>
          <ThemeSearchMultiSelect
            values={chosen}
            onChange={(values) => setChosen(values.slice(0, SUGGEST_MEDIA_MAX))}
            options={options}
            search={{ term, onSearch: setTerm, pending, truncated }}
            placeholder="Choose recordings"
            emptyLabel="No transcribed recordings match"
            ariaLabel="Recordings"
            truncatedNote="Showing the latest recordings. Type to find older ones."
          />
          <span className="text-xs text-ink-500">Up to {SUGGEST_MEDIA_MAX} transcribed recordings at a time.</span>
        </div>
      </div>
    </FieldDialog>
  );
}
