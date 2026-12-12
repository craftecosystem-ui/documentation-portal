import type { ExportInput } from "@/lib/naming";

export async function deferredExportFilename(entity: string, what: string, ext: string, opts?: ExportInput): Promise<string> {
  const { exportFilename } = await import("@/lib/naming");
  return exportFilename(entity, what, ext, opts);
}
