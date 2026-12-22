"use client";

import { useEffect, useState } from "react";
import { Check, Tag } from "lucide-react";

import { FieldDialog } from "@/components/dialogs/FieldDialog";
import { SearchableSelect } from "@/components/ui/SearchableSelect";
import { Toggle } from "@/components/ui/Toggle";
import { apiErrorMessage } from "@/lib/api";
import { createTheme, patchTheme, themeColour, type ThemeOut } from "@/lib/themes/api";

const NAME_MAX = 80;
const DESCRIPTION_MAX = 1000;

export function ThemeDialog({
  open,
  codebookId,
  theme,
  themes,
  palette,
  onClose,
  onSaved
}: {
  open: boolean;
  codebookId: string;
  theme: ThemeOut | null;
  themes: ThemeOut[];
  palette: string[];
  onClose: () => void;
  onSaved: () => void;
}) {
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [colour, setColour] = useState("");
  const [parentId, setParentId] = useState("");
  const [retired, setRetired] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!open) return;
    setName(theme?.name ?? "");
    setDescription(theme?.description ?? "");
    setColour(theme?.colour ?? "");
    setParentId(theme?.parentId ?? "");
    setRetired(theme?.retired ?? false);
    setError(null);
  }, [open, theme]);

  const hasChildren = theme !== null && themes.some((item) => item.parentId === theme.id);
  const parents = themes.filter((item) => !item.parentId && !item.retired && item.id !== theme?.id);

  async function save() {
    if (!name.trim()) return;
    setBusy(true);
    setError(null);
    try {
      if (theme) {
        await patchTheme(theme.id, {
          name: name.trim(),
          description: description.trim() || null,
          ...(colour ? { colour } : {}),
          parentId: parentId || null,
          retired
        });
      } else {
        await createTheme(codebookId, {
          name: name.trim(),
          ...(description.trim() ? { description: description.trim() } : {}),
          ...(colour ? { colour } : {}),
          ...(parentId ? { parentId } : {})
        });
      }
      onSaved();
    } catch (err) {
      setError(apiErrorMessage(err, "Couldn't save the theme. Try again."));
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
      title={theme ? "Edit theme" : "Add theme"}
      icon={<Tag className="h-4 w-4" aria-hidden />}
      className="max-w-lg"
      footer={
        <>
          <button type="button" className="field-button-secondary" onClick={onClose} disabled={busy}>
            Cancel
          </button>
          <button type="button" className="field-button" onClick={() => void save()} disabled={busy || !name.trim()} data-testid="theme-save">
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
          <span className="field-label">Name</span>
          <input className="field-input" value={name} maxLength={NAME_MAX} onChange={(event) => setName(event.target.value)} />
        </label>
        <label className="grid gap-1">
          <span className="field-label">Description</span>
          <textarea
            className="field-input min-h-16"
            value={description}
            maxLength={DESCRIPTION_MAX}
            onChange={(event) => setDescription(event.target.value)}
          />
        </label>
        <div className="grid gap-2">
          <span className="field-label">Colour</span>
          <div role="radiogroup" aria-label="Colour" className="flex flex-wrap gap-2">
            {palette.map((swatch) => {
              const on = (colour || theme?.colour) === swatch;
              return (
                <button
                  key={swatch}
                  type="button"
                  role="radio"
                  aria-checked={on}
                  aria-label={swatch}
                  onClick={() => setColour(swatch)}
                  className={`grid h-9 w-9 place-items-center rounded-full border-2 transition ${on ? "border-ink-900" : "border-transparent"}`}
                  style={{ backgroundColor: themeColour(swatch) }}
                >
                  {on ? <Check className="h-4 w-4 text-white" aria-hidden /> : null}
                </button>
              );
            })}
          </div>
        </div>
        {!hasChildren ? (
          <div className="grid gap-1">
            <span className="field-label">Sub-theme of</span>
            <SearchableSelect
              value={parentId}
              onChange={setParentId}
              options={parents.map((item) => ({ value: item.id, label: item.name }))}
              placeholder="None"
              clearable
              searchable
              ariaLabel="Sub-theme of"
            />
          </div>
        ) : null}
        {theme ? <Toggle label="Retired" description="Hidden from tagging and the matrix." checked={retired} onChange={setRetired} /> : null}
      </div>
    </FieldDialog>
  );
}
