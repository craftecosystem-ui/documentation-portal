import { expect, test } from "@playwright/test";

import { isSignedOutRoute } from "@/lib/session";

test("the signed-out pages are known, and the app's own pages are not", () => {
  for (const path of ["/", "/login", "/login/", "/login/callback", "/forgot-password", "/set-password", "/terms", "/report-share/abc", "/report-schedule/x"]) {
    expect(isSignedOutRoute(path), path).toBe(true);
  }
  for (const path of ["/dashboard", "/data", "/loginx", "/terms-of-use", "/questionnaire"]) {
    expect(isSignedOutRoute(path), path).toBe(false);
  }
});
