"use client";

import { useCallback, useEffect, useState } from "react";
import { Loader2, Tag, X } from "lucide-react";

import { SearchableSelect } from "@/components/ui/SearchableSelect";
import { apiErrorMessage } from "@/lib/api";
import type { TranscriptTurn } from "@/lib/transcript/contract";
import { clock } from "@/lib/transcript/format";
import { ts } from "@/lib/transcript/strings";
import {
  activeThemes,
  createTag,
  deleteTag,
  fetchCodebook,
  listTags,
  themeColour,
  type CodebookDetail,
  type CodebookOut,
  type ThemeTag
} from "@/lib/transcript/themes";

import { Badge, ICON_BUTTON, PRIMARY, SECONDARY } from "./parts";

export function ThemeTagPanel({
  mediaId,
  turns,
  codebooks,
  onClose
}: {
  mediaId: string;
  turns: TranscriptTurn[];
  codebooks: CodebookOut[];
  onClose: () => void;
}) {
  const [codebookId, setCodebookId] = useState(codebooks[0]?.id ?? "");
  const [codebook, setCodebook] = useState<CodebookDetail | null>(null);
  const [themeId, setThemeId] = useState("");
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState(false);
  const [tags, setTags] = useState<ThemeTag[] | null>(null);
  const [moreTags, setMoreTags] = useState<string | null>(null);

  useEffect(() => {
    if (!codebookId) return;
    let cancelled = false;
    fetchCodebook(codebookId)
      .then((detail) => {
        if (!cancelled) setCodebook(detail);
      })
      .catch((err: unknown) => {
        if (!cancelled) setError(apiErrorMessage(err, ts("themeLoadFailed")));
      });
    return () => {
      cancelled = true;
    };
  }, [codebookId]);

  const loadTags = useCallback(
    async (cursor: string | null) => {
      try {
        const page = await listTags({ mediaId, cursor });
        setTags((current) => (cursor && current ? [...current, ...page.items] : page.items));
        setMoreTags(page.nextCursor);
      } catch (err) {
        setError(apiErrorMessage(err, ts("themeLoadFailed")));
      }
    },
    [mediaId]
  );

  useEffect(() => {
    void loadTags(null);
  }, [loadTags]);

  const themes = codebook && codebook.id === codebookId ? activeThemes(codebook.themes) : [];
  const first = turns[0];
  const last = turns[turns.length - 1];

  async function tag() {
    if (!first || !last || !themeId) return;
    setBusy(true);
    setError(null);
    setDone(false);
    try {
      const trimmed = note.trim();
      await createTag({ themeId, mediaId, startTurnId: first.id, endTurnId: last.id, ...(trimmed ? { note: trimmed } : {}) });
      setDone(true);
      setNote("");
      await loadTags(null);
    } catch (err) {
      setError(apiErrorMessage(err, ts("themeTagFailed")));
    } finally {
      setBusy(false);
    }
  }

  async function remove(target: ThemeTag) {
    setError(null);
    try {
      await deleteTag(target.id);
      setTags((current) => (current ? current.filter((item) => item.id !== target.id) : current));
    } catch (err) {
      setError(apiErrorMessage(err, ts("themeTagFailed")));
    }
  }

  return (
    <section
      className="grid gap-4 rounded-lg border border-line-200 bg-card p-4"
      aria-label={ts("tagPassageTitle")}
      data-testid="theme-tag-panel"
    >
      <div className="flex items-center justify-between gap-2">
        <div className="grid gap-0.5">
          <h3 className="font-display text-base font-semibold text-ink-900">{ts("tagPassageTitle")}</h3>
          {first && last ? (
            <p className="text-sm text-ink-500" data-testid="theme-tag-range">
              {ts("themeRange", { start: clock(first.startMs), end: clock(last.endMs) })}
            </p>
          ) : null}
        </div>
        <button type="button" className={ICON_BUTTON} onClick={onClose} aria-label={ts("close")}>
          <X className="h-4 w-4" aria-hidden />
        </button>
      </div>

      {codebooks.length > 1 ? (
        <SearchableSelect
          value={codebookId}
          onChange={(value) => {
            setCodebookId(value);
            setThemeId("");
            setDone(false);
          }}
          options={codebooks.map((item) => ({ value: item.id, label: `${item.title} · ${item.scopeLabel}` }))}
          ariaLabel={ts("themeCodebook")}
          searchable
        />
      ) : null}

      {codebook ? (
        themes.length ? (
          <div role="group" aria-label={ts("themeChoose")} className="flex flex-wrap gap-2">
            {themes.map((theme) => {
              const on = theme.id === themeId;
              return (
                <button
                  key={theme.id}
                  type="button"
                  aria-pressed={on}
                  onClick={() => {
                    setThemeId(on ? "" : theme.id);
                    setDone(false);
                  }}
                  className={`inline-flex min-h-10 items-center gap-2 rounded-full border px-3 text-sm transition ${
                    on
                      ? "border-purple-700 bg-purple-50 font-medium text-purple-800 dark:bg-purple-950/40 dark:text-purple-200"
                      : "border-line-200 bg-card text-ink-900 hover:border-purple-300"
                  } ${theme.parentId ? "ml-3" : ""}`}
                >
                  <span aria-hidden className="h-2.5 w-2.5 rounded-full" style={{ backgroundColor: themeColour(theme.colour) }} />
                  {theme.name}
                </button>
              );
            })}
          </div>
        ) : (
          <p className="text-sm text-ink-500">{ts("themeNone")}</p>
        )
      ) : (
        <p className="inline-flex items-center gap-2 text-sm text-ink-500">
          <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
          {ts("themeLoading")}
        </p>
      )}

      <label className="grid gap-1">
        <span className="field-label">{ts("themeNote")}</span>
        <textarea className="field-input min-h-16" value={note} maxLength={1000} onChange={(event) => setNote(event.target.value)} />
      </label>

      <div className="flex justify-center">
        <button type="button" className={PRIMARY} disabled={busy || !themeId || turns.length === 0} onClick={() => void tag()} data-testid="theme-tag-save">
          {busy ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden /> : <Tag className="h-4 w-4" aria-hidden />}
          {ts("themeTag")}
        </button>
      </div>

      <p role="status" className="min-h-5 text-center text-sm text-ink-700">
        {done ? ts("themeTagged") : ""}
      </p>
      {error ? (
        <p role="alert" className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700 dark:border-red-900 dark:bg-red-950/40 dark:text-red-200">
          {error}
        </p>
      ) : null}

      {tags && tags.length ? (
        <div className="grid gap-2">
          <h4 className="field-label">{ts("themeTaggedHere")}</h4>
          <ul className="grid gap-2">
            {tags.map((item) => (
              <li key={item.id} className="grid gap-1 rounded-md border border-line-200 bg-surface-50 px-3 py-2">
                <div className="flex flex-wrap items-center gap-2">
                  <span aria-hidden className="h-2.5 w-2.5 rounded-full" style={{ backgroundColor: themeColour(item.theme.colour) }} />
                  <span className="text-sm font-medium text-ink-900">{item.theme.name}</span>
                  {item.status === "SUGGESTED" ? <Badge tone="accent">{ts("suggested")}</Badge> : null}
                  {item.transcriptChanged ? <Badge tone="warn">{ts("themeTranscriptChanged")}</Badge> : null}
                  {item.canDelete ? (
                    <button type="button" className={`${SECONDARY} ml-auto min-h-9 px-2 py-1`} onClick={() => void remove(item)}>
                      {ts("themeRemove")}
                    </button>
                  ) : null}
                </div>
                {item.quote ? <p className="line-clamp-2 text-sm text-ink-700">{item.quote}</p> : null}
              </li>
            ))}
          </ul>
          {moreTags ? (
            <div className="flex justify-center">
              <button type="button" className={SECONDARY} onClick={() => void loadTags(moreTags)}>
                {ts("themeMore")}
              </button>
            </div>
          ) : null}
        </div>
      ) : null}
    </section>
  );
}
