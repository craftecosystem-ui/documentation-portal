import { expect, test } from "@playwright/test";

import { canAccessRoute } from "@/lib/permissions";
import type { User } from "@/lib/types";

const person = (mayTranscribeRecordings: boolean) => ({ role: "RESEARCHER", mayTranscribeRecordings }) as User;

test("the page needs the right, and a single recording opens for a person it was shared with", () => {
  expect(canAccessRoute(person(false), "/transcribe-recordings")).toBe(false);
  expect(canAccessRoute(person(true), "/transcribe-recordings")).toBe(true);
  expect(canAccessRoute(person(false), "/transcribe-recordings/m1")).toBe(true);
  expect(canAccessRoute(null, "/transcribe-recordings/m1")).toBe(false);
});
