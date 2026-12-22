"use client";

import { useEffect, useState } from "react";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { FileText, LoaderCircle } from "lucide-react";

import { ApiErrorState } from "@/components/DeadEnd";
import { EmptyState } from "@/components/EmptyState";
import { ReportAttempts } from "@/components/fieldVisitReport/ReportAttempts";
import { ReportView } from "@/components/fieldVisitReport/ReportView";
import { useFieldVisitReports, useReportDetail } from "@/components/fieldVisitReport/useFieldVisitReports";
import { PageHeader } from "@/components/PageHeader";
import { ActionGroup } from "@/components/ui/ActionGroup";
import { apiErrorMessage, apiFetch, buildQuery } from "@/lib/api";
import { fetchReport, makeReport, type FieldVisitReport } from "@/lib/fieldVisitReport/api";
import { REPORT_COPY } from "@/lib/fieldVisitReport/copy";
import { mintKey } from "@/lib/questionnaire/api";
import type { Workshop } from "@/lib/types";
import { workshopDisplayTitle } from "@/lib/workshopTitle";

function useWorkshopTitle(workshopId: string): string {
  const [title, setTitle] = useState("");
  useEffect(() => {
    let cancelled = false;
    apiFetch<Workshop>(`/workshops/${encodeURIComponent(workshopId)}`)
      .then((workshop) => {
        if (!cancelled) setTitle(workshopDisplayTitle(workshop));
      })
      .catch(() => {
        if (!cancelled) setTitle("");
      });
    return () => {
      cancelled = true;
    };
  }, [workshopId]);
  return title;
}

function useLinkedReport(workshopId: string, reportId: string | null, loaded: FieldVisitReport[] | null): FieldVisitReport | null {
  const [linked, setLinked] = useState<FieldVisitReport | null>(null);
  const missing = Boolean(reportId && loaded && !loaded.some((item) => item.id === reportId));
  useEffect(() => {
    if (!missing || !reportId) return;
    let cancelled = false;
    fetchReport(reportId)
      .then((report) => {
        if (!cancelled && report.workshopId === workshopId) setLinked(report);
      })
      .catch(() => {
        if (!cancelled) setLinked(null);
      });
    return () => {
      cancelled = true;
    };
  }, [missing, reportId, workshopId]);
  return linked && linked.id === reportId ? linked : null;
}

export function FieldVisitReportScreen({ workshopId }: { workshopId: string }) {
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();
  const selectedParam = params.get("r");
  const title = useWorkshopTitle(workshopId);
  const list = useFieldVisitReports(workshopId);
  const linked = useLinkedReport(workshopId, selectedParam, list.items);
  const [making, setMaking] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);

  const items = list.items ?? [];
  const selected = items.find((item) => item.id === selectedParam) ?? linked ?? items[0] ?? null;
  const shown = useReportDetail(selected);

  function select(id: string) {
    router.replace(`${pathname}${buildQuery({ r: id })}`, { scroll: false });
  }

  async function make() {
    if (typeof navigator !== "undefined" && navigator.onLine === false) {
      setProblem(REPORT_COPY.offline);
      return;
    }
    setMaking(true);
    setProblem(null);
    try {
      const report = await makeReport(workshopId, mintKey("fvr"));
      list.add(report);
      select(report.id);
    } catch (error) {
      setProblem(apiErrorMessage(error, REPORT_COPY.makeFailed));
    } finally {
      setMaking(false);
    }
  }

  const makeButton = list.canGenerate ? (
    <button type="button" className="field-button" onClick={() => void make()} disabled={making}>
      {making ? <LoaderCircle className="h-4 w-4 animate-spin motion-reduce:animate-none" aria-hidden /> : <FileText className="h-4 w-4" aria-hidden />}
      {making ? REPORT_COPY.making : items.length ? REPORT_COPY.makeAgain : REPORT_COPY.make}
    </button>
  ) : null;

  let body;
  if (list.failure && list.items === null) {
    body = <ApiErrorState error={list.failure} noun="reports" onRetry={list.retry} />;
  } else if (list.items === null) {
    body = (
      <div role="status" className="panel p-4 text-sm text-ink-500">
        {REPORT_COPY.loading}
      </div>
    );
  } else if (!selected) {
    body = (
      <div className="grid gap-4">
        <EmptyState title={REPORT_COPY.empty} body={REPORT_COPY.description} />
        {makeButton ? <ActionGroup>{makeButton}</ActionGroup> : null}
      </div>
    );
  } else {
    body = (
      <div className="grid gap-5 lg:grid-cols-[minmax(0,1fr)_18rem] lg:items-start">
        <ReportView
          report={selected}
          detail={shown.detail}
          detailFailed={Boolean(shown.failure)}
          onRetryDetail={shown.retry}
          title={title ? `${REPORT_COPY.title} · ${title}` : REPORT_COPY.title}
          gaveUp={list.gaveUp}
          onCheckAgain={list.retry}
        />
        <ReportAttempts
          items={items}
          selectedId={selected.id}
          onSelect={select}
          hasMore={Boolean(list.nextCursor)}
          loadingMore={list.loadingMore}
          moreFailed={Boolean(list.moreFailure)}
          onMore={list.loadMore}
        />
      </div>
    );
  }

  return (
    <>
      <PageHeader
        title={REPORT_COPY.title}
        description={title || undefined}
        icon={<FileText className="h-5 w-5" aria-hidden />}
        actions={selected ? makeButton : null}
      />
      {problem ? (
        <div role="alert" className="mb-4 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {problem}
        </div>
      ) : null}
      {body}
    </>
  );
}
