import { apiFetch, buildQuery } from "@/lib/api";

export type ReportStatus = "QUEUED" | "RUNNING" | "DONE" | "FAILED";

export type ReportFormat = "pdf" | "docx";

export type ConsentState = "GRANTED" | "REFUSED" | "NOT_ASKED";

export type CellState = "ANSWERED" | "PARTIAL" | "SKIPPED";

export type FollowUpKind = "PARTIAL" | "NOT_ASKED" | "DECISION" | "REDO" | "REVIEW";

export type ReportCitation = {
  mediaId: string;
  turnId: string;
  startMs: number;
  endMs: number;
  quote: string | null;
  openPath: string;
  recording: { title: string; recorded: string; mediaType: string | null };
};

export type ReportSection = {
  sectionId: string;
  code: string | null;
  title: string;
  archiveAnswerId: string | null;
  covered: boolean;
  answer: string;
  citations: ReportCitation[];
  recordings: number;
  withheld: number;
  truncated: boolean;
};

export type CoverageSection = {
  sectionId: string;
  code: string | null;
  title: string;
  interviews?: number;
  answered?: number;
  partial?: number;
  skipped?: number;
  followUps?: number;
  recordings: number;
  withheld?: number;
};

export type CoverageInterview = {
  id: string;
  title: string;
  date: string;
  artisanIds: string[];
  cells: { sectionId: string; answered: number; total: number; state: CellState }[];
};

export type Interviewee = {
  artisanId: string;
  name: string;
  localName: string;
  place: string;
  craft: string;
  consent: ConsentState;
  photo: boolean;
};

export type FollowUp = {
  artisanId: string;
  name: string;
  items: { sectionId: string; code: string | null; title: string; kind: FollowUpKind; answered: number; total: number }[];
};

export type ReportCoverage = {
  questionnaire?: { id: string; title: string } | null;
  workshop?: { title: string; dates: string; place: string; crafts: string[] };
  sections: CoverageSection[];
  interviews?: CoverageInterview[];
  interviewees?: Interviewee[];
  followUps?: FollowUp[];
  consents?: { refused: number; notAsked: number; withheldRecordings: number };
  photos?: number;
  summariesPending?: boolean;
};

export type FieldVisitReport = {
  id: string;
  workshopId: string;
  status: ReportStatus;
  fileName: string | null;
  fileSizeBytes: number | null;
  pageCount: number | null;
  warnings: string[];
  coverage: ReportCoverage | null;
  requestedBy: { id: string; name: string } | null;
  createdAt: string | null;
  finishedAt: string | null;
  error: string | null;
  formats: ReportFormat[];
  progress: { done: number; total: number } | null;
  sections?: ReportSection[];
};

export type ReportPage = { items: FieldVisitReport[]; nextCursor: string | null; canGenerate: boolean };

export const REPORT_POLL_MS = 3000;
export const REPORT_POLL_LIMIT_MS = 5 * 60 * 1000;
export const REPORT_POLL_FAILURES_MAX = 5;
export const REPORT_POLL_BACKOFF_MAX_MS = 30_000;

export function pollBackoff(failures: number): number {
  return Math.min(REPORT_POLL_BACKOFF_MAX_MS, REPORT_POLL_MS * 2 ** failures);
}

export function isPending(report: Pick<FieldVisitReport, "status">): boolean {
  return report.status === "QUEUED" || report.status === "RUNNING";
}

export function reportsPath(workshopId: string): string {
  return `/workshops/${encodeURIComponent(workshopId)}/field-visit-reports`;
}

export function fetchReports(workshopId: string, cursor: string | null = null): Promise<ReportPage> {
  return apiFetch<ReportPage>(`${reportsPath(workshopId)}${buildQuery({ cursor })}`);
}

export function fetchReport(reportId: string): Promise<FieldVisitReport> {
  return apiFetch<FieldVisitReport>(`/field-visit-reports/${encodeURIComponent(reportId)}`);
}

export function makeReport(workshopId: string, clientKey: string): Promise<FieldVisitReport> {
  return apiFetch<FieldVisitReport>(reportsPath(workshopId), {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ clientKey })
  });
}

export function downloadHref(reportId: string, format: ReportFormat): string {
  return `/api/field-visit-reports/${encodeURIComponent(reportId)}/download${buildQuery({ format })}`;
}

export function reportPageHref(workshopId: string, reportId?: string | null): string {
  return `/workshops/${encodeURIComponent(workshopId)}/report${buildQuery({ r: reportId ?? undefined })}`;
}
