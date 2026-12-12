import { expect, test } from "@playwright/test";

import { dangerZoneVisible } from "@/components/records/dangerZoneRules";
import { CONTENT_ADMIN_ROLES } from "@/lib/permissions";
import type { User } from "@/lib/types";

const user = (role: string): User => ({ id: role, email: `${role}@example.org`, name: role, role }) as unknown as User;

test("content admins see the card, admin view or not", () => {
  for (const role of CONTENT_ADMIN_ROLES) {
    expect(dangerZoneVisible(user(role)), role).toBe(true);
  }
  expect(dangerZoneVisible.length).toBe(1);
  expect(dangerZoneVisible(user("MINISTRY_ADMIN"))).toBe(true);
});

test("no other role ever sees it", () => {
  for (const role of ["RESEARCHER", "DESIGNER", "PROFESSOR"]) {
    expect(dangerZoneVisible(user(role)), role).toBe(false);
  }
  expect(dangerZoneVisible(null)).toBe(false);
});
