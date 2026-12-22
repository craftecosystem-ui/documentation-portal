"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { LayoutGrid, Pencil, Sparkles, Tags } from "lucide-react";

import { PageHeader } from "@/components/PageHeader";
import { AnswerTagging } from "@/components/themes/AnswerTagging";
import { CodebookDialog } from "@/components/themes/CodebookDialog";
import { ExportMenu } from "@/components/themes/ExportMenu";
import { ReviewQueue } from "@/components/themes/ReviewQueue";
import { RunStatus } from "@/components/themes/RunStatus";
import { SuggestDialog } from "@/components/themes/SuggestDialog";
import { ThemeList } from "@/components/themes/ThemeList";
import { useSuggestionRun } from "@/components/themes/useSuggestionRun";
import { ActionGroup } from "@/components/ui/ActionGroup";
import { SegmentedChoice } from "@/components/ui/SegmentedChoice";
import { ApiError, apiErrorMessage } from "@/lib/api";
import { fetchCodebook, runSettled, type CodebookDetail, type SuggestionRun } from "@/lib/themes/api";

type CodebookTab = "themes" | "review" | "answers";

export default function CodebookPage() {
  const { id } = useParams<{ id: string }>();
  const [codebook, setCodebook] = useState<CodebookDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [gone, setGone] = useState(false);
  const [tab, setTab] = useState<CodebookTab>("themes");
  const [editing, setEditing] = useState(false);
  const [suggesting, setSuggesting] = useState(false);
  const [reloadKey, setReloadKey] = useState(0);
  const [reviewKey, setReviewKey] = useState(0);
  const [latestRun, setLatestRun] = useState<SuggestionRun | null>(null);

  useEffect(() => {
    let cancelled = false;
    fetchCodebook(id)
      .then((next) => {
        if (cancelled) return;
        setCodebook(next);
        setError(null);
        setGone(false);
        setLatestRun((current) => current ?? next.recentRuns.find((run) => !runSettled(run)) ?? null);
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        setGone(err instanceof ApiError && (err.status === 403 || err.status === 404));
        setError(apiErrorMessage(err, "Couldn't load this codebook."));
      });
    return () => {
      cancelled = true;
    };
  }, [id, reloadKey]);

  const reload = useCallback(() => setReloadKey((key) => key + 1), []);
  const settled = useCallback(() => {
    setReloadKey((key) => key + 1);
    setReviewKey((key) => key + 1);
  }, []);
  const watch = useSuggestionRun(latestRun, settled);

  if (error && !codebook) {
    return (
      <>
        <PageHeader title="Themes" icon={<Tags className="h-5 w-5" aria-hidden />} />
        <div role="alert" className="flex flex-wrap items-center gap-3 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
          {gone ? (
            <Link href="/themes" className="field-button-secondary ml-auto">
              Back to themes
            </Link>
          ) : (
            <button type="button" className="field-button-secondary ml-auto" onClick={reload}>
              Try again
            </button>
          )}
        </div>
      </>
    );
  }

  if (!codebook) {
    return (
      <>
        <PageHeader title="Themes" icon={<Tags className="h-5 w-5" aria-hidden />} />
        <div className="panel h-40 animate-pulse bg-surface-50" aria-busy="true" />
      </>
    );
  }

  const suggested = codebook.themes.reduce((sum, theme) => sum + theme.counts.suggested, 0);
  const canSuggest = codebook.suggestionsEnabled && !codebook.archived && codebook.themeCount > 0;
  const running = watch.run !== null && (watch.run.status === "QUEUED" || watch.run.status === "RUNNING");

  return (
    <>
      <PageHeader
        title={codebook.title}
        description={[codebook.scopeLabel, codebook.seedQuestionnaire ? `From ${codebook.seedQuestionnaire.title}` : null, codebook.archived ? "Archived" : null]
          .filter(Boolean)
          .join(" · ")}
        icon={<Tags className="h-5 w-5" aria-hidden />}
        actions={
          <ActionGroup align="end">
            {canSuggest ? (
              <button type="button" className="field-button" onClick={() => setSuggesting(true)} disabled={running} data-testid="suggest-open">
                <Sparkles className="h-4 w-4" aria-hidden />
                Suggest tags
              </button>
            ) : null}
            <Link href={`/themes/${encodeURIComponent(codebook.id)}/matrix`} className="field-button-secondary" data-testid="matrix-open">
              <LayoutGrid className="h-4 w-4" aria-hidden />
              Matrix
            </Link>
            <ExportMenu codebook={codebook} />
            {codebook.canEdit ? (
              <button type="button" className="field-button-secondary" onClick={() => setEditing(true)} aria-label="Edit codebook">
                <Pencil className="h-4 w-4" aria-hidden />
                Edit
              </button>
            ) : null}
          </ActionGroup>
        }
      />

      {codebook.description ? <p className="mb-4 max-w-3xl text-sm leading-6 text-ink-700">{codebook.description}</p> : null}

      <div className="mb-4">
        <RunStatus watch={watch} onReview={() => setTab("review")} />
      </div>

      {error ? (
        <p role="alert" className="mb-4 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </p>
      ) : null}

      <div className="mb-4">
        <SegmentedChoice
          label="View"
          value={tab}
          onChange={(value) => setTab(value as CodebookTab)}
          options={[
            { value: "themes", label: "Themes" },
            { value: "review", label: suggested ? `Review (${suggested})` : "Review" },
            { value: "answers", label: "Answers" }
          ]}
        />
      </div>

      {tab === "themes" ? <ThemeList codebook={codebook} onChanged={reload} /> : null}
      {tab === "review" ? <ReviewQueue codebookId={codebook.id} reloadKey={reviewKey} onDecided={reload} /> : null}
      {tab === "answers" ? <AnswerTagging codebook={codebook} /> : null}

      <CodebookDialog
        open={editing}
        codebook={codebook}
        onClose={() => setEditing(false)}
        onSaved={(next) => {
          setEditing(false);
          setCodebook(next);
        }}
      />
      <SuggestDialog
        open={suggesting}
        codebookId={codebook.id}
        onClose={() => setSuggesting(false)}
        onStarted={(run) => {
          setSuggesting(false);
          setLatestRun(run);
        }}
      />
    </>
  );
}
