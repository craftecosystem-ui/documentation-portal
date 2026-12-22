"use client";

import { useCallback, useEffect, useRef, useState } from "react";

import {
  ARCHIVE_POLL_LIMIT_MS,
  ARCHIVE_POLL_MS,
  fetchArchiveAnswer,
  isPending,
  type ArchiveAnswer
} from "@/lib/archive/api";

export type ArchiveAnswerState = {
  answer: ArchiveAnswer | null;
  failure: unknown;
  waiting: boolean;
  gaveUp: boolean;
  replace: (next: ArchiveAnswer) => void;
  retry: () => void;
};

export function useArchiveAnswer(id: string | null, initial: ArchiveAnswer | null = null): ArchiveAnswerState {
  const [answer, setAnswer] = useState<ArchiveAnswer | null>(initial && initial.id === id ? initial : null);
  const [failure, setFailure] = useState<unknown>(null);
  const [gaveUp, setGaveUp] = useState(false);
  const [round, setRound] = useState(0);
  const startedAt = useRef(0);

  useEffect(() => {
    if (!id) return;
    let cancelled = false;
    let timer: number | undefined;
    startedAt.current = Date.now();
    setGaveUp(false);

    const load = (delay: number) => {
      timer = window.setTimeout(() => {
        fetchArchiveAnswer(id)
          .then((next) => {
            if (cancelled) return;
            setAnswer(next);
            setFailure(null);
            if (!isPending(next)) return;
            if (Date.now() - startedAt.current >= ARCHIVE_POLL_LIMIT_MS) setGaveUp(true);
            else load(ARCHIVE_POLL_MS);
          })
          .catch((error: unknown) => {
            if (!cancelled) setFailure(error ?? new Error("load failed"));
          });
      }, delay);
    };

    const seeded = initial && initial.id === id ? initial : null;
    if (seeded && !isPending(seeded) && round === 0) return;
    load(seeded ? ARCHIVE_POLL_MS : 0);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [id, round, initial]);

  const replace = useCallback((next: ArchiveAnswer) => setAnswer(next), []);
  const retry = useCallback(() => {
    setFailure(null);
    setRound((value) => value + 1);
  }, []);

  const shown = answer && answer.id === id ? answer : null;
  return { answer: shown, failure, waiting: Boolean(shown && isPending(shown)), gaveUp, replace, retry };
}
