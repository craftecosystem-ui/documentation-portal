import { createHash } from "node:crypto";
import { existsSync, readFileSync } from "node:fs";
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

test("the two shared craft files carry no portal-specific import", () => {
  for (const file of ["components/forms/CraftSelect.tsx", "lib/craftCatalogue.ts"]) {
    const imports = read(file).match(/from "([^"]+)"/g) ?? [];
    for (const line of imports) {
      expect(
        ["react", "lucide-react", "@/lib/api", "@/lib/unifiedSearch", "@/lib/utils", "@/lib/craftCatalogue", "@/components/ui/AnchoredPopover"].some(
          (allowed) => line === `from "${allowed}"`
        ),
        `${file}: ${line}`
      ).toBe(true);
    }
  }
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

const SIBLING_FRONTEND = [
  process.env.SIBLING_REPO,
  join(ROOT, "..", "..", "designer-portal"),
  "C:/dev/IIT/designer-portal"
]
  .filter((dir): dir is string => Boolean(dir))
  .map((dir) => join(dir, "frontend"))
  .find((dir) => Object.keys(SHARED_DIGESTS).every((file) => existsSync(join(dir, file))));

test("the shared craft files are byte-identical to the designer portal's checkout", () => {
  test.skip(!SIBLING_FRONTEND, "no designer-portal checkout carrying the craft files");
  for (const file of Object.keys(SHARED_DIGESTS)) {
    expect(lf(readFileSync(join(SIBLING_FRONTEND as string, file), "utf8")), file).toBe(lf(read(file)));
  }
});
