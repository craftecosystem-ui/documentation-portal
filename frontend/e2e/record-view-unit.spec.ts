import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { recordFieldRows } from "@/components/records/recordFields";
import { canUpdateRecord, RECORD_VIEW_TYPES } from "@/lib/recordView";
import type { User, UserRole } from "@/lib/types";

function user(role: UserRole): User {
  return { id: "u1", name: "Somebody", email: "somebody@example.org", role } as User;
}

test.describe("who sees the Update button", () => {
  test("nobody signed out", () => {
    for (const type of RECORD_VIEW_TYPES) expect(canUpdateRecord(null, type), type).toBe(false);
  });

  test("crafts and workshops: Professor and up, as the server's PATCH requires", () => {
    for (const role of ["CROWDSOURCE_VOLUNTEER", "FIELD_CONTRIBUTOR", "RESEARCHER"] as UserRole[]) {
      expect(canUpdateRecord(user(role), "craft"), role).toBe(false);
      expect(canUpdateRecord(user(role), "workshop"), role).toBe(false);
    }
    for (const role of ["PROFESSOR", "ADMIN", "MASTER_ADMIN"] as UserRole[]) {
      expect(canUpdateRecord(user(role), "craft"), role).toBe(true);
      expect(canUpdateRecord(user(role), "workshop"), role).toBe(true);
    }
  });

  test("the other records: every signed-in account, because the server decides field by field", () => {
    for (const type of ["artisan", "product", "tool", "process", "questionnaire"]) {
      expect(canUpdateRecord(user("CROWDSOURCE_VOLUNTEER"), type), type).toBe(true);
    }
  });

  test("a type with no edit form never shows Update", () => {
    expect(canUpdateRecord(user("MASTER_ADMIN"), "media")).toBe(false);
  });
});

test.describe("what a view prints", () => {
  test("never an Aadhaar or Pehchan number, only whether one is on file", () => {
    const rows = recordFieldRows("artisan", {
      name: "Meena",
      place: "Bagru",
      aadhaarNumber: "234123412346",
      pehchanCardAvailable: true,
      pehchanCardNumber: "PEH-998877"
    });
    const printed = rows.map((r) => r.value).join(" | ");
    expect(printed).not.toContain("234123412346");
    expect(printed).not.toContain("2346");
    expect(printed).not.toContain("998877");
    expect(rows.find((r) => r.label === "Aadhaar card")?.value).toBe("On file");
    expect(rows.find((r) => r.label === "Pehchan card")?.value).toBe("On file");
  });
});

const plainVectors = (
  JSON.parse(readFileSync(join(__dirname, "..", "..", "shared", "rich-text-vectors.json"), "utf8")) as {
    plain: { case: string; stored: string; plain: string }[];
  }
).plain;

for (const row of plainVectors) {
  test(`a stored note reads as plain text on the record page: ${row.case}`, () => {
    const notes = recordFieldRows("artisan", { notes: row.stored }).find((field) => field.label === "Notes");
    expect(notes?.value).toBe(row.plain || "Not recorded");
  });
}
