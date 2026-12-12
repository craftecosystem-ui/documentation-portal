import { expect, test } from "@playwright/test";

import { overrideTargets } from "@/components/tasks/TaskPrimitives";
import { isAdmin, ROLE_RANK } from "@/lib/permissions";
import type { User, UserRole } from "@/lib/types";

const ALL_ROLES = Object.keys(ROLE_RANK) as UserRole[];

function user(role: UserRole): User {
  return { id: "u1", name: "Somebody", email: "somebody@example.org", role } as User;
}

test.describe("the gate — who is offered the override at all", () => {
  test("exactly the two administrative tiers, and nobody else", () => {
    const admitted = ALL_ROLES.filter((role) => isAdmin(user(role))).sort();
    expect(admitted).toEqual(["ADMIN", "MASTER_ADMIN"]);
  });
});

test.describe("which moves the board offers, and which it refuses", () => {
  test("a cancelled task offers nothing — withdrawal is not this board's to undo", () => {
    expect(overrideTargets("CANCELLED")).toEqual([]);
  });
});
