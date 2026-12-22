"use client";

import dynamic from "next/dynamic";
import { useMemo, useState } from "react";
import { Play } from "lucide-react";

import { PreviewDialog } from "@/components/dataExplorer/PreviewDialog";
import type { ArchiveCitation } from "@/lib/archive/api";
import { ASK_COPY, clock } from "@/lib/archive/copy";
import type { TreeEntry } from "@/lib/dataExplorer/contract";
import type { DownloadRequest } from "@/lib/dataExplorer/downloads";

const TakeDownloads = dynamic(() => import("@/components/questionnaire/TakeDownloads"), { ssr: false });

type Opened = { entry: TreeEntry; startMs: number };

function entryOf(citation: ArchiveCitation): TreeEntry {
  return {
    name: citation.recording.title || "Recording",
    path: `media:${citation.mediaId}`,
    kind: "file",
    mediaId: citation.mediaId,
    mediaType: citation.recording.mediaType ?? undefined,
    transcriptAvailable: true
  };
}

export function ArchiveCitations({ citations }: { citations: ArchiveCitation[] }) {
  const [opened, setOpened] = useState<Opened | null>(null);
  const [requests, setRequests] = useState<DownloadRequest[]>([]);
  const siblings = useMemo(() => {
    const seen = new Map<string, TreeEntry>();
    for (const citation of citations) if (!seen.has(citation.mediaId)) seen.set(citation.mediaId, entryOf(citation));
    return [...seen.values()];
  }, [citations]);

  if (!citations.length) return null;

  return (
    <section aria-label={ASK_COPY.sources} className="grid gap-2">
      <h3 className="field-label">{ASK_COPY.sources}</h3>
      <ol className="grid gap-2">
        {citations.map((citation, index) => (
          <li key={`${citation.turnId}-${index}`}>
            <button
              type="button"
              onClick={() => setOpened({ entry: entryOf(citation), startMs: citation.startMs })}
              className="group grid w-full gap-1.5 rounded-lg border border-line-200 bg-card p-3 text-left transition hover:border-purple-300 hover:bg-purple-50/40 dark:hover:bg-purple-950/20"
            >
              {citation.quote ? <span className="text-sm leading-6 text-ink-900">“{citation.quote}”</span> : null}
              <span className="flex min-w-0 items-center gap-2 text-xs text-ink-500">
                <span className="inline-flex shrink-0 items-center gap-1 font-semibold tabular-nums text-purple-700 dark:text-purple-300">
                  <Play className="h-3 w-3" aria-hidden />
                  {clock(citation.startMs)}
                </span>
                <span className="truncate">{citation.recording.title}</span>
                {citation.recording.recorded ? <span className="shrink-0">· {citation.recording.recorded}</span> : null}
              </span>
            </button>
          </li>
        ))}
      </ol>
      <PreviewDialog
        entry={opened?.entry ?? null}
        siblings={siblings}
        onNavigate={(entry) => setOpened({ entry, startMs: 0 })}
        onClose={() => setOpened(null)}
        recordHref={opened?.entry.mediaId ? `/media/${encodeURIComponent(opened.entry.mediaId)}` : null}
        recordName={opened?.entry.name ?? null}
        startMs={opened?.startMs ?? null}
        onDownload={(request) => setRequests((current) => [...current, request])}
      />
      {requests.length ? <TakeDownloads requests={requests} /> : null}
    </section>
  );
}
