"use client";

import { useCallback, useEffect, useRef, useState } from "react";

import {
  REPORT_POLL_FAILURES_MAX,
  REPORT_POLL_LIMIT_MS,
  REPORT_POLL_MS,
  fetchReport,
  fetchReports,
  isPending,
  pollBackoff,
  type FieldVisitReport
} from "@/lib/fieldVisitReport/api";

export type ReportList = {
  items: FieldVisitReport[] | null;
  nextCursor: string | null;
  canGenerate: boolean;
  failure: unknown;
  moreFailure: unknown;
  loadingMore: boolean;
  gaveUp: boolean;
  add: (report: FieldVisitReport) => void;
  loadMore: () => void;
  retry: () => void;
};

function merge(fresh: FieldVisitReport[], current: FieldVisitReport[] | null): FieldVisitReport[] {
  const seen = new Set(fresh.map((item) => item.id));
  return [...fresh, ...(current ?? []).filter((item) => !seen.has(item.id))];
}

export function useFieldVisitReports(workshopId: string): ReportList {
  const [items, setItems] = useState<FieldVisitReport[] | null>(null);
  const [nextCursor, setNextCursor] = useState<string | null>(null);
  const [canGenerate, setCanGenerate] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [moreFailure, setMoreFailure] = useState<unknown>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [gaveUp, setGaveUp] = useState(false);
  const [round, setRound] = useState(0);
  const generation = useRef(0);
  const startedAt = useRef(0);
  const pagedOn = useRef(false);
  const latest = useRef<FieldVisitReport[] | null>(null);

  useEffect(() => {
    latest.current = items;
  }, [items]);

  useEffect(() => {
    const mine = ++generation.current;
    let timer: number | undefined;
    let failures = 0;
    startedAt.current = Date.now();
    setGaveUp(false);

    const load = (delay: number) => {
      timer = window.setTimeout(() => {
        fetchReports(workshopId)
          .then((page) => {
            if (generation.current !== mine) return;
            setItems((current) => merge(page.items, current));
            if (!pagedOn.current) setNextCursor(page.nextCursor);
            setCanGenerate(page.canGenerate);
            setFailure(null);
            failures = 0;
            if (!page.items.some(isPending)) return;
            if (Date.now() - startedAt.current >= REPORT_POLL_LIMIT_MS) setGaveUp(true);
            else load(REPORT_POLL_MS);
          })
          .catch((error: unknown) => {
            if (generation.current !== mine) return;
            setFailure(error ?? new Error("load failed"));
            if (!(latest.current ?? []).some(isPending)) return;
            failures += 1;
            const late = Date.now() - startedAt.current >= REPORT_POLL_LIMIT_MS;
            if (late || failures >= REPORT_POLL_FAILURES_MAX) setGaveUp(true);
            else load(pollBackoff(failures));
          });
      }, delay);
    };

    load(round === 0 ? 0 : REPORT_POLL_MS);
    return () => {
      generation.current += 1;
      window.clearTimeout(timer);
    };
  }, [workshopId, round]);

  const add = useCallback((report: FieldVisitReport) => {
    setItems((current) => merge([report], current));
    setRound((value) => value + 1);
  }, []);

  const loadMore = useCallback(() => {
    if (!nextCursor || loadingMore) return;
    const mine = generation.current;
    setLoadingMore(true);
    setMoreFailure(null);
    fetchReports(workshopId, nextCursor)
      .then((page) => {
        if (generation.current !== mine) return;
        pagedOn.current = true;
        setItems((current) => [...(current ?? []), ...page.items.filter((item) => !(current ?? []).some((c) => c.id === item.id))]);
        setNextCursor(page.nextCursor);
      })
      .catch((error: unknown) => {
        if (generation.current === mine) setMoreFailure(error ?? new Error("load failed"));
      })
      .finally(() => {
        if (generation.current === mine) setLoadingMore(false);
      });
  }, [workshopId, nextCursor, loadingMore]);

  const retry = useCallback(() => {
    setFailure(null);
    setRound((value) => value + 1);
  }, []);

  return { items, nextCursor, canGenerate, failure, moreFailure, loadingMore, gaveUp, add, loadMore, retry };
}

export function useReportDetail(report: FieldVisitReport | null): { detail: FieldVisitReport | null; failure: unknown; retry: () => void } {
  const [detail, setDetail] = useState<FieldVisitReport | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const [round, setRound] = useState(0);
  const id = report?.id ?? null;
  const ready = report?.status === "DONE";
  const finishedAt = report?.finishedAt ?? null;

  useEffect(() => {
    if (!id || !ready) return;
    let cancelled = false;
    fetchReport(id)
      .then((next) => {
        if (!cancelled) {
          setDetail(next);
          setFailure(null);
        }
      })
      .catch((error: unknown) => {
        if (!cancelled) setFailure(error ?? new Error("load failed"));
      });
    return () => {
      cancelled = true;
    };
  }, [id, ready, finishedAt, round]);

  const retry = useCallback(() => {
    setFailure(null);
    setRound((value) => value + 1);
  }, []);

  return { detail: detail && detail.id === id ? detail : null, failure: detail && detail.id === id ? null : failure, retry };
}
