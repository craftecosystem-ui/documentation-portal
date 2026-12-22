"use client";

import { notFound, useParams } from "next/navigation";
import { MessageCircleQuestion } from "lucide-react";

import { AskAnswerScreen } from "@/components/archive/AskAnswerScreen";
import { useArchiveAvailable } from "@/components/archive/useArchiveAvailable";
import { PageHeader } from "@/components/PageHeader";
import { ASK_COPY } from "@/lib/archive/copy";

export default function AskAnswerPage() {
  const { id } = useParams<{ id: string }>();
  const available = useArchiveAvailable();
  if (available === false) notFound();
  return (
    <>
      <PageHeader title={ASK_COPY.title} icon={<MessageCircleQuestion className="h-5 w-5" aria-hidden />} />
      {available ? <AskAnswerScreen key={id} id={id} /> : null}
    </>
  );
}
