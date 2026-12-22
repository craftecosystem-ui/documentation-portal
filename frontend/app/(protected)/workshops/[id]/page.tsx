"use client";

import { useParams } from "next/navigation";

import { FieldVisitReportLink } from "@/components/fieldVisitReport/FieldVisitReportLink";
import { WorkshopRecordings } from "@/components/questionnaire/WorkshopRecordings";
import { RecordView } from "@/components/records/RecordView";

export default function WorkshopViewPage() {
  const params = useParams<{ id: string }>();
  return (
    <>
      <RecordView type="workshop" id={params.id} />
      <WorkshopRecordings workshopId={params.id} />
      <div className="mt-5">
        <FieldVisitReportLink workshopId={params.id} />
      </div>
    </>
  );
}
