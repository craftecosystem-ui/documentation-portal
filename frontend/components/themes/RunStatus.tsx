import { AlertTriangle, CheckCircle2, Loader2 } from "lucide-react";

import type { RunWatch } from "./useSuggestionRun";

function plural(count: number, one: string, many: string): string {
  return `${count} ${count === 1 ? one : many}`;
}

export function RunStatus({ watch, onReview }: { watch: RunWatch; onReview: () => void }) {
  const { run, stalled, checking, recheck } = watch;
  if (!run) return null;
  const working = run.status === "QUEUED" || run.status === "RUNNING";
  return (
    <div
      role="status"
      className="flex flex-wrap items-center gap-3 rounded-md border border-purple-200 bg-purple-50 px-4 py-3 text-sm text-purple-900 dark:border-purple-800 dark:bg-purple-950/40 dark:text-purple-100"
      data-testid="suggest-status"
    >
      {working ? (
        <>
          <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
          <span>{stalled ? "Still finding passages." : "Finding passages…"}</span>
          {stalled ? (
            <button type="button" className="field-button-secondary ml-auto" onClick={recheck} disabled={checking} data-testid="suggest-recheck">
              {checking ? "Checking…" : "Check again"}
            </button>
          ) : null}
        </>
      ) : run.status === "FAILED" ? (
        <>
          <AlertTriangle className="h-4 w-4 text-amber-800" aria-hidden />
          <span>{run.error || "Suggestions stopped. Try again."}</span>
        </>
      ) : (
        <>
          <CheckCircle2 className="h-4 w-4" aria-hidden />
          <span>{plural(run.suggested, "suggestion to review", "suggestions to review")}</span>
          {run.withheld ? <span className="text-ink-700">{plural(run.withheld, "recording stayed", "recordings stayed")} on this server</span> : null}
          {run.skipped ? <span className="text-ink-700">{plural(run.skipped, "recording", "recordings")} skipped</span> : null}
          {run.suggested ? (
            <button type="button" className="field-button-secondary ml-auto" onClick={onReview}>
              Review
            </button>
          ) : null}
        </>
      )}
    </div>
  );
}
