"use client";

import { useEffect, useState } from "react";
import { BookMarked } from "lucide-react";

import { FieldDialog } from "@/components/dialogs/FieldDialog";
import { Toggle } from "@/components/ui/Toggle";
import { apiErrorMessage } from "@/lib/api";
import { patchCodebook, type CodebookDetail } from "@/lib/themes/api";

const TITLE_MAX = 120;
const DESCRIPTION_MAX = 1000;

export function CodebookDialog({
  open,
  codebook,
  onClose,
  onSaved
}: {
  open: boolean;
  codebook: CodebookDetail;
  onClose: () => void;
  onSaved: (next: CodebookDetail) => void;
}) {
  const [title, setTitle] = useState(codebook.title);
  const [description, setDescription] = useState(codebook.description ?? "");
  const [archived, setArchived] = useState(codebook.archived);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!open) return;
    setTitle(codebook.title);
    setDescription(codebook.description ?? "");
    setArchived(codebook.archived);
    setError(null);
  }, [open, codebook]);

  async function save() {
    if (!title.trim()) return;
    setBusy(true);
    setError(null);
    try {
      const next = await patchCodebook(codebook.id, {
        title: title.trim(),
        description: description.trim() || null,
        ...(archived !== codebook.archived ? { archived } : {}),
        version: codebook.version
      });
      onSaved(next);
    } catch (err) {
      setError(apiErrorMessage(err, "Couldn't save the codebook. Try again."));
    } finally {
      setBusy(false);
    }
  }

  return (
    <FieldDialog
      open={open}
      onClose={() => {
        if (!busy) onClose();
      }}
      busy={busy}
      title="Edit codebook"
      icon={<BookMarked className="h-4 w-4" aria-hidden />}
      className="max-w-lg"
      footer={
        <>
          <button type="button" className="field-button-secondary" onClick={onClose} disabled={busy}>
            Cancel
          </button>
          <button type="button" className="field-button" onClick={() => void save()} disabled={busy || !title.trim()} data-testid="codebook-save">
            {busy ? "Saving…" : "Save"}
          </button>
        </>
      }
    >
      <div className="grid gap-4">
        {error ? (
          <p role="alert" className="rounded-md border border-error-600/30 bg-error-100 px-3 py-2 text-sm leading-6 text-red-800">
            {error}
          </p>
        ) : null}
        <label className="grid gap-1">
          <span className="field-label">Title</span>
          <input className="field-input" value={title} maxLength={TITLE_MAX} onChange={(event) => setTitle(event.target.value)} />
        </label>
        <label className="grid gap-1">
          <span className="field-label">Description</span>
          <textarea
            className="field-input min-h-20"
            value={description}
            maxLength={DESCRIPTION_MAX}
            onChange={(event) => setDescription(event.target.value)}
          />
        </label>
        <Toggle label="Archived" description="Archived codebooks can't be tagged." checked={archived} onChange={setArchived} />
      </div>
    </FieldDialog>
  );
}
