import { expect, test } from "@playwright/test";

import { sessionCreateBody, startBlocked, type StartSheetState } from "@/components/questionnaire/SessionStartSheet";
import { prompts } from "@/lib/questionnairePrompts";

const form: StartSheetState = {
  workshopId: "w_bankura",
  questionnaireId: "q_ctw3",
  sessionDate: "2026-07-01",
  mode: "INDIVIDUAL",
  artisanIds: ["a1"],
  purpose: "FIRST_SITTING",
  place: "Bagru, Jaipur",
  languageCode: "hi",
  languageOther: "",
  note: "Under the neem tree",
  guests: []
};

test("Start is blocked without an instrument, a date or artisans", () => {
  expect(startBlocked(form)).toBe(false);
  expect(startBlocked({ ...form, questionnaireId: "" })).toBe(true);
  expect(startBlocked({ ...form, sessionDate: "" })).toBe(true);
  expect(startBlocked({ ...form, artisanIds: [] })).toBe(true);
});

test("@qf:B1 @qf:B3 no screen asks for a title: the create body has none, and the preview is the generated one", () => {
  const created = sessionCreateBody(form, "c-1", new Date("2026-07-01T12:54:00Z"));
  expect(created).not.toHaveProperty("title");
  expect(created.note).toBe("Under the neem tree");
  expect(sessionCreateBody({ ...form, note: "x".repeat(120) }, "c-2").note).toHaveLength(80);
  expect(created.workshopId).toBe("w_bankura");
  expect(sessionCreateBody({ ...form, workshopId: "__field_visit__" }, "c-3").workshopId).toBeNull();
});

test("@qf:B2 P1 on an open match: exact copy, two buttons on one line", () => {
  const p1 = prompts.p1({ researcher: "Nandini", artisans: "Giriraj and Meena", time: "10:12" });
  expect(p1.title).toBe("Session already open");
  expect(p1.body).toBe("Nandini started one with Giriraj and Meena at 10:12.");
  expect(p1.buttons.map((b) => b.label)).toEqual(["New session", "Join"]);
});
