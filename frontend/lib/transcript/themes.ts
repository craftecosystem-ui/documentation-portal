import { apiFetch, buildQuery } from "@/lib/api";
import { exportFilename } from "@/lib/naming";

import { fetchTranscriptFile, saveBlob } from "./api";

export type ThemeScopeKind = "REPOSITORY" | "WORKSHOP" | "DESIGN_WORKSHOP" | "CRAFT";
export type ThemeTagStatus = "SUGGESTED" | "ACCEPTED" | "REJECTED";
export type ThemeTagOrigin = "RESEARCHER" | "SUGGESTION";
export type PersonRef = { id: string; name: string } | null;

export type ThemeCounts = { accepted: number; suggested: number };

export type ThemeOut = {
  id: string;
  codebookId: string;
  parentId: string | null;
  name: string;
  description: string | null;
  colour: string | null;
  sortOrder: number;
  sourceSectionId: string | null;
  retired: boolean;
  counts: ThemeCounts;
};

export type CodebookOut = {
  id: string;
  title: string;
  description: string | null;
  scope: ThemeScopeKind;
  scopeId: string | null;
  scopeLabel: string;
  seedQuestionnaire: { id: string; title: string } | null;
  archived: boolean;
  version: number;
  createdBy: PersonRef;
  createdAt: string | null;
  updatedAt: string | null;
  canEdit: boolean;
  themeCount: number;
};

export type SuggestionRunStatus = "QUEUED" | "RUNNING" | "DONE" | "FAILED";

export type SuggestionRun = {
  id: string;
  codebookId: string;
  status: SuggestionRunStatus;
  suggested: number;
  withheld: number;
  skipped: number;
  error: string | null;
  mediaIds: string[];
  createdAt: string | null;
  finishedAt: string | null;
};

export type CodebookDetail = CodebookOut & {
  themes: ThemeOut[];
  palette: string[];
  suggestionsEnabled: boolean;
  recentRuns: SuggestionRun[];
};

export type ScopeKindOption = { kind: ThemeScopeKind; label: string };

export type CodebookList = { items: CodebookOut[]; nextCursor: string | null; scopes: ScopeKindOption[] };

export type RecordingCard = {
  mediaId: string;
  title: string;
  recordedAt: string | null;
  mediaType: string | null;
  interviewId: string | null;
  interviewTitle: string | null;
  artisans: string[];
};

export type AnswerCard = {
  answerId: string;
  revisionId: string | null;
  text: string;
  question: string;
  questionCode: string | null;
  sectionId: string | null;
  sectionTitle: string | null;
  interviewId: string;
  interviewTitle: string;
  interviewDate: string | null;
  who: string | null;
};

export type ThemeTag = {
  id: string;
  theme: { id: string; name: string; colour: string | null; codebookId: string; codebookTitle: string | null };
  origin: ThemeTagOrigin;
  status: ThemeTagStatus;
  target: "PASSAGE" | "ANSWER";
  mediaId: string | null;
  versionId: string | null;
  startTurnId: string | null;
  endTurnId: string | null;
  startMs: number | null;
  endMs: number | null;
  quote: string | null;
  transcriptChanged: boolean;
  recording: RecordingCard | null;
  answerId: string | null;
  answerRevisionId: string | null;
  answer: AnswerCard | null;
  answerChanged: boolean;
  confidence: number | null;
  rationale: string | null;
  note: string | null;
  createdBy: PersonRef;
  decidedBy: PersonRef;
  decidedAt: string | null;
  createdAt: string | null;
  canDelete: boolean;
};

export type TagPage = { items: ThemeTag[]; nextCursor: string | null };

export type TagQuery = {
  mediaId?: string;
  answerId?: string;
  themeId?: string;
  codebookId?: string;
  status?: ThemeTagStatus;
  cursor?: string | null;
  limit?: number;
};

export type PassageTagBody = { themeId: string; mediaId: string; startTurnId: string; endTurnId: string; note?: string };
export type AnswerTagBody = { themeId: string; answerId: string; note?: string };

const send = (method: string, body?: unknown): RequestInit => ({
  method,
  headers: { "Content-Type": "application/json" },
  ...(body === undefined ? {} : { body: JSON.stringify(body) })
});

const piece = (value: string) => encodeURIComponent(value);

export async function codebooksForRecording(mediaId: string): Promise<CodebookOut[]> {
  const items: CodebookOut[] = [];
  let cursor: string | undefined;
  do {
    const page: CodebookList = await apiFetch<CodebookList>(`/themes/codebooks${buildQuery({ mediaId, cursor })}`);
    items.push(...page.items);
    cursor = page.nextCursor ?? undefined;
  } while (cursor);
  return items;
}

export const fetchCodebook = (codebookId: string) => apiFetch<CodebookDetail>(`/themes/codebooks/${piece(codebookId)}`);

export const listTags = (query: TagQuery) =>
  apiFetch<TagPage>(
    `/themes/tags${buildQuery({
      mediaId: query.mediaId,
      answerId: query.answerId,
      themeId: query.themeId,
      codebookId: query.codebookId,
      status: query.status,
      cursor: query.cursor ?? undefined,
      limit: query.limit
    })}`
  );

export const createTag = (body: PassageTagBody | AnswerTagBody) => apiFetch<ThemeTag>("/themes/tags", send("POST", body));

export const decideTag = (tagId: string, decision: "ACCEPT" | "REJECT", note?: string) =>
  apiFetch<ThemeTag>(`/themes/tags/${piece(tagId)}/decision`, send("POST", note ? { decision, note } : { decision }));

export const deleteTag = (tagId: string) => apiFetch<void>(`/themes/tags/${piece(tagId)}`, { method: "DELETE" });

export function activeThemes(themes: ThemeOut[]): ThemeOut[] {
  return themes.filter((theme) => !theme.retired);
}

export function themeColour(colour: string | null | undefined): string {
  return colour && /^#[0-9A-Fa-f]{6}$/.test(colour) ? colour : "#64748B";
}

export type ExportFormat = "xlsx" | "csv";

const EXPORT_ENTITY: Record<ThemeScopeKind, string> = {
  REPOSITORY: "Dataset",
  WORKSHOP: "Workshop",
  DESIGN_WORKSHOP: "Workshop",
  CRAFT: "Craft"
};

export type CodebookExport = { fileName: string };

export async function exportCodebook(codebook: Pick<CodebookOut, "id" | "title" | "scope">, format: ExportFormat): Promise<CodebookExport> {
  const file = await fetchTranscriptFile(
    `/themes/codebooks/${piece(codebook.id)}/export${buildQuery({ format })}`,
    exportFilename(EXPORT_ENTITY[codebook.scope], "Themes", format, { subject: codebook.title })
  );
  saveBlob(file.blob, file.fileName);
  return { fileName: file.fileName };
}
