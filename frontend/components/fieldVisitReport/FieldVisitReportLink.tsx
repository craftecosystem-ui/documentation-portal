"use client";

import Link from "next/link";
import { FileText } from "lucide-react";

import { ActionGroup } from "@/components/ui/ActionGroup";
import { reportPageHref } from "@/lib/fieldVisitReport/api";
import { REPORT_COPY } from "@/lib/fieldVisitReport/copy";

export function FieldVisitReportLink({ workshopId }: { workshopId: string }) {
  return (
    <ActionGroup>
      <Link href={reportPageHref(workshopId)} className="field-button-secondary" data-testid="field-visit-report">
        <FileText className="h-4 w-4" aria-hidden />
        {REPORT_COPY.open}
      </Link>
    </ActionGroup>
  );
}
