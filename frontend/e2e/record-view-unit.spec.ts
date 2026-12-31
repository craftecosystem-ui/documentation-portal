import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { recordFieldRows } from "@/components/records/recordFields";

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

test("a stored code reads as words, and a name in capitals stays as written", () => {
  const read = (record: Record<string, unknown>, label: string) => recordFieldRows("product", record).find((row) => row.label === label)?.value;
  expect(read({ productType: "FINISHED_GOOD" }, "Type")).toBe("Finished good");
  expect(read({ marketDemand: "UNKNOWN" }, "Market")).toBe("Unknown");
  expect(read({}, "Type")).toBe("Not recorded");
  expect(read({ localName: "TORAN" }, "Local name")).toBe("TORAN");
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
