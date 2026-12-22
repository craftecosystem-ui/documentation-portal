"use client";

import { Download, Share2 } from "lucide-react";

import { ActionGroup } from "@/components/ui/ActionGroup";
import { useToast } from "@/components/ui/Toast";
import { downloadHref, reportPageHref, type FieldVisitReport } from "@/lib/fieldVisitReport/api";
import { REPORT_COPY, downloadLabel } from "@/lib/fieldVisitReport/copy";
import { trackAction } from "@/lib/screens/tracker";
import { copyText } from "@/lib/transcript/clipboard";

async function shareLink(title: string, url: string): Promise<"shared" | "copied" | "failed" | "cancelled"> {
  if (typeof navigator !== "undefined" && typeof navigator.share === "function") {
    try {
      await navigator.share({ title, url });
      return "shared";
    } catch (error) {
      if (error instanceof DOMException && error.name === "AbortError") return "cancelled";
    }
  }
  return (await copyText(url)) ? "copied" : "failed";
}

export function ReportActions({ report, title }: { report: FieldVisitReport; title: string }) {
  const { toast } = useToast();

  async function share() {
    const url = `${window.location.origin}${reportPageHref(report.workshopId, report.id)}`;
    const outcome = await shareLink(title, url);
    if (outcome === "copied") toast({ title: REPORT_COPY.copied, tone: "success" });
    if (outcome === "failed") toast({ title: REPORT_COPY.copyFailed, tone: "error" });
    if (outcome === "shared" || outcome === "copied") trackAction("share");
  }

  return (
    <ActionGroup align="start">
      {report.formats.map((format) => (
        <a
          key={format}
          href={downloadHref(report.id, format)}
          onClick={() => trackAction("download")}
          className={format === "pdf" ? "field-button" : "field-button-secondary"}
        >
          <Download className="h-4 w-4" aria-hidden />
          {downloadLabel(format)}
        </a>
      ))}
      <button type="button" className="field-button-secondary" onClick={() => void share()}>
        <Share2 className="h-4 w-4" aria-hidden />
        {REPORT_COPY.share}
      </button>
    </ActionGroup>
  );
}
