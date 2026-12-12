import { expect, test } from "@playwright/test";

import { safeNext, sessionEndedHref, signInHref } from "../lib/sessionReturn";

test("sign-in returns only to a path inside the app", () => {
  expect(safeNext("/artisans/a1?tab=media")).toBe("/artisans/a1?tab=media");
  for (const bad of ["https://evil.example/", "//evil.example", "/\\evil", "javascript:alert(1)", "", null, "/login", "/session-ended?next=/x"]) {
    expect(safeNext(bad), String(bad)).toBeNull();
  }
  expect(signInHref("/workshops/w1")).toBe("/login?next=%2Fworkshops%2Fw1");
  expect(signInHref("https://evil.example")).toBe("/login");
  expect(sessionEndedHref("/products")).toBe("/session-ended?next=%2Fproducts");
});
