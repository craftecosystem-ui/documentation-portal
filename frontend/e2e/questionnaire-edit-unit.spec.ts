import { expect, test } from "@playwright/test";

import { interviewBody } from "@/lib/recordPayloads";

function bodies(withGps: boolean): { edit: Record<string, unknown>; create: Record<string, unknown> } {
  const form = new FormData();
  form.set("recordedAt", "2026-11-10T05:30:00.000Z");
  if (withGps) {
    form.set("latitude", "27.1767");
    form.set("longitude", "78.0081");
  }
  const ctx = {
    automaticTitle: "Interview",
    canPickStatus: false,
    workshopId: "",
    artisanIds: ["artisan-1"],
    responses: [],
    questionnaireId: "questionnaire-1"
  };
  return {
    edit: interviewBody(form, { ...ctx, editingId: "interview-1" }),
    create: interviewBody(form, { ...ctx, editingId: null })
  };
}

test("an edit does not restamp when the capture happened", () => {
  const { edit, create } = bodies(true);
  expect(edit).not.toHaveProperty("recordedAt");
  expect(edit).not.toHaveProperty("recordedTimezone");
  expect(create.recordedAt).toBe("2026-11-10T05:30:00.000Z");
  expect(create.recordedTimezone).toBe("Asia/Kolkata");
});

test("an edit omits location rather than sending null, which would be refused as a clear", () => {
  expect(bodies(false).edit).not.toHaveProperty("location");
  expect(bodies(true).edit.location).toMatchObject({ latitude: 27.1767, longitude: 78.0081 });
  expect(bodies(true).create.location).toMatchObject({ latitude: 27.1767, longitude: 78.0081 });
});
