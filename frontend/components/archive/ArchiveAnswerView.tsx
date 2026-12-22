"use client";

import { useState } from "react";
import { LoaderCircle, Trash2 } from "lucide-react";

import { ArchiveCitations } from "@/components/archive/ArchiveCitations";
import { useConfirm } from "@/components/dialogs/ConfirmDialog";
import { ActionGroup } from "@/components/ui/ActionGroup";
import { Toggle } from "@/components/ui/Toggle";
import { useToast } from "@/components/ui/Toast";
import { apiErrorMessage } from "@/lib/api";
import { deleteArchiveAnswer, shareArchiveAnswer, type ArchiveAnswer } from "@/lib/archive/api";
import { ASK_COPY, sourcesLine, withheldLine } from "@/lib/archive/copy";
import { formatDate } from "@/lib/format";
import { trackAction } from "@/lib/screens/tracker";

function paragraphs(text: string): string[] {
  return text
    .split(/\n{2,}/)
    .map((part) => part.trim())
    .filter(Boolean);
}

export function ArchiveAnswerView({
  answer,
  gaveUp = false,
  onRetry,
  onChange,
  onDeleted,
  showQuestion = true
}: {
  answer: ArchiveAnswer;
  gaveUp?: boolean;
  onRetry?: () => void;
  onChange: (next: ArchiveAnswer) => void;
  onDeleted: () => void;
  showQuestion?: boolean;
}) {
  const confirm = useConfirm();
  const { toast } = useToast();
  const [sharing, setSharing] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const pending = answer.status === "QUEUED" || answer.status === "RUNNING";
  const done = answer.status === "DONE";

  async function share(next: boolean) {
    setSharing(true);
    try {
      onChange(await shareArchiveAnswer(answer.id, next));
      if (next) trackAction("share");
    } catch (error) {
      toast({ title: apiErrorMessage(error, ASK_COPY.shareFailed), tone: "error" });
    } finally {
      setSharing(false);
    }
  }

  async function remove() {
    const ok = await confirm({ title: ASK_COPY.confirmDelete, confirmLabel: ASK_COPY.delete, tone: "danger" });
    if (!ok) return;
    setDeleting(true);
    try {
      await deleteArchiveAnswer(answer.id);
      trackAction("delete");
      toast({ title: ASK_COPY.deleted, tone: "success" });
      onDeleted();
    } catch (error) {
      toast({ title: apiErrorMessage(error, ASK_COPY.deleteFailed), tone: "error" });
      setDeleting(false);
    }
  }

  return (
    <article className="grid gap-4" aria-busy={pending}>
      {showQuestion ? (
        <header className="grid gap-1">
          <p className="text-xs text-ink-500">
            {answer.scope.label}
            {answer.askedAt ? ` · ${formatDate(answer.askedAt)}` : ""}
            {!answer.mine && answer.askedBy.name ? ` · ${answer.askedBy.name}` : ""}
          </p>
          <h2 className="display-title text-lg leading-snug text-ink-900">{answer.question}</h2>
        </header>
      ) : null}

      {pending ? (
        <div role="status" className="flex items-center gap-2 rounded-lg border border-line-200 bg-surface-50 p-4 text-sm text-ink-700">
          <LoaderCircle className="h-4 w-4 animate-spin text-purple-700 motion-reduce:animate-none" aria-hidden />
          <span>{gaveUp ? ASK_COPY.stillWorking : ASK_COPY.queued}</span>
          {gaveUp && onRetry ? (
            <button type="button" className="ml-auto text-sm font-medium text-purple-700 hover:underline" onClick={onRetry}>
              {ASK_COPY.checkAgain}
            </button>
          ) : null}
        </div>
      ) : null}

      {answer.status === "FAILED" ? (
        <div role="alert" className="rounded-lg border border-error-600/30 bg-error-100 p-4 text-sm text-red-800">
          {answer.error || ASK_COPY.failed}
        </div>
      ) : null}

      {done ? (
        <div className="grid gap-3">
          {answer.covered ? (
            paragraphs(answer.answer).map((part, index) => (
              <p key={index} className="whitespace-pre-line text-[15px] leading-7 text-ink-900">
                {part}
              </p>
            ))
          ) : (
            <p className="text-[15px] leading-7 text-ink-700">{answer.answer || ASK_COPY.notCovered}</p>
          )}
          <ul className="flex flex-wrap gap-x-3 gap-y-1 text-xs text-ink-500">
            {answer.recordings ? <li>{sourcesLine(answer)}</li> : null}
            {answer.truncated ? <li>{ASK_COPY.truncated}</li> : null}
            {answer.withheld ? <li>{withheldLine(answer.withheld)}</li> : null}
          </ul>
        </div>
      ) : null}

      {done && answer.citations.length ? <ArchiveCitations citations={answer.citations} /> : null}

      {answer.canShare || answer.canDelete ? (
        <div className="grid gap-3 border-t border-line-200 pt-4">
          {answer.canShare ? <Toggle checked={answer.shared} onChange={(next) => void share(next)} label={ASK_COPY.share} busy={sharing} /> : null}
          {answer.canDelete ? (
            <ActionGroup align="start">
              <button type="button" className="field-button-secondary" onClick={() => void remove()} disabled={deleting}>
                <Trash2 className="h-4 w-4" aria-hidden />
                {ASK_COPY.delete}
              </button>
            </ActionGroup>
          ) : null}
        </div>
      ) : null}
    </article>
  );
}
