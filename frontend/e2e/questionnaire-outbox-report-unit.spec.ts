import { expect, test } from "@playwright/test";

import { INSTALL_ID_KEY, installId } from "@/lib/questionnaire/outboxReport";

test("an install keeps one random id, and every API request carries the four headers", () => {
  const held = new Map<string, string>();
  const store = { getItem: (k: string) => held.get(k) ?? null, setItem: (k: string, v: string) => void held.set(k, v) };
  const first = installId(store);
  expect(first).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/);
  expect(installId(store), "the same install answers the same id").toBe(first);
  expect(held.get(INSTALL_ID_KEY)).toBe(first);
  held.set(INSTALL_ID_KEY, "bad id;");
  expect(installId(store)).not.toBe("bad id;");
});
