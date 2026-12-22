"use client";

import { useId, useState, type FormEvent } from "react";
import { Send } from "lucide-react";

import { ActionGroup } from "@/components/ui/ActionGroup";
import { apiErrorMessage } from "@/lib/api";
import { ARCHIVE_QUESTION_MAX, ARCHIVE_QUESTION_MIN, askArchive, type ArchiveAnswer, type ArchiveScope } from "@/lib/archive/api";
import { ASK_COPY } from "@/lib/archive/copy";
import { trackAction } from "@/lib/screens/tracker";

export function AskComposer({
  scope,
  onAsked,
  disabled = false,
  autoFocus = false
}: {
  scope: ArchiveScope | null;
  onAsked: (answer: ArchiveAnswer) => void;
  disabled?: boolean;
  autoFocus?: boolean;
}) {
  const fieldId = useId();
  const errorId = useId();
  const [question, setQuestion] = useState("");
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const trimmed = question.trim();
  const ready = Boolean(scope) && trimmed.length >= ARCHIVE_QUESTION_MIN && !busy && !disabled;

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!scope) return;
    if (trimmed.length < ARCHIVE_QUESTION_MIN) {
      setProblem(ASK_COPY.tooShort);
      return;
    }
    if (typeof navigator !== "undefined" && navigator.onLine === false) {
      setProblem(ASK_COPY.offline);
      return;
    }
    setBusy(true);
    setProblem(null);
    try {
      const answer = await askArchive(scope, trimmed);
      trackAction("submit");
      setQuestion("");
      onAsked(answer);
    } catch (error) {
      setProblem(apiErrorMessage(error, ASK_COPY.askFailed));
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className="grid gap-3" onSubmit={(event) => void submit(event)} noValidate>
      <label htmlFor={fieldId} className="field-label">
        {ASK_COPY.field}
      </label>
      <textarea
        id={fieldId}
        className="field-input min-h-24 w-full resize-y"
        value={question}
        maxLength={ARCHIVE_QUESTION_MAX}
        placeholder={ASK_COPY.placeholder}
        autoFocus={autoFocus}
        aria-invalid={problem ? true : undefined}
        aria-describedby={problem ? errorId : undefined}
        onChange={(event) => {
          setQuestion(event.target.value);
          if (problem) setProblem(null);
        }}
        onKeyDown={(event) => {
          if (event.key === "Enter" && (event.metaKey || event.ctrlKey) && ready) event.currentTarget.form?.requestSubmit();
        }}
      />
      {problem ? (
        <p id={errorId} role="alert" className="text-sm text-red-800 dark:text-red-300">
          {problem}
        </p>
      ) : null}
      <ActionGroup align="end">
        <button type="submit" className="field-button" disabled={!ready}>
          <Send className="h-4 w-4" aria-hidden />
          {busy ? ASK_COPY.asking : ASK_COPY.ask}
        </button>
      </ActionGroup>
    </form>
  );
}
