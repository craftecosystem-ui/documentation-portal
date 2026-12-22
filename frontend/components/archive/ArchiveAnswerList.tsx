"use client";

import Link from "next/link";
import { useCallback, useEffect, useRef, useState } from "react";
import { ChevronRight, LoaderCircle, Users } from "lucide-react";

import { ApiErrorState } from "@/components/DeadEnd";
import { EmptyState } from "@/components/EmptyState";
import { ActionGroup } from "@/components/ui/ActionGroup";
import {
  answerHref,
  fetchArchiveAnswers,
  isPending,
  type ArchiveAnswer,
  type ArchiveScopeKind
} from "@/lib/archive/api";
import { ASK_COPY, moreLine } from "@/lib/archive/copy";
import { formatDate } from "@/lib/format";

const PAGE = 20;

type Loaded = { items: ArchiveAnswer[]; nextCursor: string | null; total: number; capped: boolean };

export function ArchiveAnswerList({
  scopeKind,
  scopeId,
  limit = PAGE,
  allHref,
  refreshKey = 0
}: {
  scopeKind?: ArchiveScopeKind | null;
  scopeId?: string | null;
  limit?: number;
  allHref?: string | null;
  refreshKey?: number;
}) {
  const [loaded, setLoaded] = useState<Loaded | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const [more, setMore] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const generation = useRef(0);

  useEffect(() => {
    const mine = ++generation.current;
    setLoaded(null);
    setFailure(null);
    fetchArchiveAnswers({ scopeKind, scopeId, limit })
      .then((page) => {
        if (generation.current === mine) setLoaded(page);
      })
      .catch((error: unknown) => {
        if (generation.current === mine) setFailure(error ?? new Error("load failed"));
      });
  }, [scopeKind, scopeId, limit, attempt, refreshKey]);

  const loadMore = useCallback(async () => {
    if (!loaded?.nextCursor) return;
    const mine = generation.current;
    setMore(true);
    try {
      const page = await fetchArchiveAnswers({ scopeKind, scopeId, limit, cursor: loaded.nextCursor });
      if (generation.current !== mine) return;
      setLoaded((current) => (current ? { ...page, items: [...current.items, ...page.items] } : page));
    } catch (error) {
      if (generation.current === mine) setFailure(error ?? new Error("load failed"));
    } finally {
      if (generation.current === mine) setMore(false);
    }
  }, [loaded, scopeKind, scopeId, limit]);

  if (failure && !loaded) return <ApiErrorState error={failure} noun="answers" onRetry={() => setAttempt((value) => value + 1)} />;
  if (!loaded) {
    return (
      <div role="status" className="flex items-center gap-2 p-4 text-sm text-ink-500">
        <LoaderCircle className="h-4 w-4 animate-spin motion-reduce:animate-none" aria-hidden />
        {ASK_COPY.loading}
      </div>
    );
  }
  if (!loaded.items.length) return <EmptyState title={ASK_COPY.empty} />;

  const shown = loaded.items.length;
  const pagedHere = !allHref;

  return (
    <div className="grid gap-3">
      <ul className="grid gap-2">
        {loaded.items.map((item) => (
          <li key={item.id}>
            <Link
              href={answerHref(item.id)}
              className="group flex items-start gap-3 rounded-lg border border-line-200 bg-card p-4 transition hover:border-purple-300"
            >
              <span className="grid min-w-0 flex-1 gap-1">
                <span className="font-medium leading-snug text-ink-900">{item.question}</span>
                <span className="line-clamp-2 text-sm leading-6 text-ink-700">
                  {isPending(item) ? ASK_COPY.queued : item.status === "FAILED" ? ASK_COPY.failed : item.answer}
                </span>
                <span className="flex flex-wrap items-center gap-x-2 text-xs text-ink-500">
                  <span>{item.scope.label}</span>
                  {item.askedAt ? <span>· {formatDate(item.askedAt)}</span> : null}
                  {!item.mine && item.askedBy.name ? <span>· {item.askedBy.name}</span> : null}
                  {item.mine && item.shared ? (
                    <span className="inline-flex items-center gap-1">
                      · <Users className="h-3 w-3" aria-hidden /> {ASK_COPY.shared}
                    </span>
                  ) : null}
                </span>
              </span>
              <ChevronRight className="mt-1 h-4 w-4 shrink-0 text-ink-300 transition group-hover:text-purple-700" aria-hidden />
            </Link>
          </li>
        ))}
      </ul>
      {loaded.total > shown || loaded.nextCursor ? (
        <div className="grid justify-items-center gap-2 text-sm text-ink-500">
          <span>{moreLine(shown, loaded.total)}</span>
          {pagedHere && loaded.nextCursor ? (
            <ActionGroup>
              <button type="button" className="field-button-secondary" disabled={more} onClick={() => void loadMore()}>
                {ASK_COPY.showMore}
              </button>
            </ActionGroup>
          ) : null}
          {allHref ? (
            <ActionGroup>
              <Link className="field-button-secondary" href={allHref}>
                {ASK_COPY.showAll(loaded.total)}
              </Link>
            </ActionGroup>
          ) : null}
        </div>
      ) : null}
      {loaded.capped ? <p className="text-center text-xs text-ink-500">{ASK_COPY.capped}</p> : null}
      {failure && loaded ? (
        <p role="alert" className="text-center text-sm text-red-800 dark:text-red-300">
          {ASK_COPY.loadFailed}
        </p>
      ) : null}
    </div>
  );
}
