import { createHash } from "node:crypto";

import { expect, test } from "@playwright/test";

import { sha256Hex } from "@/lib/hashFile";

test("@qf:B14 the streaming sha256 matches a whole-file digest across slice boundaries", async () => {
  const bytes = new Uint8Array(9 * 1024 * 1024 + 123).map((_, i) => i % 251);
  const expected = createHash("sha256").update(bytes).digest("hex");
  expect(await sha256Hex(new Blob([bytes]))).toBe(expected);
});
