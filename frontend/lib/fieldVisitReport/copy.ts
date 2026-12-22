import type {
  CellState,
  ConsentState,
  CoverageSection,
  FieldVisitReport,
  FollowUpKind,
  ReportCoverage,
  ReportFormat
} from "@/lib/fieldVisitReport/api";

export const REPORT_COPY = {
  title: "Field-visit report",
  description: "Who was interviewed, what each section covered, and what is left to follow up.",
  open: "Field-visit report",
  make: "Make report",
  making: "Making…",
  makeAgain: "Make it again",
  queued: "Waiting to start…",
  building: "Building the report…",
  stillWorking: "Still working. Check back in a minute.",
  checkAgain: "Check again",
  failed: "Couldn't make the report.",
  makeFailed: "Couldn't start the report. Try again.",
  offline: "Making a report needs a connection.",
  empty: "No reports yet.",
  gone: "This report is no longer available.",
  goneBody: "Choose another report from the list.",
  allReports: "Show all reports",
  attempts: "Reports",
  showMore: "Show more",
  loadMoreFailed: "Couldn't load more. Try again.",
  loading: "Loading…",
  ready: "Ready",
  detailFailed: "Couldn't load the summaries.",
  tryAgain: "Try again",
  share: "Share",
  copied: "Link copied.",
  copyFailed: "Couldn't copy the link.",
  view: "View",
  viewing: "Viewing",
  glance: "At a glance",
  people: "Who was interviewed",
  coverage: "Coverage",
  byInterview: "By interview",
  findings: "Findings by section",
  followUps: "Outstanding follow-ups",
  consent: "Consent",
  nothingOutstanding: "Nothing is outstanding.",
  everyoneConsented: "Every interviewee has consent on file.",
  noInterviews: "No interviews were recorded at this workshop.",
  noQuestionnaire: "No questionnaire is linked to this workshop.",
  noRecordings: "No recordings were filed against this section.",
  notCovered: "The recordings filed here don't cover this section.",
  pendingSummary: "Summary to follow. Make the report again to add it.",
  interviews: "Interviews",
  interviewees: "Interviewees",
  sectionsReached: "Sections reached",
  photos: "Photos",
  section: "Section",
  answered: "Answered",
  partly: "Partly",
  notAsked: "Not asked",
  followUpsColumn: "Follow-ups",
  name: "Name",
  livesIn: "Lives in",
  craft: "Craft",
  refused: "Refused or withdrawn",
  unasked: "Not yet asked"
} as const;

export const FORMAT_LABEL: Record<ReportFormat, string> = { pdf: "PDF", docx: "Word" };

export const CONSENT_LABEL: Record<ConsentState, string> = {
  GRANTED: "On file",
  REFUSED: "Refused or withdrawn",
  NOT_ASKED: "Not yet asked"
};

export const CELL_LABEL: Record<CellState, string> = {
  ANSWERED: "Answered",
  PARTIAL: "Partly answered",
  SKIPPED: "Not asked"
};

const FOLLOW_UP_LABEL: Record<Exclude<FollowUpKind, "PARTIAL">, string> = {
  NOT_ASKED: "Not asked yet",
  DECISION: "A take is waiting for a decision",
  REDO: "Marked to ask again",
  REVIEW: "Marked for review"
};

export function followUpLine(item: { kind: FollowUpKind; answered: number; total: number }): string {
  if (item.kind === "PARTIAL") return `${item.answered} of ${item.total} questions answered`;
  return FOLLOW_UP_LABEL[item.kind];
}

export function sectionLabel(section: { code?: string | null; title?: string | null }): string {
  const code = (section.code ?? "").trim();
  const title = (section.title ?? "").trim();
  return code && title ? `${code}. ${title}` : title || code;
}

export function count(n: number, one: string, many = `${one}s`): string {
  return `${n.toLocaleString("en-IN")} ${n === 1 ? one : many}`;
}

export function withheldLine(n: number): string {
  return `${count(n, "recording")} held back by consent`;
}

export function progressLine(report: Pick<FieldVisitReport, "status" | "progress">): string {
  if (report.status === "QUEUED") return REPORT_COPY.queued;
  const progress = report.progress;
  if (!progress || !progress.total || progress.done >= progress.total) return REPORT_COPY.building;
  return `Writing summaries · ${progress.done} of ${progress.total} sections`;
}

export function sizeLine(report: Pick<FieldVisitReport, "pageCount" | "fileSizeBytes">): string {
  const parts: string[] = [];
  if (report.pageCount) parts.push(count(report.pageCount, "page"));
  if (report.fileSizeBytes) {
    const mb = report.fileSizeBytes / (1024 * 1024);
    parts.push(mb >= 1 ? `${mb.toFixed(1)} MB` : `${Math.max(1, Math.round(report.fileSizeBytes / 1024))} KB`);
  }
  return parts.join(" · ");
}

export function workshopLine(workshop: ReportCoverage["workshop"]): string {
  if (!workshop) return "";
  return [workshop.dates, workshop.place, (workshop.crafts ?? []).join(", ")].filter((part) => part && part.trim()).join(" · ");
}

export function byLine(name: string): string {
  return `By ${name}`;
}

export function filedLine(recordings: number): string {
  return recordings ? `${count(recordings, "recording")} filed against this section.` : REPORT_COPY.noRecordings;
}

export function coverageLine(section: CoverageSection): string {
  const parts: [number | undefined, string, string][] = [
    [section.interviews, "interview", "interviews"],
    [section.answered, "answered", "answered"],
    [section.partial, "partly", "partly"],
    [section.skipped, "not asked", "not asked"],
    [section.followUps, "follow-up", "follow-ups"]
  ];
  const line = parts
    .filter(([n]) => (n ?? 0) > 0)
    .map(([n, one, many]) => `${n} ${n === 1 ? one : many}`)
    .join(" · ");
  return line || REPORT_COPY.notAsked;
}

export function downloadLabel(format: ReportFormat): string {
  return `Download ${FORMAT_LABEL[format]}`;
}
