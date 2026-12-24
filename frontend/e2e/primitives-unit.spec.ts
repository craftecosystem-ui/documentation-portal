import { expect, test } from "@playwright/test";

import { twoFactorView, type TwoFactorStatus } from "@/lib/twoFactor";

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
