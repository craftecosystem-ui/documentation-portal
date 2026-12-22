"use client";

import { Suspense } from "react";
import { notFound } from "next/navigation";
import { MessageCircleQuestion } from "lucide-react";

import { AskHome } from "@/components/archive/AskHome";
import { useArchiveAvailable } from "@/components/archive/useArchiveAvailable";
import { PageHeader } from "@/components/PageHeader";
import { ASK_COPY } from "@/lib/archive/copy";

export default function AskPage() {
  const available = useArchiveAvailable();
  if (available === false) notFound();
  return (
    <>
      <PageHeader title={ASK_COPY.title} description={ASK_COPY.description} icon={<MessageCircleQuestion className="h-5 w-5" aria-hidden />} />
      {available ? (
        <Suspense fallback={null}>
          <AskHome />
        </Suspense>
      ) : null}
    </>
  );
}
