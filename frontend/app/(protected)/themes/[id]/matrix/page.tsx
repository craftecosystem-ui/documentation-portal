"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { LayoutGrid } from "lucide-react";

import { EmptyState } from "@/components/EmptyState";
import { PageHeader } from "@/components/PageHeader";
import { ExportMenu } from "@/components/themes/ExportMenu";
import { ThemeDot } from "@/components/themes/TagCard";
import { apiErrorMessage } from "@/lib/api";
import {
  fetchCodebook,
  fetchMatrix,
  fetchMatrixCell,
  type CodebookDetail,
  type MatrixCell,
  type MatrixQuote,
  type MatrixRow,
  type ThemeMatrix
} from "@/lib/themes/api";

const TAGGED_MAX = 5000;

function rowHref(row: MatrixRow): string | null {
  if (row.interviewId) return `/questionnaire/interviews/${encodeURIComponent(row.interviewId)}`;
  if (row.mediaId) return `/media/${encodeURIComponent(row.mediaId)}`;
  return null;
}

function MatrixCellView({ codebookId, themeId, row, cell }: { codebookId: string; themeId: string; row: string; cell: MatrixCell }) {
  const [all, setAll] = useState<MatrixQuote[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const quotes = all ?? cell.quotes;
  const hidden = cell.accepted - quotes.length;

  async function expand() {
    setBusy(true);
    setFailed(false);
    try {
      setAll((await fetchMatrixCell(codebookId, themeId, row)).quotes);
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="grid gap-1.5">
      {quotes.map((quote) => (
        <p key={quote.tagId} className={`border-l-2 border-line-200 pl-2 text-ink-700 ${all ? "" : "line-clamp-3"}`}>
          {quote.quote}
        </p>
      ))}
      {hidden > 0 ? (
        <button
          type="button"
          className="w-fit text-xs font-medium text-purple-700 underline-offset-2 hover:underline disabled:opacity-60 dark:text-purple-300"
          disabled={busy}
          onClick={() => void expand()}
        >
          {busy ? "Loading…" : failed ? "Couldn't load. Try again" : `Show all ${cell.accepted}`}
        </button>
      ) : null}
    </div>
  );
}

export default function ThemeMatrixPage() {
  const { id } = useParams<{ id: string }>();
  const [codebook, setCodebook] = useState<CodebookDetail | null>(null);
  const [matrix, setMatrix] = useState<ThemeMatrix | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    let cancelled = false;
    setMatrix(null);
    Promise.all([fetchCodebook(id), fetchMatrix(id, null)])
      .then(([book, first]) => {
        if (cancelled) return;
        setCodebook(book);
        setMatrix(first);
        setError(null);
      })
      .catch((err: unknown) => {
        if (!cancelled) setError(apiErrorMessage(err, "Couldn't load the matrix."));
      });
    return () => {
      cancelled = true;
    };
  }, [id, reloadKey]);

  const more = useCallback(async () => {
    if (!matrix?.nextCursor) return;
    setLoadingMore(true);
    try {
      const page = await fetchMatrix(id, matrix.nextCursor);
      setMatrix((current) => (current ? { ...page, rows: [...current.rows, ...page.rows] } : page));
    } catch (err) {
      setError(apiErrorMessage(err, "Couldn't load the matrix."));
    } finally {
      setLoadingMore(false);
    }
  }, [id, matrix]);

  return (
    <>
      <PageHeader
        title={codebook ? `${codebook.title} matrix` : "Theme matrix"}
        description={codebook ? codebook.scopeLabel : undefined}
        icon={<LayoutGrid className="h-5 w-5" aria-hidden />}
        actions={codebook ? <ExportMenu codebook={codebook} /> : undefined}
      />

      {error ? (
        <div role="alert" className="mb-4 flex flex-wrap items-center gap-3 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
          <button type="button" className="field-button-secondary ml-auto" onClick={() => setReloadKey((key) => key + 1)}>
            Try again
          </button>
        </div>
      ) : null}

      {matrix === null && !error ? <div className="panel h-64 animate-pulse bg-surface-50" aria-busy="true" /> : null}

      {matrix && matrix.capped ? (
        <p className="mb-3 rounded-md border border-amber-500 bg-amber-100 px-3 py-2 text-sm text-amber-800">
          Built from the first {TAGGED_MAX.toLocaleString("en-IN")} accepted tags. Export holds the same set.
        </p>
      ) : null}

      {matrix && (matrix.rows.length === 0 || matrix.themes.length === 0) ? (
        <EmptyState
          title="No accepted tags yet"
          body={codebook ? undefined : "Accept suggestions or tag passages to fill the matrix."}
        />
      ) : null}

      {matrix && matrix.rows.length > 0 && matrix.themes.length > 0 ? (
        <div className="panel overflow-x-auto p-0" data-testid="theme-matrix">
          <table className="min-w-full border-collapse text-sm">
            <caption className="sr-only">Accepted tags by interview and theme</caption>
            <thead>
              <tr className="border-b border-line-200 bg-surface-50">
                <th scope="col" className="sticky left-0 z-10 min-w-56 bg-surface-50 px-3 py-3 text-left font-semibold text-ink-900">
                  Interview
                </th>
                {matrix.themes.map((theme) => (
                  <th key={theme.id} scope="col" className="min-w-56 px-3 py-3 text-left align-bottom font-semibold text-ink-900">
                    <span className="inline-flex items-center gap-2">
                      <ThemeDot colour={theme.colour} />
                      <span className={theme.parentId ? "font-medium text-ink-700" : ""}>{theme.name}</span>
                    </span>
                    <span className="mt-0.5 block text-xs font-normal text-ink-500">{theme.total} tagged</span>
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {matrix.rows.map((row) => {
                const href = rowHref(row);
                return (
                  <tr key={row.key} className="border-b border-line-200 align-top last:border-b-0">
                    <th scope="row" className="sticky left-0 z-10 bg-card px-3 py-3 text-left font-normal">
                      {href ? (
                        <Link href={href} className="font-medium text-purple-700 underline-offset-2 hover:underline dark:text-purple-300">
                          {row.title}
                        </Link>
                      ) : (
                        <span className="font-medium text-ink-900">{row.title}</span>
                      )}
                      <span className="mt-0.5 block text-xs text-ink-500">{[row.date, row.artisans.slice(0, 3).join(", ")].filter(Boolean).join(" · ")}</span>
                    </th>
                    {matrix.themes.map((theme) => {
                      const cell = row.cells[theme.id];
                      return (
                        <td key={theme.id} className="px-3 py-3">
                          {cell ? (
                            <MatrixCellView codebookId={id} themeId={theme.id} row={row.key} cell={cell} />
                          ) : (
                            <span className="text-ink-300" aria-label="None">
                              —
                            </span>
                          )}
                        </td>
                      );
                    })}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      ) : null}

      {matrix && matrix.rows.length > 0 ? (
        <div className="mt-4 grid justify-items-center gap-2 text-sm text-ink-500">
          <span>
            {matrix.rows.length} of {matrix.rowCount} interviews
          </span>
          {matrix.nextCursor ? (
            <button type="button" className="field-button-secondary" disabled={loadingMore} onClick={() => void more()}>
              {loadingMore ? "Loading…" : "Show more"}
            </button>
          ) : null}
        </div>
      ) : null}
    </>
  );
}
