"use client";

import { LoaderCircle, TriangleAlert } from "lucide-react";

import { ReportActions } from "@/components/fieldVisitReport/ReportActions";
import { Coverage, Glance, People } from "@/components/fieldVisitReport/ReportContents";
import { Consent, FollowUps, Findings } from "@/components/fieldVisitReport/ReportFindings";
import { ProgressBar } from "@/components/ui/ProgressBar";
import { isPending, type FieldVisitReport } from "@/lib/fieldVisitReport/api";
import { REPORT_COPY, byLine, progressLine, sizeLine, workshopLine } from "@/lib/fieldVisitReport/copy";
import { formatDateTime } from "@/lib/format";

function percentOf(report: FieldVisitReport): number {
  const progress = report.progress;
  if (report.status === "QUEUED" || !progress || !progress.total) return 4;
  return Math.max(4, Math.round((progress.done / progress.total) * 90));
}

function Pending({ report, gaveUp, onCheckAgain }: { report: FieldVisitReport; gaveUp: boolean; onCheckAgain: () => void }) {
  return (
    <div role="status" className="grid gap-3 rounded-lg border border-line-200 bg-surface-50 p-4">
      <p className="flex items-center gap-2 text-sm text-ink-700">
        <LoaderCircle className="h-4 w-4 animate-spin text-purple-700 motion-reduce:animate-none dark:text-purple-300" aria-hidden />
        {gaveUp ? REPORT_COPY.stillWorking : progressLine(report)}
        {gaveUp ? (
          <button type="button" className="ml-auto text-sm font-medium text-purple-700 hover:underline dark:text-purple-300" onClick={onCheckAgain}>
            {REPORT_COPY.checkAgain}
          </button>
        ) : null}
      </p>
      <ProgressBar percent={percentOf(report)} aria-label={progressLine(report)} />
    </div>
  );
}

export function ReportView({
  report,
  detail,
  title,
  detailFailed,
  onRetryDetail,
  gaveUp,
  onCheckAgain
}: {
  report: FieldVisitReport;
  detail: FieldVisitReport | null;
  detailFailed: boolean;
  onRetryDetail: () => void;
  title: string;
  gaveUp: boolean;
  onCheckAgain: () => void;
}) {
  const shown = detail ?? report;
  const coverage = shown.coverage;
  const done = report.status === "DONE";
  return (
    <article className="panel grid gap-5 p-5 sm:p-6" aria-busy={isPending(report)}>
      <header className="grid gap-3">
        {workshopLine(coverage?.workshop) ? <p className="text-sm text-ink-700">{workshopLine(coverage?.workshop)}</p> : null}
        <p className="text-xs text-ink-500">
          {[formatDateTime(report.createdAt), report.requestedBy?.name ? byLine(report.requestedBy.name) : "", done ? sizeLine(report) : ""]
            .filter(Boolean)
            .join(" · ")}
        </p>
        {done ? <ReportActions report={report} title={title} /> : null}
      </header>

      {isPending(report) ? <Pending report={report} gaveUp={gaveUp} onCheckAgain={onCheckAgain} /> : null}

      {report.status === "FAILED" ? (
        <div role="alert" className="rounded-lg border border-error-600/30 bg-error-100 p-4 text-sm text-red-800">
          {report.error || REPORT_COPY.failed}
        </div>
      ) : null}

      {report.warnings.length ? (
        <ul className="grid gap-1 rounded-lg bg-amber-100 p-4 text-sm text-amber-800">
          {report.warnings.map((warning) => (
            <li key={warning} className="flex gap-2">
              <TriangleAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden />
              <span>{warning}</span>
            </li>
          ))}
        </ul>
      ) : null}

      {done && coverage ? (
        <div className="grid gap-5">
          <Glance coverage={coverage} />
          <People coverage={coverage} />
          <Coverage coverage={coverage} />
          {detail ? (
            <Findings coverage={coverage} sections={detail.sections ?? []} />
          ) : detailFailed ? (
            <p role="alert" className="flex flex-wrap items-center gap-2 text-sm text-error-600">
              {REPORT_COPY.detailFailed}
              <button type="button" className="font-medium text-purple-700 hover:underline dark:text-purple-300" onClick={onRetryDetail}>
                {REPORT_COPY.tryAgain}
              </button>
            </p>
          ) : (
            <p role="status" className="text-sm text-ink-500">
              {REPORT_COPY.loading}
            </p>
          )}
          <FollowUps coverage={coverage} />
          <Consent coverage={coverage} />
        </div>
      ) : null}
    </article>
  );
}
