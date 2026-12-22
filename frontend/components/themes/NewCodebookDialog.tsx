"use client";

import { useEffect, useState } from "react";
import { BookMarked } from "lucide-react";

import { FieldDialog } from "@/components/dialogs/FieldDialog";
import { SearchableSelect } from "@/components/ui/SearchableSelect";
import { apiErrorMessage } from "@/lib/api";
import { createCodebook, QUESTIONNAIRE_OPTIONS, type CodebookDetail, type ScopeKindOption, type ThemeScopeKind } from "@/lib/themes/api";

import { ThemeSearchSelect } from "./ThemeSelects";
import { useThemeOptions } from "./useThemeOptions";

const TITLE_MAX = 120;
const DESCRIPTION_MAX = 1000;

export type ScopePreset = { scope: ThemeScopeKind; scopeId: string; label: string };

export function NewCodebookDialog({
  open,
  scopes,
  preset = null,
  onClose,
  onCreated
}: {
  open: boolean;
  scopes: ScopeKindOption[];
  preset?: ScopePreset | null;
  onClose: () => void;
  onCreated: (codebook: CodebookDetail) => void;
}) {
  const [title, setTitle] = useState("");
  const [description, setDescription] = useState("");
  const [scope, setScope] = useState<ThemeScopeKind | "">("");
  const [scopeId, setScopeId] = useState("");
  const [seedId, setSeedId] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!open || !preset) return;
    setScope(preset.scope);
    setScopeId(preset.scopeId);
  }, [open, preset]);

  const fixed = preset !== null && scope === preset.scope && scopeId === preset.scopeId;
  const needsTarget = scope !== "" && scope !== "REPOSITORY";
  const targets = useThemeOptions(needsTarget && !fixed ? scope : null, scopeId);
  const seeds = useThemeOptions(open ? QUESTIONNAIRE_OPTIONS : null, seedId);
  const ready = title.trim() !== "" && scope !== "" && (!needsTarget || scopeId !== "");

  function reset() {
    setTitle("");
    setDescription("");
    setScope("");
    setScopeId("");
    setSeedId("");
    setError(null);
  }

  function close() {
    if (busy) return;
    reset();
    onClose();
  }

  async function submit() {
    if (!ready) return;
    setBusy(true);
    setError(null);
    try {
      const created = await createCodebook({
        title: title.trim(),
        scope,
        ...(description.trim() ? { description: description.trim() } : {}),
        ...(needsTarget ? { scopeId } : {}),
        ...(seedId ? { seedQuestionnaireId: seedId } : {})
      });
      reset();
      onCreated(created);
    } catch (err) {
      setError(apiErrorMessage(err, "Couldn't create the codebook. Try again."));
    } finally {
      setBusy(false);
    }
  }

  return (
    <FieldDialog
      open={open}
      onClose={close}
      busy={busy}
      title="New codebook"
      icon={<BookMarked className="h-4 w-4" aria-hidden />}
      className="max-w-xl"
      footer={
        <>
          <button type="button" className="field-button-secondary" onClick={close} disabled={busy}>
            Cancel
          </button>
          <button type="button" className="field-button" onClick={() => void submit()} disabled={busy || !ready} data-testid="codebook-create">
            {busy ? "Creating…" : "Create codebook"}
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
        {fixed && preset ? (
          <p className="rounded-md border border-line-200 bg-surface-50 px-3 py-2 text-sm text-ink-700">
            Covers <span className="font-medium text-ink-900">{preset.label || scopes.find((item) => item.kind === preset.scope)?.label}</span>
          </p>
        ) : (
          <div className="grid gap-1">
            <span className="field-label">Covers</span>
            <SearchableSelect
              value={scope}
              onChange={(value) => {
                setScope(value as ThemeScopeKind);
                setScopeId("");
              }}
              options={scopes.map((item) => ({ value: item.kind, label: item.label }))}
              placeholder="Choose what it covers"
              ariaLabel="Covers"
            />
          </div>
        )}
        {needsTarget && !fixed ? (
          <div className="grid gap-1">
            <span className="field-label">{scopes.find((item) => item.kind === scope)?.label}</span>
            <ThemeSearchSelect
              value={scopeId}
              onChange={setScopeId}
              options={targets.options}
              search={targets.search}
              placeholder="Search"
              emptyLabel={targets.failed ? "This list could not be loaded" : "No matches"}
              ariaLabel={scopes.find((item) => item.kind === scope)?.label ?? "Scope"}
              truncatedNote="Showing the first 30. Type to narrow."
            />
          </div>
        ) : null}
        <div className="grid gap-1">
          <span className="field-label">Seed from questionnaire</span>
          <ThemeSearchSelect
            value={seedId}
            onChange={setSeedId}
            clearable
            options={seeds.options}
            search={seeds.search}
            placeholder="None"
            emptyLabel={seeds.failed ? "This list could not be loaded" : "No matches"}
            ariaLabel="Seed from questionnaire"
            truncatedNote="Showing the first 30. Type to narrow."
          />
          <span className="text-xs text-ink-500">Each section becomes a theme.</span>
        </div>
        <label className="grid gap-1">
          <span className="field-label">Description</span>
          <textarea
            className="field-input min-h-20"
            value={description}
            maxLength={DESCRIPTION_MAX}
            onChange={(event) => setDescription(event.target.value)}
          />
        </label>
      </div>
    </FieldDialog>
  );
}
