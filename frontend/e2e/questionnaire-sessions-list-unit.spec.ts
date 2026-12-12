import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

test("@qf:B36 /questionnaire is the sessions list only when v2 is on", () => {
  const page = readFileSync(join(__dirname, "..", "app", "(protected)", "questionnaire", "page.tsx"), "utf8");
  expect(page).toContain('if (config.v2Enabled && !pathname.startsWith("/questionnaire/builder")) {');
  expect(page).toContain("<SessionsList />");
});
