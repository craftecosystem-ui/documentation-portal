import { expect, test } from "@playwright/test";

import {
  sessionCreateBody,
  type StartSheetState
} from "@/components/questionnaire/SessionStartSheet";

const form: StartSheetState = {
  workshopId: "w1",
  questionnaireId: "q1",
  sessionDate: "2026-11-15",
  mode: "INDIVIDUAL",
  artisanIds: ["a1"],
  guests: [],
  purpose: "FIRST_SITTING",
  place: "Lalitgiri",
  languageCode: "or",
  languageOther: "",
  note: ""
};

test("@qf:Q1 Record by is a segmented Section | Question before Saved as, sent with the session", () => {
  expect(sessionCreateBody(form, "c1").recordBy).toBe("SECTION");
  expect(sessionCreateBody({ ...form, recordBy: "QUESTION" }, "c2").recordBy).toBe("QUESTION");
});
