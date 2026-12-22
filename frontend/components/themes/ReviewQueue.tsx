"use client";

import { useCallback, useEffect, useState } from "react";
import { Check, X } from "lucide-react";

import { EmptyState } from "@/components/EmptyState";
import { ActionGroup } from "@/components/ui/ActionGroup";
import { apiErrorMessage } from "@/lib/api";
import { trackAction } from "@/lib/screens/tracker";
import { decideTag, listTags, type ThemeTag } from "@/lib/themes/api";

import { TagCard } from "./TagCard";

export function ReviewQueue({ codebookId, reloadKey, onDecided }: { codebookId: string; reloadKey: number; onDecided: () => void }) {
  const [items, setItems] = useState<ThemeTag[] | null>(null);
  const [cursor, setCursor] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    setItems(null);
    listTags({ codebookId, status: "SUGGESTED" })
      .then((page) => {
        if (cancelled) return;
        setItems(page.items);
        setCursor(page.nextCursor);
        setError(null);
      })
      .catch((err: unknown) => {
        if (!cancelled) setError(apiErrorMessage(err, "Couldn't load the suggestions."));
      });
    return () => {
      cancelled = true;
    };
  }, [codebookId, reloadKey]);

  const more = useCallback(async () => {
    if (!cursor) return;
    setLoadingMore(true);
    try {
      const page = await listTags({ codebookId, status: "SUGGESTED", cursor });
      setItems((current) => [...(current ?? []), ...page.items]);
      setCursor(page.nextCursor);
    } catch (err) {
      setError(apiErrorMessage(err, "Couldn't load the suggestions."));
    } finally {
      setLoadingMore(false);
    }
  }, [codebookId, cursor]);

  async function decide(tag: ThemeTag, decision: "ACCEPT" | "REJECT") {
    setBusyId(tag.id);
    setError(null);
    try {
      await decideTag(tag.id, decision);
      trackAction(decision === "ACCEPT" ? "approve" : "reject");
      setItems((current) => (current ? current.filter((item) => item.id !== tag.id) : current));
      onDecided();
    } catch (err) {
      setError(apiErrorMessage(err, "Couldn't save the decision. Try again."));
    } finally {
      setBusyId(null);
    }
  }

  return (
    <div className="grid gap-3">
      {error ? (
        <p role="alert" className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </p>
      ) : null}
      {items === null && !error ? <div className="panel h-28 animate-pulse bg-surface-50" aria-busy="true" /> : null}
      {items && items.length === 0 ? <EmptyState title="Nothing to review" body="Suggested tags appear here." /> : null}
      {items?.map((tag) => (
        <TagCard
          key={tag.id}
          tag={tag}
          actions={
            <ActionGroup>
              <button
                type="button"
                className="field-button-secondary"
                disabled={busyId === tag.id}
                onClick={() => void decide(tag, "REJECT")}
                data-testid="tag-reject"
              >
                <X className="h-4 w-4" aria-hidden />
                Reject
              </button>
              <button
                type="button"
                className="field-button"
                disabled={busyId === tag.id}
                onClick={() => void decide(tag, "ACCEPT")}
                data-testid="tag-accept"
              >
                <Check className="h-4 w-4" aria-hidden />
                Accept
              </button>
            </ActionGroup>
          }
        />
      ))}
      {cursor ? (
        <div className="flex justify-center">
          <button type="button" className="field-button-secondary" disabled={loadingMore} onClick={() => void more()}>
            {loadingMore ? "Loading…" : "Show more"}
          </button>
        </div>
      ) : null}
    </div>
  );
}
