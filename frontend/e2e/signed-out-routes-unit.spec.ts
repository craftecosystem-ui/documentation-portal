import { expect, test } from "@playwright/test";

import { isSignedOutRoute } from "@/lib/session";

test("the signed-out pages are known, and the app's own pages are not", () => {
  for (const path of ["/", "/login/", "/report-share/abc"]) {
    expect(isSignedOutRoute(path), path).toBe(true);
  }
  for (const path of ["/dashboard", "/loginx"]) {
    expect(isSignedOutRoute(path), path).toBe(false);
  }
});
