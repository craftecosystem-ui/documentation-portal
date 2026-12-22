"use client";

import { UserPlus, X } from "lucide-react";
import { useMemo, useState } from "react";

import {
  DEFAULT_ACCESS_LEVEL,
  levelOptions,
  useWorkshopAccessLevels,
  type WorkshopAccessLevel
} from "@/components/settings/workshopAccess";
import { FieldBlock } from "@/components/tasks/TaskPrimitives";
import { Dropdown, MultiSelectDropdown } from "@/components/ui/Dropdown";
import { SearchableSelect } from "@/components/ui/SearchableSelect";
import { countNoun, formatDate } from "@/lib/format";
import { memberName, personLabel, type SetupDraft, type TeamMember } from "@/lib/workshopSetup/draft";
import { DIRECTORY_CEILING, type DirectoryPerson, type SetupSourceWorkshop } from "@/lib/workshopSetup/setup";

export type CopyState = { loading: boolean; error: string | null };

export function TeamStep({
  draft,
  selfId,
  workshops,
  workshopsShown,
  workshopsTotal,
  workshopSearchFailed,
  directory,
  directoryError,
  directorySearch,
  copy,
  onCopyFrom,
  onWorkshopSearch,
  onDirectorySearch,
  onDirectoryRetry,
  onChange
}: {
  draft: SetupDraft;
  selfId: string | null;
  workshops: SetupSourceWorkshop[] | null;
  workshopsShown: number;
  workshopsTotal: number;
  workshopSearchFailed: boolean;
  directory: DirectoryPerson[] | null;
  directoryError: string | null;
  directorySearch: string;
  copy: CopyState;
  onCopyFrom: (workshopId: string) => void;
  onWorkshopSearch: (term: string) => void;
  onDirectorySearch: (term: string) => void;
  onDirectoryRetry: () => void;
  onChange: (patch: Partial<SetupDraft>) => void;
}) {
  const levels = useWorkshopAccessLevels();
  const levelChoices = useMemo(() => levelOptions(levels), [levels]);
  const [picked, setPicked] = useState<string[]>([]);
  const [pickedLevel, setPickedLevel] = useState<WorkshopAccessLevel>(DEFAULT_ACCESS_LEVEL);

  const workshopOptions = useMemo(
    () =>
      (workshops ?? []).map((workshop) => {
        const when = formatDate(workshop.startDate);
        const people = countNoun(workshop.rosterCount, "person", "people");
        return { value: workshop.id, label: [workshop.title, when === "-" ? null : when, people].filter(Boolean).join(" · ") };
      }),
    [workshops]
  );

  const onTeam = useMemo(() => new Set(draft.team.map((member) => member.userId)), [draft.team]);
  const peopleOptions = useMemo(
    () =>
      (directory ?? [])
        .filter((person) => !onTeam.has(person.id) && person.id !== selfId)
        .map((person) => ({ value: person.id, label: personLabel(person) })),
    [directory, onTeam, selfId]
  );
  const directoryCut = (directory?.length ?? 0) >= DIRECTORY_CEILING;

  function setLevel(member: TeamMember, accessLevel: WorkshopAccessLevel) {
    onChange({ team: draft.team.map((row) => (row.userId === member.userId ? { ...row, accessLevel } : row)) });
  }

  function remove(member: TeamMember) {
    onChange({
      team: draft.team.filter((row) => row.userId !== member.userId),
      copiedRemoved: draft.copiedRemoved || member.copiedLevel !== null
    });
  }

  function addPicked() {
    const people = (directory ?? []).filter((person) => picked.includes(person.id) && !onTeam.has(person.id));
    if (!people.length) return;
    onChange({
      team: [
        ...draft.team,
        ...people.map((person) => ({
          userId: person.id,
          name: person.name,
          email: person.email,
          accessLevel: pickedLevel,
          copiedLevel: null
        }))
      ]
    });
    setPicked([]);
  }

  return (
    <div className="grid gap-5">
      <FieldBlock
        label="Copy the team of"
        hint={
          workshopSearchFailed ? (
            <p className="text-xs text-error-600">Couldn&apos;t search the workshops. Type again to retry.</p>
          ) : workshopsTotal > workshopsShown ? (
            <p className="text-xs text-ink-500">
              Showing the latest {workshopsShown} of {workshopsTotal}. Type to search them all.
            </p>
          ) : null
        }
      >
        <div className="flex flex-wrap items-center gap-2">
          <div className="min-w-0 flex-1">
            <SearchableSelect
              value={draft.copyFromWorkshopId}
              onChange={onCopyFrom}
              options={workshopOptions}
              placeholder={workshops === null ? "Loading…" : "Choose a workshop"}
              ariaLabel="Copy the team of"
              searchable
              disabled={workshops === null || copy.loading}
              onSearch={onWorkshopSearch}
            />
          </div>
          {draft.copyFromWorkshopId ? (
            <button type="button" className="field-button-secondary" onClick={() => onCopyFrom("")}>
              Clear
            </button>
          ) : null}
        </div>
      </FieldBlock>
      {copy.loading ? <p className="text-sm text-ink-500">Copying the team…</p> : null}
      {copy.error ? <p className="text-sm text-error-600">{copy.error}</p> : null}

      <div className="grid gap-3 md:grid-cols-[minmax(0,1fr)_12rem_auto] md:items-end">
        <FieldBlock label="Add people">
          <MultiSelectDropdown
            values={picked}
            onChange={setPicked}
            options={peopleOptions}
            placeholder={directory === null ? (directoryError ? "Couldn't load people" : "Loading…") : "Choose people"}
            emptyLabel="Nobody else to add"
            ariaLabel="Add people"
            searchable
            disabled={directory === null}
          />
        </FieldBlock>
        <FieldBlock label="Access">
          <Dropdown
            value={pickedLevel}
            onChange={(value) => setPickedLevel(value as WorkshopAccessLevel)}
            options={levelChoices}
            ariaLabel="Access for the people you add"
          />
        </FieldBlock>
        <button type="button" className="field-button" disabled={!picked.length} onClick={addPicked}>
          <UserPlus className="h-4 w-4" aria-hidden />
          Add
        </button>
      </div>
      {directoryError ? (
        <div role="alert" className="flex flex-wrap items-center gap-3 text-sm text-error-600">
          <span>{directoryError}</span>
          <button type="button" className="field-button-secondary" onClick={onDirectoryRetry}>
            Try again
          </button>
        </div>
      ) : null}
      {directoryCut || directorySearch ? (
        <label className="grid gap-1">
          <span className="field-label">Find people</span>
          <input
            className="field-input"
            type="search"
            value={directorySearch}
            placeholder="Name or e-mail"
            onChange={(event) => onDirectorySearch(event.target.value)}
          />
          {directoryCut ? (
            <span className="text-xs text-ink-500">Showing the first {DIRECTORY_CEILING}. Search to find others.</span>
          ) : null}
        </label>
      ) : null}

      {draft.team.length ? (
        <ul className="panel divide-y divide-line-200" aria-label="Team">
          {draft.team.map((member) => (
            <li key={member.userId} className="grid gap-2 p-3 sm:grid-cols-[minmax(0,1fr)_10rem_auto] sm:items-center">
              <div className="min-w-0">
                <div className="truncate text-sm font-medium text-ink-900">{memberName(member)}</div>
                {member.email && member.name ? <div className="truncate text-xs text-ink-500">{member.email}</div> : null}
              </div>
              <Dropdown
                value={member.accessLevel}
                onChange={(value) => setLevel(member, value as WorkshopAccessLevel)}
                options={levelChoices}
                ariaLabel={`Access for ${memberName(member)}`}
                advanceOnSelect={false}
              />
              <button
                type="button"
                className="field-button-secondary px-3"
                aria-label={`Remove ${memberName(member)}`}
                onClick={() => remove(member)}
              >
                <X className="h-4 w-4" aria-hidden />
              </button>
            </li>
          ))}
        </ul>
      ) : (
        <p className="text-sm text-ink-500">No team yet. The workshop stays open to everyone.</p>
      )}
      {draft.team.length && selfId && !onTeam.has(selfId) ? (
        <p className="text-xs text-ink-500">You get Edit access too.</p>
      ) : null}
    </div>
  );
}
