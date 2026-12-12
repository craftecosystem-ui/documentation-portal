import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

const read = (...parts: string[]) => readFileSync(join(__dirname, "..", ...parts), "utf8");

const PAGE = read("app", "(protected)", "questionnaire", "page.tsx");
const BUILDER = read("components", "questionnaires", "InstrumentBuilder.tsx");
const TYPES = read("lib", "types.ts");

function codeOnly(source: string): string {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .split("\n")
    .filter((line) => !line.trim().startsWith("*") && !line.trim().startsWith("//"))
    .join("\n");
}

const CODE = codeOnly(`${PAGE}\n${BUILDER}`);

function region(start: string, end: string): string {
  const from = CODE.indexOf(start);
  expect(from, `${start} is not in this file`).toBeGreaterThan(-1);
  const to = CODE.indexOf(end, from);
  expect(to, `${end} does not follow ${start}`).toBeGreaterThan(from);
  return CODE.slice(from, to);
}

const countOf = (source: string, pattern: RegExp) => (source.match(pattern) ?? []).length;

test("the consented recorder stays inside startRecording and nothing dictated can reach it", () => {
  const recorder = region("async function startRecording(", "function stopRecording(");
  expect(recorder, "the consented recorder is where the consented recorder has always been").toMatch(
    /getUserMedia/
  );
  expect(recorder).toMatch(/new MediaRecorder\(/);
  expect(countOf(CODE, /getUserMedia/g), "exactly one microphone stream is opened on this page").toBe(1);
  expect(countOf(CODE, /new MediaRecorder\(/g), "and exactly one recorder is constructed").toBe(1);
  expect(CODE, "the interview clips are still uploaded and still transcribed").toMatch(/alwaysTranscribe: true/);
});

test("a section title edited in the builder still submits, and re-seeds when the server moves it", () => {
  expect(CODE).toMatch(/function SectionTitleField\(\{ section \}: \{ section: QuestionnaireSection \}\)/);
  expect(CODE, "it submits under the name updateSection reads").toMatch(/<DictatedTextInput\s+name="title"/);
  expect(CODE, "and it re-seeds on the row's identity AND its title").toMatch(
    /useEffect\(\(\) => \{\s*setValue\(section\.title\);\s*\}, \[section\.id, section\.title\]\);/
  );
});

test("the question type declares the four columns the server already sends", () => {
  const question = TYPES.slice(
    TYPES.indexOf("export type QuestionnaireQuestion = {"),
    TYPES.indexOf("export type QuestionnaireSection = {")
  );
  expect(question).toMatch(/helpText\?: string \| null;/);
  expect(question).toMatch(/isRequired\?: boolean;/);
  expect(question).toMatch(/retiredAt\?: string \| null;/);
  expect(question).toMatch(/supersededById\?: string \| null;/);
});
