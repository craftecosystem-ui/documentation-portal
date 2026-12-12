import { expect, test } from "@playwright/test";

import { safeOpenUrl } from "@/lib/unifiedSearch";

test("only a web address from the other portal becomes a link", () => {
  expect(safeOpenUrl("https://docs.example/products/fr9")).toBe("https://docs.example/products/fr9");
  expect(safeOpenUrl("javascript:alert(1)")).toBeNull();
  expect(safeOpenUrl("data:text/html,x")).toBeNull();
  expect(safeOpenUrl("/products/fr9")).toBeNull();
  expect(safeOpenUrl(null)).toBeNull();
});
