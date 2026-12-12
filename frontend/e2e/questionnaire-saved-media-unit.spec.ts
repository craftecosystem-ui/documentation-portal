import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

const read = (...parts: string[]) => readFileSync(join(__dirname, "..", ...parts), "utf8");
const PAGE = read("app", "(protected)", "questionnaire", "page.tsx");
const ROUTE = readFileSync(
  join(__dirname, "..", "..", "backend", "app", "api", "routes", "questionnaire.py"),
  "utf8"
);

function stripComments(source: string): string {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .split("\n")
    .filter((line) => !line.trim().startsWith("*") && !line.trim().startsWith("//"))
    .join("\n");
}

const CODE = stripComments(PAGE);

function region(start: string, end: string): string {
  const from = CODE.indexOf(start);
  expect(from, `expected to find ${start}`).toBeGreaterThan(-1);
  const to = CODE.indexOf(end, from);
  expect(to, `expected ${end} to follow ${start}`).toBeGreaterThan(from);
  return CODE.slice(from, to);
}

test("e. the shared-entry banner counts recordings as well as responses", () => {
  const summary = region("function sharedEntrySummary(", "const ARTISAN_SET_TAKEN");
  expect(summary).toMatch(/function sharedEntrySummary\(responses: number, recordings: number\): string/);
  expect(summary).toMatch(/if \(responses && recordings\) return `\$\{clips\} and \$\{answers\}\.`;/);
  expect(summary).toMatch(/if \(recordings\) return `\$\{clips\}, no typed answers\.`;/);
  expect(summary).toMatch(/if \(responses\) return `\$\{answers\}, no recordings\.`;/);
  expect(summary).toMatch(/return "Nothing recorded yet\.";/);
  expect(CODE).toMatch(/const recordings = existingEntry\?\.media \?\? \[\];/);
  expect(CODE).toMatch(/\{existingEntryTally\.summary\}/);
});

test("f. the client branches on the server's code, not on its prose", () => {
  expect(CODE).toMatch(/const ARTISAN_SET_TAKEN = "artisan_set_taken";/);
  expect(CODE).toMatch(/const MERGE_ANSWER_CONFLICT = "merge_answer_conflict";/);
  expect(ROUTE).toContain('_DUPLICATE_SET_CODE = "artisan_set_taken"');
  expect(ROUTE).toContain('_MERGE_CONFLICT_CODE = "merge_answer_conflict"');
  expect(ROUTE).toContain('@questionnaire_router.post("/interviews/{interview_id}/merge-into/{target_id}")');
  const detail = region("function conflictDetail(", "function artisanSetHolder(");
  expect(detail).toMatch(/if \(!\(error instanceof ApiError\) \|\| error\.status !== 409\) return null;/);
  expect(detail).toMatch(/const detail = \(payload as \{ detail\?: unknown \}\)\.detail;/);
  expect(detail).toMatch(/Array\.isArray\(detail\)/);
});

test("f. a null holder falls back to the server's message rather than offering nothing-shaped", () => {
  const holder = region("function artisanSetHolder(", "function mergeAnswerConflicts(");
  expect(holder).toMatch(/if \(typeof id !== "string" \|\| !id\) return null;/);
  expect(CODE).toMatch(/if \(!holder\) return false;/);
  expect(CODE).toMatch(/if \(!handled\) setError\(err instanceof Error \? err\.message : "Unable to save interview"\);/);
});
