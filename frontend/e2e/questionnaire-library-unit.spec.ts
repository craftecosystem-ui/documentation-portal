import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { ApiError } from "@/lib/api";
import {
  isOffline,
  libraryClient,
  listCacheKey,
  readFormsCache,
  savedCopyLine,
  writeFormsCache
} from "@/lib/questionnaireLibrary";
import { addDraftQuestion, addDraftSection, draftSummary, getDraft, isDraftId, listDrafts, newDraft, sendDraft } from "@/lib/questionnaireDraftForms";

const root = join(__dirname, "..");
const read = (...parts: string[]) => readFileSync(join(root, ...parts), "utf8");
const FORM_PAGE = read("app", "(protected)", "questionnaires", "[id]", "page.tsx");
const UPLOAD = read("components", "questionnaires", "WorkbookUploadDialog.tsx");
const WORKBOOK_API = read("components", "questionnaires", "workbookApi.ts");

function recorder() {
  const calls: { method: string; path: string; body: unknown; headers: Headers }[] = [];
  const fetcher = async <T>(path: string, init: RequestInit = {}): Promise<T> => {
    calls.push({ method: init.method ?? "GET", path, body: init.body ? JSON.parse(String(init.body)) : null, headers: new Headers(init.headers) });
    return {} as T;
  };
  return { calls, client: libraryClient(fetcher) };
}

test("@qf:B32 the default form is an admin's switch", async () => {
  const { calls, client } = recorder();
  await client.setDefault("q1", true);
  expect(calls[0]).toMatchObject({ method: "PUT", path: "/questionnaires/q1/default", body: { isDefault: true } });
  expect(FORM_PAGE).toContain("{can.setDefault ? (");
  expect(FORM_PAGE).toContain('label="Default form"');
});

test("@qf:A2 a hand-filled workbook: kind, workshop, and its answers as uploaded sessions", () => {
  expect(WORKBOOK_API).toContain('if (options?.kind) body.append("kind", options.kind);');
  expect(WORKBOOK_API).toContain('if (options?.workshopId) body.append("workshopId", options.workshopId);');
  expect(UPLOAD).toContain("Each answer column becomes an uploaded session.");
  expect(UPLOAD).toContain('ariaLabel="Workshop for the answers"');
  const report = read("components", "questionnaires", "UploadReport.tsx");
  expect(report).toContain('{ label: "answers imported", value: report.answersImported ?? 0 }');
  expect(report).toContain('provenance.action === "answersImported"');
});

test("@qf:A16 a form reads offline from this account's saved copy, never another account's", () => {
  const data = new Map<string, string>();
  const store = { getItem: (k: string) => data.get(k) ?? null, setItem: (k: string, v: string) => void data.set(k, v), removeItem: (k: string) => void data.delete(k) };
  const form = { id: "f1", title: "2nd Craft Toolkit", isActive: true, isDefault: false, sections: [] };
  const key = listCacheKey("mine", { kind: null });
  writeFormsCache("u1", { list: { key, forms: [form] }, form }, store, new Date("2026-10-22T04:42:00Z"));
  expect(readFormsCache("u1", store)?.lists[key]?.map((f) => f.id)).toEqual(["f1"]);
  expect(readFormsCache("u1", store)?.forms.f1?.title).toBe("2nd Craft Toolkit");
  expect(readFormsCache("u2", store)).toBeNull();
  expect(data.size).toBe(0);
  expect(isOffline(new TypeError("Failed to fetch"))).toBe(true);
  expect(isOffline(new ApiError(403, "No", null))).toBe(false);
  expect(savedCopyLine("2026-10-22T04:42:00Z")).toBe("Offline · saved copy from 22 Oct, 10:12 am.");
});

test("@qf:A15 a form written offline is sent in order, remapping its temporary ids, and resumes where it stopped", async () => {
  const data = new Map<string, string>();
  const store = { getItem: (k: string) => data.get(k) ?? null, setItem: (k: string, v: string) => void data.set(k, v), removeItem: (k: string) => void data.delete(k) };
  let draft = newDraft("u1", { title: "Village market survey", kind: "MARKET_SURVEY" }, store);
  expect(isDraftId(draft.tempId)).toBe(true);
  draft = addDraftSection(draft, "A", "Stalls", store);
  draft = addDraftQuestion(draft, draft.sections[0].tempId, "What do you sell?", true, store);
  draft = addDraftQuestion(draft, draft.sections[0].tempId, "Since when?", false, store);
  expect(listDrafts("u2", store)).toEqual([]);
  expect(draftSummary(draft)).toBe("1 section · 2 questions");

  const calls: { path: string; body: Record<string, unknown> }[] = [];
  let failAt = 3;
  const fetcher = async <T>(path: string, init: RequestInit = {}): Promise<T> => {
    calls.push({ path, body: JSON.parse(String(init.body)) });
    if (calls.length === failAt) throw new TypeError("Failed to fetch");
    const id = path === "/questionnaires" ? "f-real" : path === "/questionnaire/sections" ? "s-real" : `q-real-${calls.length}`;
    return { id } as T;
  };
  expect(await sendDraft(draft, fetcher, store)).toBeNull();
  const held = getDraft("u1", draft.tempId, store)!;
  expect(held.serverId).toBe("f-real");
  expect(held.sections[0].serverId).toBe("s-real");
  failAt = 0;
  expect(await sendDraft(held, fetcher, store)).toBe("f-real");
  expect(calls.map((c) => c.path)).toEqual(["/questionnaires", "/questionnaire/sections", "/questionnaire/questions", "/questionnaire/questions", "/questionnaire/questions"]);
  expect(calls[1].body).toMatchObject({ questionnaireId: "f-real", code: "A" });
  expect(calls[4].body).toMatchObject({ sectionId: "s-real", prompt: "Since when?" });
  expect(listDrafts("u1", store)).toEqual([]);
});
