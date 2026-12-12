import { expect, test } from "@playwright/test";

import { CONTENT_ADMIN_ROLES, canManageQuestionnaire, isAdmin, isContentAdmin, mayDeleteQuestionnaire, mayEditQuestionnaire } from "@/lib/permissions";
import type { User, UserRole } from "@/lib/types";

function user(role: UserRole): User {
  return { id: "u1", email: "someone@example.org", name: "Someone", role } as User;
}

test("the content admins are the three admin tiers by name, and isAdmin is not widened", () => {
  expect([...CONTENT_ADMIN_ROLES].sort()).toEqual(["ADMIN", "MASTER_ADMIN", "MINISTRY_ADMIN"]);
  const roles: UserRole[] = ["CROWDSOURCE_VOLUNTEER", "FIELD_CONTRIBUTOR", "RESEARCHER", "PROFESSOR", "ADMIN", "MASTER_ADMIN"];
  for (const role of roles) {
    expect(isContentAdmin(user(role)), role).toBe(role === "ADMIN" || role === "MASTER_ADMIN");
    expect(isAdmin(user(role)), role).toBe(role === "ADMIN" || role === "MASTER_ADMIN");
  }
  expect(isContentAdmin(null)).toBe(false);
});

test("a questionnaire is deleted from by its author or a content admin, and nobody else (22 Oct 2026)", () => {
  expect(mayDeleteQuestionnaire({ ...user("PROFESSOR"), id: "author" }, "author")).toBe(true);
  for (const role of ["ADMIN", "MASTER_ADMIN", "MINISTRY_ADMIN"] as UserRole[]) {
    expect(mayDeleteQuestionnaire(user(role), "author"), role).toBe(true);
  }
  for (const role of ["CROWDSOURCE_VOLUNTEER", "FIELD_CONTRIBUTOR", "RESEARCHER", "PROFESSOR"] as UserRole[]) {
    expect(mayDeleteQuestionnaire(user(role), "author"), role).toBe(false);
  }
  expect(mayDeleteQuestionnaire(null, "author")).toBe(false);
  expect(mayDeleteQuestionnaire(user("PROFESSOR"), null)).toBe(false);
});

test("a questionnaire is edited by its author or a content admin, and no other manager (22 Oct 2026)", () => {
  expect(mayEditQuestionnaire({ ...user("PROFESSOR"), id: "author" }, "author")).toBe(true);
  expect(mayEditQuestionnaire({ ...user("RESEARCHER"), id: "author", canManageQuestionnaire: true }, "author")).toBe(true);
  for (const role of ["ADMIN", "MASTER_ADMIN", "MINISTRY_ADMIN"] as UserRole[]) {
    expect(mayEditQuestionnaire(user(role), "author"), role).toBe(true);
    expect(mayEditQuestionnaire(user(role), null), `${role}, no recorded author`).toBe(true);
    expect(mayEditQuestionnaire(user(role), undefined), `${role}, author not sent`).toBe(true);
  }
  const professor = user("PROFESSOR");
  const grantHolder = { ...user("RESEARCHER"), canManageQuestionnaire: true } as User;
  for (const manager of [professor, grantHolder]) {
    expect(canManageQuestionnaire(manager), manager.role).toBe(true);
    expect(mayEditQuestionnaire(manager, "author"), manager.role).toBe(false);
  }
  expect(mayEditQuestionnaire(professor, null)).toBe(false);
  expect(mayEditQuestionnaire(grantHolder, undefined)).toBe(false);
  expect(mayEditQuestionnaire({ ...user("PROFESSOR"), id: "" }, "")).toBe(false);
  for (const role of ["CROWDSOURCE_VOLUNTEER", "FIELD_CONTRIBUTOR", "RESEARCHER"] as UserRole[]) {
    expect(mayEditQuestionnaire(user(role), "author"), role).toBe(false);
  }
  expect(mayEditQuestionnaire(null, "author")).toBe(false);
  for (const role of ["PROFESSOR", "ADMIN", "MASTER_ADMIN", "MINISTRY_ADMIN"] as UserRole[]) {
    for (const author of ["author", "u1", null]) {
      expect(mayDeleteQuestionnaire(user(role), author), `${role} on ${author}`).toBe(mayEditQuestionnaire(user(role), author));
    }
  }
});
