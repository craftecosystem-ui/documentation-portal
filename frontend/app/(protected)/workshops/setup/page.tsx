"use client";

import { CalendarPlus } from "lucide-react";

import { PageHeader } from "@/components/PageHeader";
import { WorkshopSetupWizard } from "@/components/workshopSetup/WorkshopSetupWizard";

export default function WorkshopSetupPage() {
  return (
    <>
      <PageHeader
        title="Set up a field visit"
        description="The workshop, its questionnaire, team and announcement in one go."
        icon={<CalendarPlus className="h-5 w-5" aria-hidden />}
      />
      <WorkshopSetupWizard />
    </>
  );
}
