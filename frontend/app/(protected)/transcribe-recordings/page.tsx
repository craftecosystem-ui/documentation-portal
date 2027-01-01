"use client";

import { useCallback, useState } from "react";
import { AudioLines } from "lucide-react";

import { UploadTray } from "@/components/media/UploadTray";
import { PageHeader } from "@/components/PageHeader";
import { AddRecordings } from "@/components/recordings/AddRecordings";
import { RecordingsList } from "@/components/recordings/RecordingsList";
import { UploadsProvider } from "@/lib/uploads";

export default function TranscribeRecordingsPage() {
  const [fresh, setFresh] = useState(0);
  const [selecting, setSelecting] = useState(false);
  const saved = useCallback(() => setFresh((count) => count + 1), []);
  return (
    <UploadsProvider>
      <PageHeader
        title="Transcribe recordings"
        description="For recordings that belong to no record. They appear nowhere else until you link them to one."
        icon={<AudioLines className="h-5 w-5" aria-hidden />}
      />
      <AddRecordings onSaved={saved} selecting={selecting} />
      <RecordingsList fresh={fresh} onSelecting={setSelecting} />
      {selecting ? null : <UploadTray />}
    </UploadsProvider>
  );
}
