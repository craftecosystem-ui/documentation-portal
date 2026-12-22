"use client";

import { CircleCheck } from "lucide-react";
import Link from "next/link";

import { ActionGroup } from "@/components/ui/ActionGroup";
import { countNoun } from "@/lib/format";
import type { SetupByKey, SetupResult } from "@/lib/workshopSetup/setup";

function announcementLine(result: SetupResult): string {
  if (!result.announced && !result.alreadyAnnounced) return "Not sent";
  const sent = result.announced ? `Sent to ${countNoun(result.announced, "person", "people")}` : "";
  const before = result.alreadyAnnounced ? `${result.alreadyAnnounced} already had it` : "";
  return [sent, before].filter(Boolean).join(" · ");
}

export function SetupDone({
  result,
  placeholderName,
  onAnother
}: {
  result: SetupResult;
  placeholderName: string | null;
  onAnother: () => void;
}) {
  return (
    <SetupOutcome
      heading="The field visit is set up"
      rows={doneRows(result, placeholderName)}
      workshopId={result.workshop.id}
      onAnother={onAnother}
    />
  );
}

export function SetupAlreadyDone({
  workshop,
  onAnother
}: {
  workshop: SetupByKey["workshop"];
  onAnother: () => void;
}) {
  const title = workshop.title.trim();
  return (
    <SetupOutcome
      heading="This visit is already set up."
      rows={title ? [["Workshop", title]] : []}
      workshopId={workshop.id}
      onAnother={onAnother}
    />
  );
}

function doneRows(result: SetupResult, placeholderName: string | null): [string, string][] {
  return [
    ["Workshop", result.workshop.title],
    ["Questionnaire", result.questionnaireId ? "Attached" : "None"],
    ["Team", result.roster.length ? countNoun(result.roster.length, "person", "people") : "Open to everyone"],
    ["Interviewee", result.placeholderArtisanId ? placeholderName || "Placeholder added" : "None"],
    ["Announcement", announcementLine(result)]
  ];
}

function SetupOutcome({
  heading,
  rows,
  workshopId,
  onAnother
}: {
  heading: string;
  rows: [string, string][];
  workshopId: string;
  onAnother: () => void;
}) {
  return (
    <section className="panel grid gap-5 p-5" aria-labelledby="setup-done-title">
      <div className="flex items-center gap-3">
        <CircleCheck className="h-6 w-6 text-success-600" aria-hidden />
        <h2 id="setup-done-title" className="display-title text-xl">
          {heading}
        </h2>
      </div>
      {rows.length > 0 && (
        <dl className="grid gap-x-6 gap-y-3 sm:grid-cols-2">
          {rows.map(([label, value]) => (
            <div key={label} className="grid gap-0.5">
              <dt className="field-label">{label}</dt>
              <dd className="text-sm text-ink-900">{value}</dd>
            </div>
          ))}
        </dl>
      )}
      <ActionGroup>
        <Link href={`/workshops/${workshopId}`} className="field-button">
          Open the workshop
        </Link>
        <button type="button" className="field-button-secondary" onClick={onAnother}>
          Set up another
        </button>
      </ActionGroup>
    </section>
  );
}
