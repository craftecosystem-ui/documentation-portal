"use client";

import { Eye } from "lucide-react";
import { useMemo } from "react";

import { FieldBlock } from "@/components/tasks/TaskPrimitives";
import { MultiSelectDropdown } from "@/components/ui/Dropdown";
import { Toggle } from "@/components/ui/Toggle";
import { personLabel, teamRecipients, type SetupDraft } from "@/lib/workshopSetup/draft";
import { ANNOUNCE_MESSAGE_MAX, type AnnouncementPreview, type DirectoryPerson } from "@/lib/workshopSetup/setup";

export type PreviewState = { loading: boolean; error: string | null; preview: AnnouncementPreview | null };

export function AnnounceStep({
  draft,
  selfId,
  anyone,
  directory,
  preview,
  onPreview,
  onChange
}: {
  draft: SetupDraft;
  selfId: string | null;
  anyone: boolean;
  directory: DirectoryPerson[] | null;
  preview: PreviewState;
  onPreview: () => void;
  onChange: (patch: Partial<SetupDraft>) => void;
}) {
  const options = useMemo(() => {
    const seen = new Set<string>();
    const rows: { value: string; label: string }[] = [];
    const team = draft.team.map((member) => ({ id: member.userId, name: member.name, email: member.email }));
    for (const person of anyone ? [...team, ...(directory ?? [])] : team) {
      if (seen.has(person.id)) continue;
      seen.add(person.id);
      rows.push({ value: person.id, label: personLabel(person) });
    }
    return rows;
  }, [anyone, draft.team, directory]);

  const teamDefault = teamRecipients(draft.team, selfId);

  return (
    <div className="grid gap-4">
      <Toggle
        label="Announce the visit"
        description="An e-mail and a notification to each person."
        checked={draft.announceOn}
        onChange={(announceOn) => onChange({ announceOn })}
      />
      {draft.announceOn ? (
        <>
          <FieldBlock
            label="Send to"
            required
            hint={
              draft.recipientsTouched && teamDefault.length ? (
                <div>
                  <button
                    type="button"
                    className="text-xs font-medium text-purple-700 underline-offset-2 hover:underline dark:text-purple-300"
                    onClick={() => onChange({ recipients: teamDefault, recipientsTouched: false })}
                  >
                    Use the team
                  </button>
                </div>
              ) : null
            }
          >
            <MultiSelectDropdown
              values={draft.recipients}
              onChange={(recipients) => onChange({ recipients, recipientsTouched: true })}
              options={options}
              placeholder="Choose people"
              emptyLabel={anyone ? "Nobody to choose" : "Add people to the team first"}
              ariaLabel="Send to"
              searchable
            />
          </FieldBlock>
          <label className="grid gap-1">
            <span className="field-label">Message</span>
            <textarea
              className="field-input min-h-28"
              value={draft.message}
              maxLength={ANNOUNCE_MESSAGE_MAX}
              placeholder="Travel plans, what to bring, who to call"
              onChange={(event) => onChange({ message: event.target.value })}
            />
            <span className="text-right text-xs text-ink-500">
              {draft.message.length} / {ANNOUNCE_MESSAGE_MAX}
            </span>
          </label>
          <div>
            <button type="button" className="field-button-secondary" disabled={preview.loading} onClick={onPreview}>
              <Eye className="h-4 w-4" aria-hidden />
              {preview.loading ? "Preparing…" : "Preview e-mail"}
            </button>
          </div>
          <div aria-live="polite">
            {preview.error ? <p className="text-sm text-error-600">{preview.error}</p> : null}
            {preview.preview ? (
              <article className="section-band grid gap-2 p-4" aria-label="E-mail preview">
                <h3 className="text-sm font-semibold text-ink-900">{preview.preview.subject}</h3>
                <p className="whitespace-pre-wrap text-sm text-ink-700">{preview.preview.text}</p>
              </article>
            ) : null}
          </div>
        </>
      ) : null}
    </div>
  );
}
