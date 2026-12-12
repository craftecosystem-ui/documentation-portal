import { expect, test } from "@playwright/test";

import { codeKind, isTwoFactorChallenge, recoveryCodesFileText } from "@/lib/twoFactor";

test("a code's kind is its shape", () => {
  expect(codeKind("123456")).toBe("totp");
  expect(codeKind("123 456")).toBe("totp");
  expect(codeKind("abcd-efgh")).toBe("recovery");
  expect(codeKind("ABCD EFGH")).toBe("recovery");
  expect(codeKind("12345")).toBeNull();
  expect(codeKind("abcd-efg")).toBeNull();
  expect(codeKind("")).toBeNull();
});

test("a challenge is told apart from a session", () => {
  expect(isTwoFactorChallenge({ two_factor_required: true, challenge_token: "t" })).toBe(true);
  expect(isTwoFactorChallenge({ accessToken: "a", user: {} })).toBe(false);
  expect(isTwoFactorChallenge({ two_factor_required: true })).toBe(false);
  expect(isTwoFactorChallenge(null)).toBe(false);
});

test("the recovery-code file carries every code, one per line", () => {
  const text = recoveryCodesFileText(["abcd-efgh", "jkmn-pqrs"], "meera@example.org");
  expect(text).toContain("meera@example.org");
  expect(text.split(/\r?\n/)).toEqual(expect.arrayContaining(["abcd-efgh", "jkmn-pqrs"]));
});
