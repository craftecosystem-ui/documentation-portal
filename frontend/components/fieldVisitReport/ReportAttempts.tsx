"use client";

import { CircleAlert, CircleCheck, LoaderCircle } from "lucide-react";

import { ActionGroup } from "@/components/ui/ActionGroup";
import { isPending, type FieldVisitReport } from "@/lib/fieldVisitReport/api";
import { REPORT_COPY, byLine, progressLine, sizeLine } from "@/lib/fieldVisitReport/copy";
import { formatDateTime } from "@/lib/format";

function StatusWord({ report }: { report: FieldVisitReport }) {
  if (isPending(report)) {
    return (
      <span className="inline-flex items-center gap-1 text-purple-700 dark:text-purple-300">
        <LoaderCircle className="h-3.5 w-3.5 animate-spin motion-reduce:animate-none" aria-hidden />
        {progressLine(report)}
      </span>
    );
  }
  if (report.status === "FAILED") {
    return (
      <span className="inline-flex items-center gap-1 text-error-600">
        <CircleAlert className="h-3.5 w-3.5" aria-hidden />
        {REPORT_COPY.failed}
      </span>
    );
  }
  return (
    <span className="inline-flex items-center gap-1 text-success-600 dark:text-green-400">
      <CircleCheck className="h-3.5 w-3.5" aria-hidden />
      {sizeLine(report) || REPORT_COPY.ready}
    </span>
  );
}

export function ReportAttempts({
  items,
  selectedId,
  onSelect,
  hasMore,
  loadingMore,
  moreFailed,
  onMore
}: {
  items: FieldVisitReport[];
  selectedId: string | null;
  onSelect: (id: string) => void;
  hasMore: boolean;
  loadingMore: boolean;
  moreFailed: boolean;
  onMore: () => void;
}) {
  return (
    <section aria-labelledby="fvr-attempts" className="panel grid gap-3 p-4">
      <h2 id="fvr-attempts" className="field-label">
        {REPORT_COPY.attempts}
      </h2>
      <ol className="grid gap-2">
        {items.map((report) => {
          const selected = report.id === selectedId;
          return (
            <li key={report.id}>
              <button
                type="button"
                onClick={() => onSelect(report.id)}
                aria-current={selected ? "true" : undefined}
                className={`grid w-full gap-1 rounded-md border p-3 text-left text-sm transition ${
                  selected
                    ? "border-purple-300 bg-purple-50 dark:border-purple-700 dark:bg-purple-950/30"
                    : "border-line-200 bg-card hover:border-purple-300 hover:bg-purple-50/40 dark:hover:bg-purple-950/20"
                }`}
              >
                <span className="flex min-w-0 items-baseline justify-between gap-2">
                  <span className="truncate font-medium text-ink-900">{formatDateTime(report.createdAt)}</span>
                  {selected ? <span className="shrink-0 text-xs text-purple-700 dark:text-purple-300">{REPORT_COPY.viewing}</span> : null}
                </span>
                <span className="text-xs text-ink-500">
                  <StatusWord report={report} />
                </span>
                {report.requestedBy?.name ? <span className="truncate text-xs text-ink-500">{byLine(report.requestedBy.name)}</span> : null}
                {report.status === "FAILED" && report.error ? <span className="text-xs text-ink-700">{report.error}</span> : null}
              </button>
            </li>
          );
        })}
      </ol>
      {hasMore ? (
        <ActionGroup>
          <button type="button" className="field-button-secondary" onClick={onMore} disabled={loadingMore}>
            {loadingMore ? REPORT_COPY.loading : REPORT_COPY.showMore}
          </button>
        </ActionGroup>
      ) : null}
      {moreFailed ? (
        <p role="alert" className="text-center text-xs text-error-600">
          {REPORT_COPY.loadMoreFailed}
        </p>
      ) : null}
    </section>
  );
}
