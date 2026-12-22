"use client";

import { Suspense, useCallback, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Plus, Tags, X } from "lucide-react";

import { EmptyState } from "@/components/EmptyState";
import { PageHeader } from "@/components/PageHeader";
import { SearchInput } from "@/components/SearchInput";
import { NewCodebookDialog } from "@/components/themes/NewCodebookDialog";
import { Toggle } from "@/components/ui/Toggle";
import { apiErrorMessage } from "@/lib/api";
import { listCodebooks, type CodebookList, type ThemeScopeKind } from "@/lib/themes/api";

const SCOPED: readonly string[] = ["WORKSHOP", "DESIGN_WORKSHOP", "CRAFT"];

export default function ThemesPage() {
  return (
    <Suspense fallback={<div className="panel h-40 animate-pulse bg-surface-50" aria-busy="true" />}>
      <ThemesList />
    </Suspense>
  );
}

function ThemesList() {
  const router = useRouter();
  const params = useSearchParams();
  const scopeParam = params.get("scope") ?? "";
  const scopeId = params.get("scopeId") ?? "";
  const scope = SCOPED.includes(scopeParam) && scopeId ? (scopeParam as ThemeScopeKind) : null;
  const scopeLabel = scope ? params.get("label") ?? "" : "";
  const preset = useMemo(() => (scope ? { scope, scopeId, label: scopeLabel } : null), [scope, scopeId, scopeLabel]);
  const [archived, setArchived] = useState(false);
  const [query, setQuery] = useState("");
  const [term, setTerm] = useState("");
  const [list, setList] = useState<CodebookList | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [creating, setCreating] = useState(false);
  const [reloadKey, setReloadKey] = useState(0);
  const [loadingMore, setLoadingMore] = useState(false);

  useEffect(() => {
    const timer = window.setTimeout(() => setTerm(query.trim()), 250);
    return () => window.clearTimeout(timer);
  }, [query]);

  useEffect(() => {
    let cancelled = false;
    setList(null);
    listCodebooks(archived, term, scope ? { scope, scopeId } : null)
      .then((next) => {
        if (cancelled) return;
        setList(next);
        setError(null);
      })
      .catch((err: unknown) => {
        if (!cancelled) setError(apiErrorMessage(err, "Couldn't load the codebooks."));
      });
    return () => {
      cancelled = true;
    };
  }, [archived, term, scope, scopeId, reloadKey]);

  const retry = useCallback(() => setReloadKey((key) => key + 1), []);
  const items = list?.items ?? null;
  const cursor = list?.nextCursor ?? null;

  const more = useCallback(async () => {
    if (!cursor) return;
    setLoadingMore(true);
    try {
      const page = await listCodebooks(archived, term, scope ? { scope, scopeId } : null, cursor);
      setList((current) => (current ? { ...page, items: [...current.items, ...page.items] } : page));
      setError(null);
    } catch (err) {
      setError(apiErrorMessage(err, "Couldn't load the codebooks."));
    } finally {
      setLoadingMore(false);
    }
  }, [archived, term, scope, scopeId, cursor]);

  return (
    <>
      <PageHeader
        title="Themes"
        description="Codebooks for tagging passages and answers across interviews."
        icon={<Tags className="h-5 w-5" aria-hidden />}
        actions={
          <button type="button" className="field-button" onClick={() => setCreating(true)} disabled={!list} data-testid="codebook-new">
            <Plus className="h-4 w-4" aria-hidden />
            New codebook
          </button>
        }
      />

      <div className="mb-4 grid gap-3 sm:grid-cols-[minmax(0,24rem)_auto] sm:items-center">
        <SearchInput value={query} onChange={setQuery} placeholder="Search codebooks" />
        <Toggle label="Show archived" checked={archived} onChange={setArchived} />
      </div>

      {scope ? (
        <div className="mb-4 flex flex-wrap items-center gap-2">
          <span className="inline-flex min-h-9 items-center gap-2 rounded-full border border-purple-300 bg-purple-50 pl-3 pr-1 text-sm text-purple-800 dark:bg-purple-950/40 dark:text-purple-200">
            {scopeLabel || items?.[0]?.scopeLabel || list?.scopes.find((item) => item.kind === scope)?.label}
            <button
              type="button"
              className="grid h-7 w-7 place-items-center rounded-full hover:bg-purple-100 dark:hover:bg-purple-900/40"
              aria-label="Show every codebook"
              onClick={() => router.replace("/themes")}
            >
              <X className="h-3.5 w-3.5" aria-hidden />
            </button>
          </span>
        </div>
      ) : null}

      {error ? (
        <div role="alert" className="mb-4 flex flex-wrap items-center gap-3 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
          <button type="button" className="field-button-secondary ml-auto" onClick={list ? () => void more() : retry}>
            Try again
          </button>
        </div>
      ) : null}

      {items === null && !error ? (
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3" aria-busy="true">
          {[0, 1, 2].map((key) => (
            <div key={key} className="panel h-32 animate-pulse bg-surface-50" />
          ))}
        </div>
      ) : null}

      {items && items.length === 0 ? (
        <EmptyState
          title={term ? "No codebooks match" : archived ? "No codebooks" : scope ? "No codebook here yet" : "No codebooks yet"}
          body={term || archived ? undefined : "Create one to start tagging."}
        />
      ) : null}

      {items && items.length ? (
        <ul className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3" data-testid="codebook-list">
          {items.map((codebook) => (
            <li key={codebook.id}>
              <Link
                href={`/themes/${codebook.id}`}
                className="panel flex h-full flex-col gap-2 p-4 transition hover:border-purple-300"
              >
                <span className="text-xs font-medium uppercase tracking-wide text-ink-500">{codebook.scopeLabel}</span>
                <span className="font-display text-lg font-semibold text-ink-900">{codebook.title}</span>
                {codebook.description ? <span className="line-clamp-2 text-sm text-ink-700">{codebook.description}</span> : null}
                <span className="mt-auto flex flex-wrap items-center gap-2 text-sm text-ink-500">
                  <span>{codebook.themeCount === 1 ? "1 theme" : `${codebook.themeCount} themes`}</span>
                  {codebook.archived ? (
                    <span className="rounded-full border border-line-200 px-2 py-0.5 text-xs">Archived</span>
                  ) : null}
                </span>
              </Link>
            </li>
          ))}
        </ul>
      ) : null}

      {cursor ? (
        <div className="mt-4 flex justify-center">
          <button type="button" className="field-button-secondary" disabled={loadingMore} onClick={() => void more()}>
            {loadingMore ? "Loading…" : "Show more"}
          </button>
        </div>
      ) : null}

      <NewCodebookDialog
        open={creating}
        scopes={list?.scopes ?? []}
        preset={preset}
        onClose={() => setCreating(false)}
        onCreated={(codebook) => {
          setCreating(false);
          router.push(`/themes/${codebook.id}`);
        }}
      />
    </>
  );
}
