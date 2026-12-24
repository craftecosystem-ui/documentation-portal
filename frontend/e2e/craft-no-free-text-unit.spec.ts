import { createHash } from "node:crypto";
import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { reviewEditableFields } from "@/components/review/reviewEditFields";

const ROOT = join(__dirname, "..");
const read = (rel: string) => readFileSync(join(ROOT, rel), "utf8");

test("a review edit offers no typed craft, on the web or on Android", () => {
  for (const type of ["artisan", "workshop", "product", "tool", "process", "questionnaire", "media"]) {
    expect(reviewEditableFields(type).map((field) => field.key).filter((key) => /craft/i.test(key)), type).toEqual([]);
  }
  const android = readFileSync(join(ROOT, "..", "android/app/src/main/java/com/fieldrepository/app/MainActivity.kt"), "utf8");
  expect(android).not.toMatch(/ReviewField\("craft/);
});

const SHARED_DIGESTS: Record<string, string> = {
  "components/forms/CraftSelect.tsx": "f891d3054bce0aee4ad60a277fd9dfefc80cb6294fc0ed4db106a741ffdeed61",
  "lib/craftCatalogue.ts": "5c31b2fe1afeed68ee9c2641abd8f26998e6a7f564794e18496cd79096e94587",
  "e2e/fixtures/craft-catalogue.json": "33ee1b2655d0fa558f9d8c3a147cc056c434d4d867a81c966a99406be824c572"
};
const lf = (text: string) => text.replace(/\r\n/g, "\n");

test("the shared craft files match the pinned digests both portals carry", () => {
  for (const [file, digest] of Object.entries(SHARED_DIGESTS)) {
    expect(createHash("sha256").update(lf(read(file)), "utf8").digest("hex"), file).toBe(digest);
  }
});
