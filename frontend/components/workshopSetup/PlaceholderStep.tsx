"use client";

import { CraftSelect } from "@/components/forms/CraftSelect";
import { FieldBlock } from "@/components/tasks/TaskPrimitives";
import { Toggle } from "@/components/ui/Toggle";
import type { SetupDraft } from "@/lib/workshopSetup/draft";

export function PlaceholderStep({
  draft,
  onChange
}: {
  draft: SetupDraft;
  onChange: (patch: Partial<SetupDraft>) => void;
}) {
  return (
    <div className="grid gap-4">
      <Toggle
        label="Add a placeholder interviewee"
        description="Fill in their details during the visit."
        checked={draft.placeholderOn}
        onChange={(placeholderOn) => onChange({ placeholderOn })}
      />
      {draft.placeholderOn ? (
        <div className="grid gap-4 md:grid-cols-2">
          <label className="grid content-start gap-1">
            <span className="field-label">Name</span>
            <input
              className="field-input"
              value={draft.placeholderName}
              maxLength={120}
              placeholder="Interviewee to be confirmed"
              onChange={(event) => onChange({ placeholderName: event.target.value })}
            />
          </label>
          <FieldBlock label="Craft">
            <CraftSelect
              value={draft.placeholderCraftId}
              onChange={(placeholderCraftId) => onChange({ placeholderCraftId })}
              allowedIds={draft.craftIds.length ? draft.craftIds : undefined}
              placeholder={draft.craftIds.length ? "The visit's first craft" : "Choose a craft"}
              ariaLabel="Craft"
            />
          </FieldBlock>
        </div>
      ) : null}
    </div>
  );
}
