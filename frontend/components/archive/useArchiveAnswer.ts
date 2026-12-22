"use client";

import { useCallback, useEffect, useRef, useState } from "react";

import { ApiError } from "@/lib/api";
import {
  ARCHIVE_POLL_LIMIT_MS,
  ARCHIVE_POLL_MS,
  fetchArchiveAnswer,
  isPending,
  type ArchiveAnswer
} from "@/lib/archive/api";

const RETRY_FIRST_MS = 3000;
const RETRY_MAX_MS = 30000;

function isFinal(error: unknown): boolean {
  return error instanceof ApiError && error.status >= 400 && error.status < 500 && error.status !== 408 && error.status !== 429;
}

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
    let backoff = RETRY_FIRST_MS;
    startedAt.current = Date.now();
    setGaveUp(false);

    const timeUp = () => Date.now() - startedAt.current >= ARCHIVE_POLL_LIMIT_MS;

    const load = (delay: number) => {
      timer = window.setTimeout(() => {
        fetchArchiveAnswer(id)
          .then((next) => {
            if (cancelled) return;
            backoff = RETRY_FIRST_MS;
            setAnswer(next);
            setFailure(null);
            if (!isPending(next)) return;
            if (timeUp()) setGaveUp(true);
            else load(ARCHIVE_POLL_MS);
          })
          .catch((error: unknown) => {
            if (cancelled) return;
            if (isFinal(error) || timeUp()) {
              setFailure(error ?? new Error("load failed"));
              setGaveUp(true);
              return;
            }
            load(backoff);
            backoff = Math.min(backoff * 2, RETRY_MAX_MS);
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
