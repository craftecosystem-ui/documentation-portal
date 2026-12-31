import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { lookupKind, lookupStart } from "@/components/forms/artisanLookupRules";
import { prefillStillStands, statedFromSource, statedOnSourceChange, statedPrefillFor, type StatedAddress } from "@/components/forms/statedPrefill";
import { failedFilesOf } from "@/components/media/failedUploads";
import { stripIdentity } from "@/lib/formDrafts";
import { ARTISAN_FIELD_OPTIONS } from "@/lib/questionArtisanFields";
import { applyTranscripts, transcriptAnswerText, transcriptOffer } from "@/lib/transcriptAnswer";

const ROOT = join(__dirname, "..", "..");
const read = (...parts: string[]) => readFileSync(join(ROOT, ...parts), "utf-8");

const file = (name: string, lastModified = 0) => new File(["x"], name, { type: "image/jpeg", lastModified });

test("a transcript becomes answer text by the shared vectors the server also runs", () => {
  const table = JSON.parse(read("shared", "transcript-answer-vectors.json")) as { vectors: { transcript: string; answer: string }[] };
  expect(table.vectors.length).toBeGreaterThanOrEqual(5);
  for (const row of table.vectors) expect(transcriptAnswerText(row.transcript), JSON.stringify(row)).toBe(row.answer);
});

test("use-as-answer fills only an empty answer and never a typed one", () => {
  expect(transcriptOffer("", "**S:** clay")).toBe("S: clay");
  expect(transcriptOffer("  ", "clay")).toBe("clay");
  expect(transcriptOffer("typed", "clay")).toBeNull();
  expect(transcriptOffer("", "   ")).toBeNull();
  const { answers, filled } = applyTranscripts({ a: "typed", b: "" }, { a: "from clip", b: "from clip", c: "new" });
  expect(answers).toEqual({ a: "typed", b: "from clip", c: "new" });
  expect(filled.sort()).toEqual(["b", "c"]);
});

test("the question builder offers exactly the server's artisan fields", () => {
  const schema = read("backend", "app", "schemas", "questionnaire.py");
  const block = /ARTISAN_FIELD_KEYS: tuple\[str, \.\.\.\] = \(([\s\S]*?)\)/.exec(schema)?.[1] ?? "";
  const keys = Array.from(block.matchAll(/"([A-Za-z]+)"/g)).map((m) => m[1]);
  expect(keys.length).toBeGreaterThan(8);
  expect(ARTISAN_FIELD_OPTIONS.map((option) => option.value)).toEqual(keys);
});

const EMPTY: StatedAddress = { state: "", district: "", village: "", pincode: "" };
const BAGRU = { key: "a-1", label: "Ramesh", state: "Rajasthan", district: "Jaipur", village: "Bagru", pincode: "303007" };

test("the artisan's address fills an empty card, and a typed field blocks it", () => {
  const filled = statedPrefillFor(BAGRU, EMPTY, null);
  expect(filled).toEqual({ state: "Rajasthan", district: "Jaipur", village: "Bagru", pincode: "303007" });
  expect(statedPrefillFor(BAGRU, { ...EMPTY, village: "Sanganer" }, null)).toBeNull();
  const other = { key: "a-2", label: "Sita", state: "Gujarat", district: "Kachchh", village: "Bhuj" };
  expect(statedPrefillFor(other, filled!, filled)?.state).toBe("Gujarat");
  expect(statedPrefillFor(BAGRU, { ...EMPTY, state: "West Bengal" }, null, ["state"])?.state).toBe("Rajasthan");
  expect(statedPrefillFor(BAGRU, { ...EMPTY, state: "West Bengal" }, null, [])).toBeNull();
  expect(prefillStillStands(filled!, filled)).toBe(true);
  expect(prefillStillStands({ ...filled!, village: "x" }, filled)).toBe(false);
  expect(statedFromSource({ key: "k", label: "l", pincode: "30 30 07x" }).pincode).toBe("303007");
});

test("an artisan without an address empties the place of the one before, and typed words stay", () => {
  const filled = statedOnSourceChange(BAGRU, EMPTY, null)!;
  expect(filled.prefilled).toBe(true);
  const last = filled.values;
  expect(statedOnSourceChange(null, last, last)).toEqual({ values: EMPTY, prefilled: false });
  expect(statedOnSourceChange(null, { ...last, village: "Sanganer" }, last)?.values).toEqual({ ...EMPTY, village: "Sanganer" });
  expect(statedOnSourceChange(null, { ...last, district: "Ajmer" }, last)?.values).toEqual({ ...EMPTY, state: "Rajasthan", district: "Ajmer" });
  expect(statedOnSourceChange(null, { ...EMPTY, state: "Gujarat" }, null)).toBeNull();
  const bhuj = { key: "a-2", label: "Sita", state: "Gujarat", district: "Kachchh", village: "Bhuj" };
  expect(statedOnSourceChange(bhuj, { ...last, village: "Sanganer" }, last)).toEqual({ values: { ...EMPTY, village: "Sanganer" }, prefilled: false });
  expect(statedOnSourceChange({ ...BAGRU, key: "a-3", label: "Mohan" }, last, last)).toEqual({ values: last, prefilled: true });
});

test("a retry sends exactly the files that failed, duplicates included", () => {
  const a1 = file("a.jpg", 1);
  const a2 = file("a.jpg", 2);
  const b = file("b.jpg", 3);
  expect(failedFilesOf([a1, a2, b], [{ name: "a.jpg" }])).toEqual([a1]);
  expect(failedFilesOf([a1, a2, b], [{ name: "a.jpg" }, { name: "a.jpg" }, { name: "zzz" }])).toEqual([a1, a2]);
});

test("the lookup tells an Aadhaar from a name and carries it into the form", () => {
  expect(lookupKind("2341 2341 2346")).toBe("aadhaar");
  expect(lookupKind("234123412346")).toBe("aadhaar");
  expect(lookupKind("Ramesh")).toBe("name");
  expect(lookupKind("12345")).toBe("name");
  expect(lookupKind("  ")).toBe("empty");
  expect(lookupStart("2341 2341 2346")).toEqual({ name: "", aadhaar: "234123412346" });
  expect(lookupStart(" Ramesh ")).toEqual({ name: "Ramesh", aadhaar: "" });
});

test("an artisan draft never reads an identity box from the form", () => {
  expect(stripIdentity({ aadhaarNumber: "x", "form.pehchanCardNumber": "y", name: "R" })).toEqual({ name: "R" });
});
