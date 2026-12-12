import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

const read = (...parts: string[]) =>
  readFileSync(join(__dirname, "..", ...parts), "utf8").replace(/\r\n/g, "\n");

const ARTISAN_FORM = read("components", "forms", "ArtisanForm.tsx");
const PAYLOADS = read("lib", "recordPayloads.ts");
const builderSource = (name: string) => {
  const start = PAYLOADS.indexOf(`export function ${name}(`);
  expect(start, `${name} must exist in lib/recordPayloads.ts`).toBeGreaterThan(-1);
  return PAYLOADS.slice(start, PAYLOADS.indexOf("\n}\n", start));
};

function codeOnly(source: string): string {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .split("\n")
    .filter((line) => !line.trim().startsWith("*") && !line.trim().startsWith("//"))
    .join("\n");
}

test("the artisan form collects the craft start date and clears it with an explicit null", () => {
  expect(builderSource("artisanBody"), "an empty box clears the column rather than doing nothing").toContain(
    'craftStartDate: textValue(form, "craftStartDate") || null'
  );
});

test("the months box is a closed 0..11 picker and keeps null and zero apart", () => {
  const code = codeOnly(builderSource("artisanBody"));
  expect(codeOnly(ARTISAN_FORM), "zero is not nothing").not.toMatch(/experienceMonths[^\n]*\|\|\s*null/);
  expect(code, "zero is not nothing").not.toMatch(/experienceMonths[^\n]*\|\|\s*null/);
  expect(code, "the null test is against null, not against truthiness").toContain(
    "experienceMonths: experienceMonthsText === null ? null : Number(experienceMonthsText)"
  );
  expect(code, "and the raw text is read once, so the payload cannot re-test it loosely").toContain(
    'const experienceMonthsText = textValue(form, "experienceMonths");'
  );
});
