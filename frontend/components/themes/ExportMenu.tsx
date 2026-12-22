"use client";

import { useRef, useState } from "react";
import { Download, Loader2 } from "lucide-react";

import { AnchoredPopover } from "@/components/ui/AnchoredPopover";
import { useToast } from "@/components/ui/Toast";
import { apiErrorMessage } from "@/lib/api";
import { exportCodebook, type CodebookOut, type ExportFormat } from "@/lib/themes/api";

const FORMATS: { format: ExportFormat; label: string }[] = [
  { format: "xlsx", label: "Excel (.xlsx)" },
  { format: "csv", label: "CSV (.csv)" }
];

export function ExportMenu({ codebook }: { codebook: Pick<CodebookOut, "id" | "title" | "scope"> }) {
  const anchorRef = useRef<HTMLButtonElement | null>(null);
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const { toast } = useToast();

  async function run(format: ExportFormat) {
    setOpen(false);
    setBusy(true);
    try {
      const file = await exportCodebook(codebook, format);
      const description = file.cappedAt
        ? `${file.fileName} holds the first ${file.cappedAt.toLocaleString("en-IN")} accepted tags.`
        : file.fileName;
      toast({ title: "Downloaded", description, tone: "success" });
    } catch (err) {
      toast({ title: apiErrorMessage(err, "The download didn't finish. Try again."), tone: "error" });
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <button
        ref={anchorRef}
        type="button"
        className="field-button-secondary"
        aria-haspopup="menu"
        aria-expanded={open}
        disabled={busy}
        onClick={() => setOpen((value) => !value)}
        data-testid="themes-export"
      >
        {busy ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden /> : <Download className="h-4 w-4" aria-hidden />}
        Export
      </button>
      <AnchoredPopover open={open} onClose={() => setOpen(false)} anchorRef={anchorRef} label="Export" restoreFocusRef={anchorRef}>
        <div role="menu" className="grid min-w-44 gap-1 p-1">
          {FORMATS.map((item) => (
            <button
              key={item.format}
              type="button"
              role="menuitem"
              className="rounded-md px-3 py-2 text-left text-sm text-ink-900 transition hover:bg-purple-50 dark:hover:bg-purple-950/40"
              onClick={() => void run(item.format)}
            >
              {item.label}
            </button>
          ))}
        </div>
      </AnchoredPopover>
    </>
  );
}
