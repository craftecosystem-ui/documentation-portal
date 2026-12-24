import { expect, test } from "@playwright/test";

import { safeInternalHref } from "@/lib/dataExplorer/goLinks";

test("a go page only follows links inside the portal", () => {
  expect(safeInternalHref("/artisans/a1")).toBe("/artisans/a1");
  expect(safeInternalHref("//evil.example")).toBeNull();
  expect(safeInternalHref("https://evil.example")).toBeNull();
  expect(safeInternalHref(null)).toBeNull();
});
