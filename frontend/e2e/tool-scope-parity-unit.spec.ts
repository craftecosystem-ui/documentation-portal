import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { toolArtisanNames } from "@/lib/toolArtisans";
import type { ToolDocumentation } from "@/lib/types";

const ROOT = join(__dirname, "..", "..");
const read = (rel: string) => readFileSync(join(ROOT, rel), "utf8").replace(/\r\n/g, "\n");
const vectors = JSON.parse(read("shared/tool-scope-vectors.json")) as {
  artisanNames: { case: string; tool: ToolDocumentation; expected: string | null }[];
};

for (const row of vectors.artisanNames) {
  test(`artisan names: ${row.case}`, () => {
    expect(toolArtisanNames(row.tool)).toBe(row.expected);
  });
}
