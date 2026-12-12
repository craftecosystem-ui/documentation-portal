import { expect, test } from "@playwright/test";

import { accessRefusalCode, isAccessPending } from "@/lib/accessRoster";
import { ApiError } from "@/lib/api";

function refusal(code: string, message: string): ApiError {
  return new ApiError(403, message, { detail: { code, message } });
}

test.describe("the two refusals — the ruling this feature turns on", () => {
  test("a pending refusal is recognised by its code, not by its prose", () => {
    const error = refusal("ACCESS_PENDING", "Your access request is awaiting approval by an administrator.");
    expect(accessRefusalCode(error)).toBe("ACCESS_PENDING");
    expect(isAccessPending(error)).toBe(true);
  });

  test("a wrong password carries no code, so the sign-in page cannot draw it as waiting", () => {
    const error = new ApiError(401, "Invalid email or password", { detail: "Invalid email or password" });
    expect(accessRefusalCode(error)).toBeNull();
    expect(isAccessPending(error)).toBe(false);
  });
});
