"use client";

import { useState } from "react";
import { Pencil, Plus } from "lucide-react";

import { EmptyState } from "@/components/EmptyState";
import type { CodebookDetail, ThemeOut } from "@/lib/themes/api";

import { ThemeDot } from "./TagCard";
import { ThemeDialog } from "./ThemeDialog";

function counted(theme: ThemeOut): string {
  const parts = [`${theme.counts.accepted} tagged`];
  if (theme.counts.suggested) parts.push(`${theme.counts.suggested} to review`);
  return parts.join(" · ");
}

function grouped(themes: ThemeOut[]): ThemeOut[] {
  const top = themes.filter((theme) => !theme.parentId || !themes.some((item) => item.id === theme.parentId));
  return top.flatMap((theme) => [theme, ...themes.filter((child) => child.parentId === theme.id)]);
}

export function ThemeList({ codebook, onChanged }: { codebook: CodebookDetail; onChanged: () => void }) {
  const [editing, setEditing] = useState<ThemeOut | null>(null);
  const [adding, setAdding] = useState(false);
  const editable = codebook.canEdit && !codebook.archived;
  const active = grouped(codebook.themes.filter((theme) => !theme.retired));
  const retired = codebook.themes.filter((theme) => theme.retired);

  function row(theme: ThemeOut) {
    return (
      <li
        key={theme.id}
        className={`flex items-start gap-3 rounded-md border border-line-200 bg-card px-3 py-3 ${theme.parentId ? "ml-6" : ""}`}
        data-testid="theme-row"
      >
        <span className="mt-1.5">
          <ThemeDot colour={theme.colour} />
        </span>
        <div className="grid min-w-0 flex-1 gap-0.5">
          <span className="font-medium text-ink-900">{theme.name}</span>
          {theme.description ? <span className="text-sm text-ink-700">{theme.description}</span> : null}
          <span className="text-xs text-ink-500">{counted(theme)}</span>
        </div>
        {editable ? (
          <button type="button" className="field-button-secondary min-h-9 px-2" aria-label={`Edit ${theme.name}`} onClick={() => setEditing(theme)}>
            <Pencil className="h-4 w-4" aria-hidden />
          </button>
        ) : null}
      </li>
    );
  }

  return (
    <div className="grid gap-4">
      {active.length ? <ul className="grid gap-2">{active.map(row)}</ul> : <EmptyState title="No themes yet" body={editable ? "Add the first theme." : undefined} />}

      {editable ? (
        <div className="flex justify-center">
          <button type="button" className="field-button" onClick={() => setAdding(true)} data-testid="theme-add">
            <Plus className="h-4 w-4" aria-hidden />
            Add theme
          </button>
        </div>
      ) : null}

      {retired.length ? (
        <details className="rounded-md border border-line-200 bg-surface-50 px-3 py-2">
          <summary className="cursor-pointer text-sm font-medium text-ink-700">Retired ({retired.length})</summary>
          <ul className="mt-2 grid gap-2">{retired.map(row)}</ul>
        </details>
      ) : null}

      <ThemeDialog
        open={adding || editing !== null}
        codebookId={codebook.id}
        theme={editing}
        themes={codebook.themes}
        palette={codebook.palette}
        onClose={() => {
          setAdding(false);
          setEditing(null);
        }}
        onSaved={() => {
          setAdding(false);
          setEditing(null);
          onChanged();
        }}
      />
    </div>
  );
}
