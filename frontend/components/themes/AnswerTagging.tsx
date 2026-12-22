"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { Tag, X } from "lucide-react";

import { EmptyState } from "@/components/EmptyState";
import { SearchableSelect } from "@/components/ui/SearchableSelect";
import { apiErrorMessage } from "@/lib/api";
import { activeThemes, codebookAnswers, createTag, deleteTag, type AnswerSource, type CodebookDetail } from "@/lib/themes/api";

import { ThemeDot } from "./TagCard";

function AnswerRow({
  answer,
  codebook,
  onChange
}: {
  answer: AnswerSource;
  codebook: CodebookDetail;
  onChange: (next: AnswerSource) => void;
}) {
  const [themeId, setThemeId] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const themes = activeThemes(codebook.themes);
  const editable = !codebook.archived;

  async function tag() {
    if (!themeId) return;
    setBusy(true);
    setError(null);
    try {
      const created = await createTag({ themeId, answerId: answer.answerId });
      onChange({ ...answer, tags: [...answer.tags.filter((item) => item.id !== created.id), created] });
      setThemeId("");
    } catch (err) {
      setError(apiErrorMessage(err, "Couldn't save the tag. Try again."));
    } finally {
      setBusy(false);
    }
  }

  async function remove(tagId: string) {
    setError(null);
    try {
      await deleteTag(tagId);
      onChange({ ...answer, tags: answer.tags.filter((item) => item.id !== tagId) });
    } catch (err) {
      setError(apiErrorMessage(err, "Couldn't remove the tag. Try again."));
    }
  }

  const shown = answer.tags.filter((item) => item.status !== "REJECTED");

  return (
    <li className="grid gap-3 rounded-md border border-line-200 bg-card p-4" data-testid="answer-row">
      <div className="grid gap-1">
        <span className="text-xs font-medium uppercase tracking-wide text-ink-500">
          {[answer.questionCode, answer.sectionTitle].filter(Boolean).join(" · ")}
        </span>
        <span className="font-medium text-ink-900">{answer.question}</span>
        <p className="whitespace-pre-line text-sm leading-6 text-ink-700">{answer.text}</p>
        <span className="text-xs text-ink-500">
          <Link
            href={`/questionnaire/interviews/${encodeURIComponent(answer.interviewId)}`}
            className="font-medium text-purple-700 underline-offset-2 hover:underline dark:text-purple-300"
          >
            {answer.interviewTitle}
          </Link>
          {answer.who ? ` · ${answer.who}` : ""}
        </span>
      </div>
      {shown.length ? (
        <ul className="flex flex-wrap gap-2">
          {shown.map((item) => (
            <li key={item.id} className="inline-flex min-h-9 items-center gap-2 rounded-full border border-line-200 bg-surface-50 pl-3 pr-1 text-sm text-ink-900">
              <ThemeDot colour={item.theme.colour} />
              {item.theme.name}
              {item.status === "SUGGESTED" ? <span className="text-xs text-ink-500">Suggested</span> : null}
              {item.answerChanged ? <span className="text-xs text-amber-800">Answer changed since this tag</span> : null}
              {item.canDelete && editable ? (
                <button
                  type="button"
                  className="grid h-7 w-7 place-items-center rounded-full text-ink-500 hover:bg-purple-50 hover:text-purple-700"
                  aria-label={`Remove ${item.theme.name}`}
                  onClick={() => void remove(item.id)}
                >
                  <X className="h-3.5 w-3.5" aria-hidden />
                </button>
              ) : null}
            </li>
          ))}
        </ul>
      ) : null}
      {editable && themes.length ? (
        <div className="grid gap-2 sm:grid-cols-[minmax(0,1fr)_auto]">
          <SearchableSelect
            value={themeId}
            onChange={setThemeId}
            options={themes.map((theme) => ({ value: theme.id, label: theme.name }))}
            placeholder="Choose a theme"
            searchable
            ariaLabel={`Theme for ${answer.question}`}
          />
          <button type="button" className="field-button" disabled={busy || !themeId} onClick={() => void tag()}>
            <Tag className="h-4 w-4" aria-hidden />
            Tag
          </button>
        </div>
      ) : null}
      {error ? (
        <p role="alert" className="text-sm text-red-700">
          {error}
        </p>
      ) : null}
    </li>
  );
}

export function AnswerTagging({ codebook }: { codebook: CodebookDetail }) {
  const [items, setItems] = useState<AnswerSource[] | null>(null);
  const [cursor, setCursor] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    setItems(null);
    codebookAnswers(codebook.id, "", null)
      .then((page) => {
        if (cancelled) return;
        setItems(page.items);
        setCursor(page.nextCursor);
        setError(null);
      })
      .catch((err: unknown) => {
        if (!cancelled) setError(apiErrorMessage(err, "Couldn't load the answers."));
      });
    return () => {
      cancelled = true;
    };
  }, [codebook.id]);

  async function more() {
    if (!cursor) return;
    setLoadingMore(true);
    try {
      const page = await codebookAnswers(codebook.id, "", cursor);
      setItems((current) => [...(current ?? []), ...page.items]);
      setCursor(page.nextCursor);
    } catch (err) {
      setError(apiErrorMessage(err, "Couldn't load the answers."));
    } finally {
      setLoadingMore(false);
    }
  }

  return (
    <div className="grid gap-3">
      {error ? (
        <p role="alert" className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </p>
      ) : null}
      {items === null && !error ? <div className="panel h-28 animate-pulse bg-surface-50" aria-busy="true" /> : null}
      {items && items.length === 0 ? <EmptyState title="No answers here yet" /> : null}
      {items && items.length ? (
        <ul className="grid gap-3">
          {items.map((answer) => (
            <AnswerRow
              key={answer.answerId}
              answer={answer}
              codebook={codebook}
              onChange={(next) => setItems((current) => (current ? current.map((item) => (item.answerId === next.answerId ? next : item)) : current))}
            />
          ))}
        </ul>
      ) : null}
      {cursor ? (
        <div className="flex justify-center">
          <button type="button" className="field-button-secondary" disabled={loadingMore} onClick={() => void more()}>
            {loadingMore ? "Loading…" : "Show more"}
          </button>
        </div>
      ) : null}
    </div>
  );
}
