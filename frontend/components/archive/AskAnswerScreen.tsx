"use client";

import { useRouter } from "next/navigation";
import { LoaderCircle } from "lucide-react";

import { ArchiveAnswerView } from "@/components/archive/ArchiveAnswerView";
import { useArchiveAnswer } from "@/components/archive/useArchiveAnswer";
import { ApiErrorState } from "@/components/DeadEnd";
import { ASK_COPY } from "@/lib/archive/copy";

export function AskAnswerScreen({ id }: { id: string }) {
  const router = useRouter();
  const state = useArchiveAnswer(id);

  if (state.failure && !state.answer) return <ApiErrorState error={state.failure} noun="answer" onRetry={state.retry} />;

  return (
    <div className="panel mx-auto w-full max-w-3xl p-5 sm:p-6">
      {state.answer ? (
        <ArchiveAnswerView
          answer={state.answer}
          gaveUp={state.gaveUp}
          onRetry={state.retry}
          onChange={state.replace}
          onDeleted={() => router.push("/ask")}
        />
      ) : (
        <div role="status" className="flex items-center gap-2 text-sm text-ink-500">
          <LoaderCircle className="h-4 w-4 animate-spin motion-reduce:animate-none" aria-hidden />
          {ASK_COPY.loading}
        </div>
      )}
    </div>
  );
}
