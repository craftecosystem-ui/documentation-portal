"use client";

import Link from "next/link";
import { useState } from "react";

import { ArchiveAnswerList } from "@/components/archive/ArchiveAnswerList";
import { ArchiveAnswerView } from "@/components/archive/ArchiveAnswerView";
import { AskComposer } from "@/components/archive/AskComposer";
import { useArchiveAnswer } from "@/components/archive/useArchiveAnswer";
import { FieldDialog } from "@/components/dialogs/FieldDialog";
import { ActionGroup } from "@/components/ui/ActionGroup";
import { answerHref, type ArchiveAnswer, type ArchiveScope } from "@/lib/archive/api";
import { ASK_COPY, sheetTitle } from "@/lib/archive/copy";

const EARLIER = 3;

export function askListHref(scope: ArchiveScope): string {
  if (!scope.id) return "/ask";
  const query = new URLSearchParams({ scopeKind: scope.kind, scopeId: scope.id, label: scope.label });
  return `/ask?${query.toString()}`;
}

export function AskArchiveSheet({ open, scope, onClose }: { open: boolean; scope: ArchiveScope; onClose: () => void }) {
  const [asked, setAsked] = useState<ArchiveAnswer | null>(null);
  const [listKey, setListKey] = useState(0);
  const state = useArchiveAnswer(asked?.id ?? null, asked);
  const shown = state.answer ?? asked;

  function reset() {
    setAsked(null);
    setListKey((value) => value + 1);
  }

  return (
    <FieldDialog open={open} onClose={onClose} title={sheetTitle(scope.label)} className="max-w-2xl!">
      <div className="mt-4 grid gap-5">
        {shown ? (
          <>
            <ArchiveAnswerView answer={shown} gaveUp={state.gaveUp} onRetry={state.retry} onChange={state.replace} onDeleted={reset} />
            <ActionGroup>
              <button type="button" className="field-button-secondary" onClick={reset}>
                {ASK_COPY.askAnother}
              </button>
              <Link className="field-button" href={answerHref(shown.id)}>
                {ASK_COPY.open}
              </Link>
            </ActionGroup>
          </>
        ) : (
          <AskComposer scope={scope} onAsked={setAsked} autoFocus />
        )}
        {scope.id ? (
          <section className="grid gap-2 border-t border-line-200 pt-4">
            <h3 className="field-label">{ASK_COPY.pastAnswers}</h3>
            <ArchiveAnswerList scopeKind={scope.kind} scopeId={scope.id} limit={EARLIER} allHref={askListHref(scope)} refreshKey={listKey} />
          </section>
        ) : null}
      </div>
    </FieldDialog>
  );
}
