import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import {
  completenessSentence,
  evaluateCompleteness,
  type CompletenessRules
} from "@/lib/completenessCore";

const ROOT = join(__dirname, "..", "..");
const read = (...parts: string[]) => readFileSync(join(ROOT, ...parts), "utf-8").split("\r\n").join("\n");

test("the shared vectors hold", () => {
  const rules = JSON.parse(read("shared", "record-completeness.json")) as CompletenessRules;
  expect(rules.vectors.length).toBeGreaterThan(0);
  for (const vector of rules.vectors) {
    const block = evaluateCompleteness(vector.kind, vector.record, vector.counts, rules);
    expect(block.filled).toBe(vector.expect.filled);
    expect(block.total).toBe(vector.expect.total);
    expect(block.missing.map((item) => item.key)).toEqual(vector.expect.missing);
    expect(block.requiredMissing).toBe(vector.expect.requiredMissing);
    expect(completenessSentence(block)).toBe(vector.expect.sentence);
  }
});
