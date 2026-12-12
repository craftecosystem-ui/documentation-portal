import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { questionnaireStrings } from "@/lib/strings/questionnaire";
import { qs } from "@/lib/strings/qs";

const ROOT = join(__dirname, "..", "..");

test("@qf:B37 the generated strings module holds every shared key with the shared words", () => {
  const shared = (JSON.parse(readFileSync(join(ROOT, "shared", "strings", "questionnaire.json"), "utf8")) as { strings: Record<string, string> }).strings;
  expect(Object.keys(questionnaireStrings).sort()).toEqual(Object.keys(shared).sort());
  for (const [key, text] of Object.entries(shared)) {
    const names = [...text.matchAll(/\{(\w+)\}/g)].map((m) => m[1]);
    const vars = Object.fromEntries(names.map((n) => [n, `<${n}>`]));
    expect(qs(key as keyof typeof questionnaireStrings, vars), key).toBe(text.replace(/\{(\w+)\}/g, (_w, n: string) => `<${n}>`));
  }
});
