"use client";

import { ArchiveCitations } from "@/components/archive/ArchiveCitations";
import { Quiet, ReportBlock } from "@/components/fieldVisitReport/ReportContents";
import type { CoverageSection, ReportCoverage, ReportSection } from "@/lib/fieldVisitReport/api";
import { REPORT_COPY, filedLine, followUpLine, sectionLabel, withheldLine } from "@/lib/fieldVisitReport/copy";

function paragraphs(text: string): string[] {
  return text
    .split(/\n{2,}/)
    .map((part) => part.trim())
    .filter(Boolean);
}

function Finding({ row, entry, pending }: { row: CoverageSection; entry: ReportSection | undefined; pending: boolean }) {
  const withheld = entry ? entry.withheld : (row.withheld ?? 0);
  let body;
  if (!entry) {
    body = <Quiet>{pending && row.recordings ? REPORT_COPY.pendingSummary : filedLine(row.recordings)}</Quiet>;
  } else if (!entry.archiveAnswerId) {
    body = <Quiet>{REPORT_COPY.noRecordings}</Quiet>;
  } else if (entry.covered && entry.answer) {
    body = (
      <>
        {paragraphs(entry.answer).map((part, index) => (
          <p key={index} className="whitespace-pre-line text-[15px] leading-7 text-ink-900">
            {part}
          </p>
        ))}
        <ArchiveCitations citations={entry.citations} />
      </>
    );
  } else {
    body = <Quiet>{REPORT_COPY.notCovered}</Quiet>;
  }
  return (
    <article className="grid gap-2">
      <h4 className="text-base font-semibold text-ink-900">{sectionLabel(row)}</h4>
      {body}
      {withheld ? <p className="text-xs text-ink-500">{withheldLine(withheld)}</p> : null}
    </article>
  );
}

export function Findings({ coverage, sections }: { coverage: ReportCoverage; sections: ReportSection[] }) {
  const pending = Boolean(coverage.summariesPending);
  const rows = coverage.sections ?? [];
  if (!rows.length) return null;
  const bySection = new Map(sections.map((entry) => [entry.sectionId, entry]));
  return (
    <ReportBlock title={REPORT_COPY.findings}>
      <div className="grid gap-6">
        {rows.map((row) => (
          <Finding key={row.sectionId} row={row} entry={bySection.get(row.sectionId)} pending={pending} />
        ))}
      </div>
    </ReportBlock>
  );
}

export function FollowUps({ coverage }: { coverage: ReportCoverage }) {
  const people = coverage.followUps ?? [];
  return (
    <ReportBlock title={REPORT_COPY.followUps}>
      {people.length ? (
        <ul className="grid gap-3">
          {people.map((person) => (
            <li key={person.artisanId} className="grid gap-1">
              <span className="text-sm font-medium text-ink-900">{person.name}</span>
              <ul className="grid gap-0.5 pl-4 text-sm text-ink-700 [list-style:disc]">
                {person.items.map((item) => (
                  <li key={`${item.sectionId}-${item.kind}`}>
                    {sectionLabel(item)}: {followUpLine(item)}
                  </li>
                ))}
              </ul>
            </li>
          ))}
        </ul>
      ) : (
        <Quiet>{REPORT_COPY.nothingOutstanding}</Quiet>
      )}
    </ReportBlock>
  );
}

export function Consent({ coverage }: { coverage: ReportCoverage }) {
  const people = coverage.interviewees ?? [];
  const refused = people.filter((p) => p.consent === "REFUSED").map((p) => p.name);
  const unasked = people.filter((p) => p.consent === "NOT_ASKED").map((p) => p.name);
  const withheld = coverage.consents?.withheldRecordings ?? 0;
  return (
    <ReportBlock title={REPORT_COPY.consent}>
      {refused.length || unasked.length || withheld ? (
        <div className="grid gap-3 text-sm">
          {refused.length ? (
            <p>
              <span className="font-medium text-ink-900">{REPORT_COPY.refused}: </span>
              <span className="text-ink-700">{refused.join(", ")}</span>
            </p>
          ) : null}
          {unasked.length ? (
            <p>
              <span className="font-medium text-ink-900">{REPORT_COPY.unasked}: </span>
              <span className="text-ink-700">{unasked.join(", ")}</span>
            </p>
          ) : null}
          {withheld ? <p className="text-xs text-ink-500">{withheldLine(withheld)}</p> : null}
        </div>
      ) : (
        <Quiet>{REPORT_COPY.everyoneConsented}</Quiet>
      )}
    </ReportBlock>
  );
}
