import { expect, test } from "@playwright/test";

import { OTP_LENGTH, emptyDigits, enterDigits, isCompleteCode, joinDigits } from "@/lib/otp";
import { twoFactorView, type TwoFactorStatus } from "@/lib/twoFactor";

test("the code is exactly six digits", () => {
  expect(OTP_LENGTH).toBe(6);
  expect(emptyDigits()).toEqual(["", "", "", "", "", ""]);
  expect(isCompleteCode("123456")).toBe(true);
  expect(isCompleteCode("12345")).toBe(false);
  expect(isCompleteCode("1234567")).toBe(false);
  expect(isCompleteCode("12345a")).toBe(false);
  expect(isCompleteCode("12 456")).toBe(false);
});

test("typing advances one box at a time", () => {
  let state = { digits: emptyDigits(), focus: 0 };
  for (const digit of "4826") state = enterDigits(state.digits, state.focus, digit);
  expect(joinDigits(state.digits)).toBe("4826");
  expect(state.focus).toBe(4);
  state = enterDigits(state.digits, 4, "1");
  state = enterDigits(state.digits, state.focus, "9");
  expect(joinDigits(state.digits)).toBe("482619");
  expect(state.focus).toBe(5);
});

test("a pasted six-digit code fills every box from the first, whichever box had focus", () => {
  const pasted = enterDigits(emptyDigits(), 3, "123 456");
  expect(pasted.digits).toEqual(["1", "2", "3", "4", "5", "6"]);
  expect(pasted.focus).toBe(5);
  expect(isCompleteCode(joinDigits(pasted.digits))).toBe(true);
  expect(joinDigits(enterDigits(emptyDigits(), 0, "Your code is 987654, valid 30s").digits)).toBe("987654");
});

const off: TwoFactorStatus = { enabled: false, pending: false, recovery_codes_remaining: 0, enabled_at: null };
const pendingOnly: TwoFactorStatus = { ...off, pending: true };
const on: TwoFactorStatus = { enabled: true, pending: false, recovery_codes_remaining: 8, enabled_at: "2026-10-17T09:00:00Z" };

test("only a verified code turns the switch on", () => {
  expect(twoFactorView(off, false)).toBe("off");
  expect(twoFactorView(off, true)).toBe("setting-up");
  expect(twoFactorView(pendingOnly, false)).toBe("off");
  expect(twoFactorView(on, false)).toBe("on");
  expect(twoFactorView(null, false)).toBe("off");
});
