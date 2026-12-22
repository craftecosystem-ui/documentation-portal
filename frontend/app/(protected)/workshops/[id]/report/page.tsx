"use client";

import { Suspense } from "react";
import { useParams } from "next/navigation";

import { FieldVisitReportScreen } from "@/components/fieldVisitReport/FieldVisitReportScreen";

export default function WorkshopReportPage() {
  const { id } = useParams<{ id: string }>();
  return (
    <Suspense fallback={null}>
      <FieldVisitReportScreen key={id} workshopId={id} />
    </Suspense>
  );
}
