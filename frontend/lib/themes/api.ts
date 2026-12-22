import { apiFetch, buildQuery } from "@/lib/api";
import type {
  AnswerCard,
  CodebookDetail,
  CodebookList,
  CodebookOut,
  RecordingCard,
  SuggestionRun,
  ThemeCounts,
  ThemeOut,
  ThemeScopeKind,
  ThemeTag
} from "@/lib/transcript/themes";

export type {
  AnswerCard,
  CodebookDetail,
  CodebookList,
  CodebookOut,
  RecordingCard,
  ScopeKindOption,
  SuggestionRun,
  ThemeOut,
  ThemeScopeKind,
  ThemeTag
} from "@/lib/transcript/themes";
export type { ExportFormat } from "@/lib/transcript/themes";
export {
  activeThemes,
  createTag,
  decideTag,
  deleteTag,
  exportCodebook,
  fetchCodebook,
  listTags,
  themeColour
} from "@/lib/transcript/themes";

export const SUGGEST_MEDIA_MAX = 20;
export const OPTIONS_MAX = 30;
export const POLL_MS = 3000;
export const POLL_LIMIT_MS = 5 * 60 * 1000;
export const QUESTIONNAIRE_OPTIONS = "QUESTIONNAIRE";

export type ScopeOption = { id: string; label: string; sub: string | null };

export type CodebookCreateBody = {
  title: string;
  description?: string;
  scope: ThemeScopeKind;
  scopeId?: string;
  seedQuestionnaireId?: string;
};

export type CodebookPatchBody = { title?: string; description?: string | null; archived?: boolean; version: number };

export type ThemeCreateBody = { name: string; description?: string; colour?: string; parentId?: string };

export type ThemePatchBody = {
  name?: string;
  description?: string | null;
  colour?: string;
  sortOrder?: number;
  parentId?: string | null;
  retired?: boolean;
};

export type RecordingSource = RecordingCard & { counts: ThemeCounts };
export type AnswerSource = AnswerCard & { tags: ThemeTag[] };
export type SourcePage<T> = { items: T[]; nextCursor: string | null };

export type MatrixQuote = { tagId: string; quote: string; startMs: number | null; mediaId: string | null; mediaType: string | null; answerId: string | null };
export type MatrixCell = { accepted: number; quotes: MatrixQuote[] };
export type MatrixRow = {
  key: string;
  interviewId?: string;
  mediaId?: string;
  title: string;
  date: string | null;
  artisans: string[];
  cells: Record<string, MatrixCell>;
};
export type MatrixTheme = { id: string; name: string; colour: string | null; parentId: string | null; total: number };
export type ThemeMatrix = { themes: MatrixTheme[]; rows: MatrixRow[]; rowCount: number; nextCursor: string | null };

export type MatrixCellQuotes = { quotes: MatrixQuote[] };

const send = (method: string, body: unknown): RequestInit => ({
  method,
  headers: { "Content-Type": "application/json" },
  body: JSON.stringify(body)
});

const piece = (value: string) => encodeURIComponent(value);

export type ScopeFilter = { scope: ThemeScopeKind; scopeId: string };

export const listCodebooks = (archived: boolean, q: string, filter: ScopeFilter | null, cursor?: string) =>
  apiFetch<CodebookList>(
    `/themes/codebooks${buildQuery({
      archived: archived ? "true" : undefined,
      q: q.trim() || undefined,
      scope: filter?.scope,
      scopeId: filter?.scopeId,
      cursor
    })}`
  );

export const createCodebook = (body: CodebookCreateBody) => apiFetch<CodebookDetail>("/themes/codebooks", send("POST", body));

export const patchCodebook = (codebookId: string, body: CodebookPatchBody) =>
  apiFetch<CodebookDetail>(`/themes/codebooks/${piece(codebookId)}`, send("PATCH", body));

export const createTheme = (codebookId: string, body: ThemeCreateBody) =>
  apiFetch<ThemeOut>(`/themes/codebooks/${piece(codebookId)}/themes`, send("POST", body));

export const patchTheme = (themeId: string, body: ThemePatchBody) => apiFetch<ThemeOut>(`/themes/${piece(themeId)}`, send("PATCH", body));

export const scopeOptions = (kind: string, q: string) =>
  apiFetch<{ items: ScopeOption[] }>(`/themes/options${buildQuery({ kind, q: q.trim() || undefined })}`);

export const codebookRecordings = (codebookId: string, q: string, cursor: string | null) =>
  apiFetch<SourcePage<RecordingSource>>(
    `/themes/codebooks/${piece(codebookId)}/recordings${buildQuery({ q: q.trim() || undefined, cursor: cursor ?? undefined })}`
  );

export const codebookAnswers = (codebookId: string, interviewId: string, cursor: string | null) =>
  apiFetch<SourcePage<AnswerSource>>(
    `/themes/codebooks/${piece(codebookId)}/answers${buildQuery({ interviewId: interviewId || undefined, cursor: cursor ?? undefined })}`
  );

export const requestSuggestions = (codebookId: string, mediaIds: string[], clientKey: string) =>
  apiFetch<SuggestionRun>(`/themes/codebooks/${piece(codebookId)}/suggestions`, send("POST", { mediaIds, clientKey }));

export const fetchSuggestionRun = (runId: string) => apiFetch<SuggestionRun>(`/themes/suggestions/${piece(runId)}`);

export const fetchMatrix = (codebookId: string, cursor: string | null) =>
  apiFetch<ThemeMatrix>(`/themes/codebooks/${piece(codebookId)}/matrix${buildQuery({ cursor: cursor ?? undefined })}`);

export const fetchMatrixCell = (codebookId: string, themeId: string, row: string) =>
  apiFetch<MatrixCellQuotes>(`/themes/codebooks/${piece(codebookId)}/matrix/cell${buildQuery({ themeId, row })}`);

export function runSettled(run: SuggestionRun): boolean {
  return run.status === "DONE" || run.status === "FAILED";
}

export function newClientKey(): string {
  return typeof crypto !== "undefined" && "randomUUID" in crypto ? crypto.randomUUID() : `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}
