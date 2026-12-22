"use client";

import { useEffect, useState } from "react";

import { fetchSuggestionRun, POLL_LIMIT_MS, POLL_MS, runSettled, type SuggestionRun } from "@/lib/themes/api";

export type RunWatch = { run: SuggestionRun | null; stalled: boolean };

export function useSuggestionRun(initial: SuggestionRun | null, onSettled: () => void): RunWatch {
  const [run, setRun] = useState<SuggestionRun | null>(initial);
  const [stalled, setStalled] = useState(false);

  useEffect(() => {
    setRun(initial);
    setStalled(false);
  }, [initial]);

  const runId = run && !runSettled(run) ? run.id : null;

  useEffect(() => {
    if (!runId) return;
    let cancelled = false;
    const started = Date.now();
    const timer = window.setInterval(() => {
      if (Date.now() - started > POLL_LIMIT_MS) {
        window.clearInterval(timer);
        setStalled(true);
        return;
      }
      fetchSuggestionRun(runId)
        .then((next) => {
          if (cancelled) return;
          setRun(next);
          if (runSettled(next)) {
            window.clearInterval(timer);
            onSettled();
          }
        })
        .catch(() => undefined);
    }, POLL_MS);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [runId, onSettled]);

  return { run, stalled };
}
