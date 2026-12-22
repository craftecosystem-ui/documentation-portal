"use client";

import dynamic from "next/dynamic";
import { useState } from "react";
import { Play } from "lucide-react";

import { PreviewDialog } from "@/components/dataExplorer/PreviewDialog";
import type { TreeEntry } from "@/lib/dataExplorer/contract";
import type { DownloadRequest } from "@/lib/dataExplorer/downloads";
import type { RecordingCard } from "@/lib/themes/api";

const TakeDownloads = dynamic(() => import("@/components/questionnaire/TakeDownloads"), { ssr: false });

function entryOf(recording: RecordingCard): TreeEntry {
  return {
    name: recording.title || "Recording",
    path: `media:${recording.mediaId}`,
    kind: "file",
    mediaId: recording.mediaId,
    mediaType: recording.mediaType ?? undefined,
    transcriptAvailable: true
  };
}

export function RecordingAt({ recording, startMs, label }: { recording: RecordingCard; startMs: number | null; label: string }) {
  const [opened, setOpened] = useState<TreeEntry | null>(null);
  const [requests, setRequests] = useState<DownloadRequest[]>([]);
  const entry = entryOf(recording);
  return (
    <>
      <button
        type="button"
        onClick={() => setOpened(entry)}
        className="inline-flex items-center gap-1 font-medium text-purple-700 underline-offset-2 hover:underline dark:text-purple-300"
        data-testid="tag-recording"
      >
        <Play className="h-3 w-3" aria-hidden />
        {label}
      </button>
      {opened ? (
        <PreviewDialog
          entry={opened}
          siblings={[entry]}
          onNavigate={setOpened}
          onClose={() => setOpened(null)}
          recordHref={`/media/${encodeURIComponent(recording.mediaId)}`}
          recordName={entry.name}
          startMs={startMs ?? 0}
          onDownload={(request) => setRequests((current) => [...current, request])}
        />
      ) : null}
      {requests.length ? <TakeDownloads requests={requests} /> : null}
    </>
  );
}
