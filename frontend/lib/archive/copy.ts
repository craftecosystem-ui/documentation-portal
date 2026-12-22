import type { ArchiveAnswer } from "@/lib/archive/api";

export const ASK_COPY = {
  title: "Ask the archive",
  description: "One question across many recordings. Every quote opens where it was said.",
  field: "Your question",
  placeholder: "What did artisans say about natural dyes?",
  ask: "Ask",
  asking: "Asking…",
  shared: "Shared",
  empty: "No questions yet.",
  queued: "Finding the answer…",
  stillWorking: "Still working. Check back in a minute.",
  notCovered: "These recordings don't cover this.",
  share: "Share with people who can read these recordings",
  delete: "Delete",
  confirmDelete: "Delete this answer?",
  deleted: "Answer deleted.",
  showMore: "Show more",
  open: "Open",
  everything: "Everything you can read",
  interviews: "Chosen interviews",
  scope: "Ask about",
  pickInterviews: "Choose interviews",
  pastAnswers: "Earlier answers",
  failed: "Couldn't answer. Ask again.",
  sources: "Sources",
  truncated: "Answered from the closest passages",
  checkAgain: "Check again",
  shareFailed: "Couldn't change sharing. Try again.",
  deleteFailed: "Couldn't delete. Try again.",
  askFailed: "Couldn't ask. Try again.",
  offline: "Asking needs a connection.",
  tooShort: "Ask a longer question.",
  loading: "Loading…",
  loadFailed: "Couldn't load more. Try again.",
  capped: "From the latest 1,000 answers.",
  askAnother: "Ask another",
  answersAbout: (label: string) => `Answers about ${label}`,
  yourAnswers: "Your answers",
  thisRecord: "This record",
  clearScope: "All your answers",
  showAll: (total: number) => `Show all ${total.toLocaleString("en-IN")}`
} as const;

export function sheetTitle(label: string): string {
  return label ? `Ask about ${label}` : ASK_COPY.title;
}

export function withheldLine(count: number): string {
  return count === 1 ? "1 recording held back by consent" : `${count} recordings held back by consent`;
}

export function sourcesLine(answer: Pick<ArchiveAnswer, "recordings">): string {
  return answer.recordings === 1 ? "From 1 recording" : `From ${answer.recordings} recordings`;
}

export function clock(ms: number): string {
  const total = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = total % 60;
  const pad = (n: number) => String(n).padStart(2, "0");
  return hours ? `${hours}:${pad(minutes)}:${pad(seconds)}` : `${minutes}:${pad(seconds)}`;
}

export function moreLine(shown: number, total: number): string {
  return `${shown.toLocaleString("en-IN")} of ${total.toLocaleString("en-IN")}`;
}
