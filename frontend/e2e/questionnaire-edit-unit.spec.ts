import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { interviewBody } from "@/lib/recordPayloads";

const read = (...parts: string[]) => readFileSync(join(__dirname, "..", ...parts), "utf8");
const PAGE = read("app", "(protected)", "questionnaire", "page.tsx");

function codeOnly(source: string): string {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .split("\n")
    .filter((line) => !line.trim().startsWith("*") && !line.trim().startsWith("//"))
    .join("\n");
}

const CODE = codeOnly(PAGE);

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

test("the page reads ?edit= through the shared hook, inside the Suspense boundary Next 16 needs", () => {
  expect(CODE).toContain('import { useEditDeepLink } from "@/components/hooks/useEditDeepLink"');
  expect(CODE).toMatch(/endpoint:\s*"\/questionnaire\/interviews"/);
  expect(CODE).toMatch(/basePath:\s*"\/questionnaire"/);
  expect(CODE).toMatch(/<Suspense\b/);
  expect(CODE).toMatch(/import \{ Suspense,/);
});

test("the update body never names an instrument, because the API forbids the field", () => {
  const { edit, create } = bodies(true);
  expect(edit).not.toHaveProperty("questionnaireId");
  expect(create.questionnaireId).toBe("questionnaire-1");
  expect(CODE).toContain("const interviewPayload = interviewBody(form, {");
});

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

test("the shared-entry banner is not shown against the record being edited", () => {
  expect(CODE).toMatch(/existingEntry && existingEntry\.id !== editing\?\.id/);
});

test("these assertions fail on the code and not on the comments explaining the code", () => {
  expect(PAGE).toContain("questionnaireId");
  expect(codeOnly("/* questionnaireId: x */\nconst a = 1;")).not.toContain("questionnaireId");
  expect(codeOnly("// recordedAt\nconst b = 2;")).not.toContain("recordedAt");
  expect(codeOnly(" * editHref: () => \"/questionnaire\"\nconst c = 3;")).not.toContain("editHref");
});
