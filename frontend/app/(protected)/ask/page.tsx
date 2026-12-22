"use client";

import { Suspense } from "react";
import { MessageCircleQuestion } from "lucide-react";

import { AskHome } from "@/components/archive/AskHome";
import { PageHeader } from "@/components/PageHeader";
import { ASK_COPY } from "@/lib/archive/copy";

export default function AskPage() {
  return (
    <>
      <PageHeader title={ASK_COPY.title} description={ASK_COPY.description} icon={<MessageCircleQuestion className="h-5 w-5" aria-hidden />} />
      <Suspense fallback={null}>
        <AskHome />
      </Suspense>
    </>
  );
}
