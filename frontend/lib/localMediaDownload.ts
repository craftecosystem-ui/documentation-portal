import { saveBlobToDevice, saveUrlToDevice } from "@/lib/saveToDevice";
import { extensionForMimeType, localMediaFallbackName, namedLocalMediaFileName } from "@/lib/localMediaName";
import { recordingFilename } from "@/lib/naming";
import { trackAction } from "@/lib/screens/tracker";

export { extensionForMimeType, fileStamp } from "@/lib/localMediaName";

export function localMediaFileName(name: string | null | undefined, mimeType: string | null | undefined, now: Date): string {
  const named = namedLocalMediaFileName(name, mimeType);
  if (named !== null) return named;
  const extension = extensionForMimeType(mimeType);
  const base = (mimeType ?? "").trim().toLowerCase();
  const what = base.startsWith("audio/") ? "Recording" : base.startsWith("video/") ? "Video" : base.startsWith("image/") ? "Photo" : "File";
  return recordingFilename(null, extension, { capturedAt: now, what });
}

export function downloadLocalMedia(source: Blob, name?: string | null, now: Date = new Date()): string {
  const fileName = localMediaFileName(localMediaFallbackName(source, name), source.type, now);
  saveBlobToDevice(source, fileName);
  trackAction("download");
  return fileName;
}

export async function downloadUploadedMedia(url: string, name: string | null | undefined, mimeType?: string | null): Promise<void> {
  const fileName = localMediaFileName(name, mimeType, new Date());
  try {
    const response = await fetch(url);
    if (!response.ok) throw new Error("The file couldn’t be downloaded.");
    saveBlobToDevice(await response.blob(), fileName);
    trackAction("download");
  } catch {
    saveUrlToDevice(url, fileName, { newTab: true });
  }
}
