"use client";

import { FieldRepoLogo } from "@/components/FieldRepoLogo";
import { TermsView } from "@/components/usage/TermsView";

export default function TermsPage() {
  return (
    <TermsView
      portalName="Field Repository"
      commissionedFor="fieldwork"
      logo={<FieldRepoLogo className="h-9 w-9 shrink-0 rounded-lg" />}
    />
  );
}
