"use client";

import { useMemo } from "react";

import { FieldBlock } from "@/components/tasks/TaskPrimitives";
import { SearchableSelect } from "@/components/ui/SearchableSelect";
import { SegmentedChoice } from "@/components/ui/SegmentedChoice";
import { SectionsBuilder } from "@/components/workshopSetup/SectionsBuilder";
import { countNoun } from "@/lib/format";
import type { QuestionnaireMode, SetupDraft } from "@/lib/workshopSetup/draft";
import type { SetupSourceQuestionnaire } from "@/lib/workshopSetup/setup";

const MODES: { value: QuestionnaireMode; label: string }[] = [
  { value: "copy", label: "Copy one" },
  { value: "build", label: "Build one" },
  { value: "none", label: "None" }
];

export function QuestionnaireStep({
  draft,
  questionnaires,
  shown,
  total,
  searchFailed,
  onSearch,
  onChange
}: {
  draft: SetupDraft;
  questionnaires: SetupSourceQuestionnaire[] | null;
  shown: number;
  total: number;
  searchFailed: boolean;
  onSearch: (term: string) => void;
  onChange: (patch: Partial<SetupDraft>) => void;
}) {
  const options = useMemo(
    () =>
      (questionnaires ?? []).map((form) => ({
        value: form.id,
        label: [form.title, countNoun(form.sections, "section"), form.isShared ? "Shared" : null].filter(Boolean).join(" · ")
      })),
    [questionnaires]
  );
  const source = (questionnaires ?? []).find((form) => form.id === draft.cloneFromId);

  return (
    <div className="grid gap-4">
      <SegmentedChoice
        label="Questionnaire"
        value={draft.questionnaireMode}
        options={MODES}
        onChange={(mode) => onChange({ questionnaireMode: mode as QuestionnaireMode })}
      />
      {draft.questionnaireMode === "copy" ? (
        <div className="grid gap-4 md:grid-cols-2">
          <FieldBlock
            label="Questionnaire to copy"
            required
            hint={
              searchFailed ? (
                <p className="text-xs text-error-600">Couldn&apos;t search the questionnaires. Type again to retry.</p>
              ) : total > shown ? (
                <p className="text-xs text-ink-500">
                  Showing {shown} of {total}. Type to search them all.
                </p>
              ) : null
            }
          >
            <SearchableSelect
              value={draft.cloneFromId}
              onChange={(cloneFromId) => onChange({ cloneFromId })}
              options={options}
              placeholder={questionnaires === null ? "Loading…" : "Choose a questionnaire"}
              ariaLabel="Questionnaire to copy"
              searchable
              disabled={questionnaires === null}
              onSearch={onSearch}
            />
          </FieldBlock>
          <label className="grid content-start gap-1">
            <span className="field-label">Title of the copy</span>
            <input
              className="field-input"
              value={draft.cloneTitle}
              maxLength={200}
              placeholder={source ? `${source.title} (copy)` : "Same as the original"}
              onChange={(event) => onChange({ cloneTitle: event.target.value })}
            />
          </label>
        </div>
      ) : null}
      {draft.questionnaireMode === "build" ? (
        <div className="grid gap-4">
          <label className="grid gap-1">
            <span className="field-label">Questionnaire title</span>
            <input
              className="field-input"
              value={draft.buildTitle}
              maxLength={200}
              placeholder="Field visit questions"
              onChange={(event) => onChange({ buildTitle: event.target.value })}
            />
          </label>
          <SectionsBuilder sections={draft.sections} onChange={(sections) => onChange({ sections })} />
        </div>
      ) : null}
      {draft.questionnaireMode === "none" ? (
        <p className="text-sm text-ink-500">No questionnaire for this visit.</p>
      ) : null}
    </div>
  );
}
