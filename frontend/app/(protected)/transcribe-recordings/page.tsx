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
  const saved = useCallback(() => setFresh((count) => count + 1), []);
  return (
    <UploadsProvider>
      <PageHeader
        title="Transcribe recordings"
        description="For recordings that belong to no record. They stay on this page and appear nowhere else, unless you link them to a record."
        icon={<AudioLines className="h-5 w-5" aria-hidden />}
      />
      <AddRecordings onSaved={saved} />
      <RecordingsList fresh={fresh} />
      <UploadTray />
    </UploadsProvider>
  );
}
