"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { useState } from "react";

import { ArchiveAnswerList } from "@/components/archive/ArchiveAnswerList";
import { AskComposer } from "@/components/archive/AskComposer";
import { InterviewPicker } from "@/components/archive/InterviewPicker";
import { SegmentedChoice } from "@/components/ui/SegmentedChoice";
import { answerHref, type ArchiveScope, type ArchiveScopeKind } from "@/lib/archive/api";
import { ASK_COPY } from "@/lib/archive/copy";

const ONE_ID_KINDS: readonly ArchiveScopeKind[] = ["WORKSHOP", "DESIGN_WORKSHOP", "CRAFT", "ARTISAN"];

type Target = "ALL" | "INTERVIEWS";

function oneIdKind(value: string | null): ArchiveScopeKind | null {
  return ONE_ID_KINDS.find((kind) => kind === value) ?? null;
}

export function AskHome() {
  const router = useRouter();
  const params = useSearchParams();
  const scopeKind = oneIdKind(params.get("scopeKind"));
  const scopeId = scopeKind ? params.get("scopeId") : null;
  const label = (scopeId && params.get("label")) || "";
  const [target, setTarget] = useState<Target>("ALL");
  const [interviews, setInterviews] = useState<string[]>([]);

  const scope: ArchiveScope | null =
    scopeKind && scopeId
      ? { kind: scopeKind, id: scopeId, label }
      : target === "INTERVIEWS"
        ? interviews.length
          ? { kind: "INTERVIEWS", ids: interviews, label: ASK_COPY.interviews }
          : null
        : { kind: "ALL", label: ASK_COPY.everything };

  function setParams(next: Record<string, string | null>) {
    const query = new URLSearchParams(params.toString());
    for (const [key, value] of Object.entries(next)) {
      if (value) query.set(key, value);
      else query.delete(key);
    }
    const text = query.toString();
    router.replace(text ? `/ask?${text}` : "/ask", { scroll: false });
  }

  return (
    <div className="grid gap-6 lg:grid-cols-[minmax(0,5fr)_minmax(0,7fr)] lg:items-start">
      <section className="panel grid gap-4 p-5" aria-label={ASK_COPY.title}>
        {scopeKind && scopeId ? (
          <div className="grid gap-1">
            <span className="field-label">{ASK_COPY.scope}</span>
            <span className="text-sm font-medium text-ink-900">{label || ASK_COPY.thisRecord}</span>
          </div>
        ) : (
          <div className="grid gap-3">
            <SegmentedChoice
              label={ASK_COPY.scope}
              value={target}
              options={[
                { value: "ALL", label: ASK_COPY.everything },
                { value: "INTERVIEWS", label: ASK_COPY.interviews }
              ]}
              onChange={(value) => setTarget(value === "INTERVIEWS" ? "INTERVIEWS" : "ALL")}
            />
            {target === "INTERVIEWS" ? <InterviewPicker values={interviews} onChange={setInterviews} /> : null}
          </div>
        )}
        <AskComposer scope={scope} onAsked={(answer) => router.push(answerHref(answer.id))} />
      </section>

      <section className="grid gap-3" aria-label={ASK_COPY.pastAnswers}>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="field-label">{scopeKind && label ? ASK_COPY.answersAbout(label) : ASK_COPY.yourAnswers}</h2>
          {scopeKind ? (
            <button type="button" className="text-sm font-medium text-purple-700 hover:underline dark:text-purple-300" onClick={() => setParams({ scopeKind: null, scopeId: null, label: null })}>
              {ASK_COPY.clearScope}
            </button>
          ) : null}
        </div>
        <ArchiveAnswerList scopeKind={scopeKind} scopeId={scopeId} />
      </section>
    </div>
  );
}
