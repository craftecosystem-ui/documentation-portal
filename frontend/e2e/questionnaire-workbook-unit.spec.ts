import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

const read = (...parts: string[]) => readFileSync(join(__dirname, "..", ...parts), "utf8");

const PERMISSIONS = read("lib", "permissions.ts");
const ADMIN_VIEW = read("components", "AdminViewProvider.tsx");
const WORKBOOK_API = read("components", "questionnaires", "workbookApi.ts");
const UPLOAD_REPORT = read("components", "questionnaires", "UploadReport.tsx");
const LIBRARY_PAGE = read("app", "(protected)", "questionnaires", "page.tsx");
const FORM_PAGE = read("app", "(protected)", "questionnaires", "[id]", "page.tsx");

const ROUTE = "/questionnaires";
const OLD_ROUTE = "/questionnaire/workbooks";

function codeOnly(source: string): string {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .split("\n")
    .filter((line) => !line.trim().startsWith("*") && !line.trim().startsWith("//"))
    .join("\n");
}

test("neither the library nor the old workbook route is locked by a client guard", () => {
  const guards = codeOnly(PERMISSIONS);
  expect(guards, "ROUTE_GUARDS must still be the exported table AppShell reads").toMatch(
    /export const ROUTE_GUARDS: RouteGuard\[\] = \[/
  );
  expect(guards).not.toContain(`path: "${OLD_ROUTE}"`);
  expect(guards).not.toContain(`path: "${ROUTE}"`);
});

test("the old workbook leaf is no longer admin chrome", () => {
  const chrome = codeOnly(ADMIN_VIEW);
  expect(chrome, "ADMIN_CHROME_ROUTES must still be the exported table AppShell reads").toMatch(
    /export const ADMIN_CHROME_ROUTES: AdminChromeRoute\[\] = \[/
  );
  expect(chrome).not.toContain(`path: "${OLD_ROUTE}"`);
  expect(chrome, "/questionnaire itself is not admin chrome and must never be listed").not.toMatch(/path: "\/questionnaire",/);
});

test("the library offers the workbook to form authors, and a form's own workbook to its editors", () => {
  const library = codeOnly(LIBRARY_PAGE);
  expect(library).toContain("const author = canManageQuestionnaire(user);");
  expect(library).toContain("downloadProForma()");
  expect(library).toContain('onClick={() => setDialog("upload")}');
  const form = codeOnly(FORM_PAGE);
  expect(form).toContain("{can.edit ? (");
  expect(form).toContain("downloadQuestionnaireWorkbook(form.id)");
  expect(form).toContain("downloadQuestionSet(form.id)");
});

test("the server's own sentences reach the screen verbatim, never paraphrased into a chip", () => {
  const report = codeOnly(UPLOAD_REPORT);
  expect(report, "the provenance sentence is printed as written").toMatch(/\{provenance\.reason\}/);
  expect(report, "so is each problem's").toMatch(/\{problem\.reason\}/);
  expect(report, "and each supersede/retire detail's").toMatch(/\{detail\.reason\}/);
  expect(report, "errors and warnings stay two lists").toMatch(
    /const errors = problems\.filter\(\(problem\) => problem\.severity === "error"\);/
  );
  expect(report).toMatch(/const warnings = problems\.filter\(\(problem\) => problem\.severity !== "error"\);/);
  expect(report, "a problem names its Excel row").toMatch(/Row \$\{problem\.row\}/);
});

test("the assertions above fail on the code and not on the comments explaining the code", () => {
  expect(codeOnly(WORKBOOK_API), "the outbox and the header stay out of the code").not.toMatch(
    /saveOrQueue|Content-Type/
  );
  expect(codeOnly(UPLOAD_REPORT), "the code carries no \"and 12 more\"").not.toMatch(/\bmore\b/i);

  expect(codeOnly(WORKBOOK_API), "the real exports survive stripping").toMatch(
    /export function uploadQuestionnaire\(/
  );
  expect(codeOnly(UPLOAD_REPORT), "and so does the component").toMatch(/export function UploadReport\(/);
});
