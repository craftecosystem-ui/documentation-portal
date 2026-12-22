"use client";

import { useParams } from "next/navigation";

import { FieldVisitReportLink } from "@/components/fieldVisitReport/FieldVisitReportLink";
import { WorkshopRecordings } from "@/components/questionnaire/WorkshopRecordings";
import { RecordView } from "@/components/records/RecordView";
import { ScopeThemesLink } from "@/components/themes/ScopeThemesLink";

export default function WorkshopViewPage() {
  const params = useParams<{ id: string }>();
  return (
    <>
      <RecordView type="workshop" id={params.id} />
      <WorkshopRecordings workshopId={params.id} />
      <ScopeThemesLink scope="WORKSHOP" scopeId={params.id} />
      <div className="mt-5">
        <FieldVisitReportLink workshopId={params.id} />
      </div>
    </>
  );
}
