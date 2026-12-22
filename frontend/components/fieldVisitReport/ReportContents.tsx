"use client";

import type { ReactNode } from "react";

import type { ConsentState, CoverageInterview, ReportCoverage } from "@/lib/fieldVisitReport/api";
import { CONSENT_LABEL, REPORT_COPY, coverageLine, sectionLabel } from "@/lib/fieldVisitReport/copy";

const CONSENT_TONE: Record<ConsentState, string> = {
  GRANTED: "bg-success-100 text-success-600",
  REFUSED: "bg-error-100 text-error-600",
  NOT_ASKED: "bg-amber-100 text-amber-800"
};

export function ReportBlock({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="grid gap-3 border-t border-line-200 pt-5 first:border-t-0 first:pt-0">
      <h3 className="display-title text-lg text-ink-900">{title}</h3>
      {children}
    </section>
  );
}

export function Quiet({ children }: { children: ReactNode }) {
  return <p className="text-sm text-ink-500">{children}</p>;
}

function Metric({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-md border border-line-200 bg-surface-50 p-3">
      <p className="display-title text-2xl tabular-nums text-ink-900">{value}</p>
      <p className="text-xs text-ink-500">{label}</p>
    </div>
  );
}

export function Glance({ coverage }: { coverage: ReportCoverage }) {
  const sections = coverage.sections ?? [];
  const reached = sections.filter((s) => (s.interviews ?? 0) > 0).length;
  return (
    <ReportBlock title={REPORT_COPY.glance}>
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <Metric label={REPORT_COPY.interviews} value={String(coverage.interviews?.length ?? 0)} />
        <Metric label={REPORT_COPY.interviewees} value={String(coverage.interviewees?.length ?? 0)} />
        <Metric label={REPORT_COPY.sectionsReached} value={sections.length ? `${reached}/${sections.length}` : "0"} />
        <Metric label={REPORT_COPY.photos} value={String(coverage.photos ?? 0)} />
      </div>
    </ReportBlock>
  );
}

export function People({ coverage }: { coverage: ReportCoverage }) {
  const people = coverage.interviewees ?? [];
  return (
    <ReportBlock title={REPORT_COPY.people}>
      {people.length ? (
        <ul className="grid gap-2 sm:grid-cols-2">
          {people.map((person) => (
            <li key={person.artisanId} className="grid gap-1 rounded-md border border-line-200 p-3">
              <span className="flex min-w-0 items-start justify-between gap-2">
                <span className="min-w-0 font-medium text-ink-900">
                  {person.name}
                  {person.localName ? <span className="font-normal text-ink-500"> ({person.localName})</span> : null}
                </span>
                <span className={`shrink-0 rounded-full px-2 py-0.5 text-[11px] font-medium ${CONSENT_TONE[person.consent]}`}>
                  {CONSENT_LABEL[person.consent]}
                </span>
              </span>
              <span className="text-xs text-ink-500">{[person.place, person.craft].filter(Boolean).join(" · ")}</span>
            </li>
          ))}
        </ul>
      ) : (
        <Quiet>{REPORT_COPY.noInterviews}</Quiet>
      )}
    </ReportBlock>
  );
}

function stateCodes(interview: CoverageInterview, codes: Map<string, string>, state: "ANSWERED" | "PARTIAL"): string {
  return interview.cells
    .filter((cell) => cell.state === state)
    .map((cell) => (state === "PARTIAL" ? `${codes.get(cell.sectionId) ?? ""} (${cell.answered}/${cell.total})` : codes.get(cell.sectionId) ?? ""))
    .filter(Boolean)
    .join(", ");
}

export function Coverage({ coverage }: { coverage: ReportCoverage }) {
  const sections = coverage.sections ?? [];
  const interviews = coverage.interviews ?? [];
  const codes = new Map(sections.map((s) => [s.sectionId, s.code || s.title]));
  return (
    <ReportBlock title={REPORT_COPY.coverage}>
      {sections.length ? (
        <ul className="grid gap-2">
          {sections.map((section) => (
            <li key={section.sectionId} className="grid gap-0.5 rounded-md border border-line-200 px-3 py-2">
              <span className="text-sm font-medium text-ink-900">{sectionLabel(section)}</span>
              <span className="text-xs text-ink-500">{coverageLine(section)}</span>
            </li>
          ))}
        </ul>
      ) : (
        <Quiet>{REPORT_COPY.noQuestionnaire}</Quiet>
      )}
      {sections.length && interviews.length ? (
        <div className="grid gap-2">
          <h4 className="field-label">{REPORT_COPY.byInterview}</h4>
          <ul className="grid gap-2">
            {interviews.map((interview) => {
              const answered = stateCodes(interview, codes, "ANSWERED");
              const partly = stateCodes(interview, codes, "PARTIAL");
              return (
                <li key={interview.id} className="grid gap-0.5 rounded-md bg-surface-50 px-3 py-2 text-sm">
                  <span className="font-medium text-ink-900">
                    {interview.title}
                    {interview.date ? <span className="font-normal text-ink-500"> · {interview.date}</span> : null}
                  </span>
                  {answered ? <span className="text-xs text-ink-700">{REPORT_COPY.answered}: {answered}</span> : null}
                  {partly ? <span className="text-xs text-ink-700">{REPORT_COPY.partly}: {partly}</span> : null}
                  {!answered && !partly ? <span className="text-xs text-ink-500">{REPORT_COPY.notAsked}</span> : null}
                </li>
              );
            })}
          </ul>
        </div>
      ) : null}
    </ReportBlock>
  );
}
