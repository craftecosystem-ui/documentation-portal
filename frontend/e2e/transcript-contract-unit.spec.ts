import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import type { Transcript, TranscriptTurn } from "../lib/transcript/contract";
import { fileName, type FileNameInput } from "../lib/naming";
import { englishPlan } from "../lib/transcript/api";
import { copyAll, copySelected, copySingle } from "../lib/transcript/markdown";
import { downloadWhat, nameForView, QUOTE_CARD_WHAT } from "../lib/transcript/names";
import { safeUrl } from "../lib/transcript/sanitize";
import { statusAction, statusLabel } from "../lib/transcript/status";

const REPO = join(__dirname, "..", "..");
const CONTRACT = JSON.parse(readFileSync(join(REPO, "shared", "transcript-contract.json"), "utf8"));
const VIEW = CONTRACT.examples.TranscriptView as Transcript;
const COPY = CONTRACT.fixtures.copy as Record<string, string>;
const turn = (id: string) => VIEW.turns.find((entry) => entry.id === id) as TranscriptTurn;

test("the web's strings are the shared file, byte for byte", () => {
  const lf = (path: string) => readFileSync(path, "utf8").split("\r\n").join("\n");
  expect(lf(join(REPO, "frontend", "lib", "transcript", "strings.json"))).toBe(lf(join(REPO, "shared", "strings", "transcript.json")));
});

test("the example carries every field the viewer reads", () => {
  const keys: (keyof Transcript)[] = [
    "mediaId", "title", "status", "queueReason", "statusMessage", "version", "languages", "durationMs", "speakerCount", "badges",
    "speakers", "turns", "summary", "quotes", "cost", "audio", "permissions", "readOnly", "revision", "updatedAt"
  ];
  for (const key of keys) expect(VIEW, key).toHaveProperty(key);
  const turnKeys: (keyof TranscriptTurn)[] = [
    "id", "index", "speakerKey", "speakerName", "startMs", "endMs", "language", "text", "textSource", "lowConfidence", "words", "translation", "revision"
  ];
  for (const key of turnKeys) expect(VIEW.turns[0], key).toHaveProperty(key);
  for (const key of ["edit", "retry", "transcribeNow", "ask", "autodraft", "quoteCard", "mapSpeakers"]) expect(VIEW.permissions).toHaveProperty(key);
});

test("Copy all, in each track, is fixtures.copy exactly", () => {
  expect(copyAll(VIEW, "original")).toBe(COPY.all_original);
  expect(copyAll(VIEW, "english")).toBe(COPY.all_english);
  expect(copyAll(VIEW, "both")).toBe(COPY.all_both);
  expect(copyAll(VIEW, "both", false)).toBe(COPY.all_both_no_timestamps);
  expect(COPY.all_both_no_timestamps).not.toContain("`00:");
});

test("Copy selected and the per-turn copy are fixtures.copy exactly", () => {
  expect(copySelected(VIEW, ["turn_b"], "both")).toBe(COPY.selected_both_turn_b);
  expect(copySingle(turn("turn_a"), "original")).toBe(COPY.single_original_turn_a);
  expect(copySingle(turn("turn_a"), "english")).toBe(COPY.single_english_turn_a);
  expect(copySingle(turn("turn_a"), "both")).toBe(COPY.single_both_turn_a);
});

test("each status carries the contract's label and one action", () => {
  for (const row of CONTRACT.enums.pipelineStatus as { value: Transcript["status"]; label: string; action: string | null }[]) {
    expect(statusLabel(row.value)).toBe(row.label);
    const everyone = { status: row.value, permissions: { ...VIEW.permissions, retry: true, transcribeNow: true } };
    const action = statusAction(everyone);
    expect(action === "retry" ? "RETRY" : action === "transcribeNow" ? "TRANSCRIBE_NOW" : null).toBe(row.action);
  }
  expect(statusAction({ status: "QUEUED", permissions: { ...VIEW.permissions, transcribeNow: false } })).toBeNull();
});

test("the sanitiser keeps only http(s) and mailto links", () => {
  expect(safeUrl("https://example.org/a")).toBe("https://example.org/a");
  expect(safeUrl("mailto:a@example.org")).toBe("mailto:a@example.org");
  for (const hostile of ["javascript:alert(1)", " JavaScript:alert(1)", "data:text/html,<script>x</script>", "vbscript:x", "/relative", "//evil.example"]) {
    expect(safeUrl(hostile), hostile).toBe("");
  }
});

test("every file the viewer names is a golden naming row", () => {
  const golden = JSON.parse(readFileSync(join(REPO, "shared", "naming-golden.json"), "utf8")) as { fileNames: { input: FileNameInput & { what: string }; name: string }[] };
  const whats = new Set<string>();
  for (const format of ["md", "docx", "srt", "vtt"] as const) {
    for (const track of ["original", "english", "both"] as const) whats.add(downloadWhat(format, track));
  }
  expect([...whats].sort()).toEqual(["Subtitles-With-Speakers", "Subtitles-With-Speakers-English", "Transcript", "Transcript-Bilingual", "Transcript-English"]);
  for (const what of [...whats, QUOTE_CARD_WHAT]) {
    const row = golden.fileNames.find((entry) => entry.input.what === what);
    expect(row, what).toBeTruthy();
    expect(fileName(row!.input)).toBe(row!.name);
  }
  for (const ext of ["png", "m4a"]) {
    const row = golden.fileNames.find((entry) => entry.input.what === QUOTE_CARD_WHAT && entry.input.ext === ext);
    expect(row, ext).toBeTruthy();
    expect(nameForView(VIEW.title, QUOTE_CARD_WHAT, ext)).toBe(fileName({ ...row!.input, portal: undefined, craft: undefined }));
  }
  expect(nameForView("Group interview · 6 artisans · 1 Jul 2026", "Transcript", "md")).toMatch(/_Group-Interview_2026-07-01_6-Artisans_Transcript\.md$/);
  expect(downloadWhat("srt", "both")).toBe("Subtitles-With-Speakers");
});

test("English pasted whole is copied exactly as fixtures.manualEnglish (contract 3)", () => {
  const manual = CONTRACT.fixtures.manualEnglish as Record<string, string>;
  const pasted: Transcript = { ...VIEW, manualEnglish: manual.text };
  expect(copyAll(pasted, "english")).toBe(manual.all_english);
  expect(copyAll(pasted, "both")).toBe(manual.all_both);
  expect(copyAll(pasted, "both", false)).toBe(manual.all_both_no_timestamps);
  expect(copyAll(pasted, "original")).toBe(COPY.all_original);
  expect(copySelected(pasted, ["turn_b"], "both")).toBe(COPY.selected_both_turn_b);
});

test("the view carries the contract 3 English fields and the plan follows the server's rule", () => {
  expect(VIEW).toHaveProperty("englishNotice", null);
  expect(VIEW).toHaveProperty("manualEnglish", null);
  expect(VIEW.permissions).toHaveProperty("addEnglish");
  expect(CONTRACT.enums.englishNotice).toEqual(["DECLINED", "UNAVAILABLE", "NOT_AUTOMATIC", null]);
  expect(CONTRACT.routes.some((route: { method: string; path: string }) => route.method === "POST" && route.path === "/api/transcripts/{mediaId}/english")).toBe(true);
  const turns = [{ translation: { status: "FAILED" } }, { translation: { status: "ALREADY_ENGLISH" } }, { translation: { status: "FAILED" } }];
  expect(englishPlan(turns, "One.\r\n\r\nTwo.")).toEqual({ paragraphs: 2, turns: 2, aligned: true });
  expect(englishPlan(turns, "One.\n\nTwo.\n\nThree.")).toEqual({ paragraphs: 3, turns: 2, aligned: true });
  expect(englishPlan(turns, "Just one.")).toEqual({ paragraphs: 1, turns: 2, aligned: false });
  expect(englishPlan(turns, "  \n\n ").aligned).toBe(false);
});
