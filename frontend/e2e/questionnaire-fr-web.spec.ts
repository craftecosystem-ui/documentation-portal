import { expect, test, type Locator, type Page } from "@playwright/test";

import { ME, OTHER, QuestionnaireFake } from "./support/qv2Fake";
import { TranscriptFake } from "./support/transcriptFake";

async function open(page: Page, fake: QuestionnaireFake, path: string) {
  await fake.install(page);
  await page.goto(path);
}

async function openSection(page: Page, code: string) {
  await page.locator(`[data-section='${code}'] > button[aria-expanded]`).click();
  await expect(page.locator(`[data-section-body='${code}']`)).toBeVisible();
}

async function sessionMenu(page: Page, item: string) {
  await page.getByRole("button", { name: "Session options" }).click();
  await expect(page.locator("[data-session-actions]")).toBeVisible();
  await page.locator("[data-session-actions]").getByRole("menuitem", { name: item, exact: true }).click();
}

async function typeAnswer(page: Page, code: string) {
  await page.getByRole("button", { name: `More for ${code}` }).click();
  await page.getByRole("menuitem", { name: "Type an answer" }).click();
}

test.describe.configure({ mode: "serial" });

async function tapIgnoredWhileSettling(page: Page, sheet: Locator, question: Locator) {
  await expect(sheet.locator("[data-settling]").first()).toBeAttached();
  const box = await question.boundingBox();
  expect(box).not.toBeNull();
  await page.mouse.click(box!.x + box!.width / 2, box!.y + box!.height / 2);
  await expect(question).toHaveAttribute("aria-pressed", "false");
}

test("@qf:B28 @qf:A14 @qf:Q7 the sessions list names artisans and guests, counts by status, and a content admin restores a deleted session", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire");
  const list = page.locator("[data-sessions-list]");
  await expect(list.locator("[data-session-row='s-1']")).toContainText("Giriraj Prasad Chhipa and Shopper at Johari Bazaar");
  await expect(page.locator("[data-session-status='ALL']")).toHaveText("All 2");
  await expect(page.locator("[data-session-status='OPEN']")).toHaveText("Open 2");
  await expect(page.locator("[data-session-status='FINISHED']")).toHaveText("Finished 0");
  await page.locator("[data-session-status='FINISHED']").click();
  await expect(list).toHaveCount(0);
  await page.locator("[data-session-status='ALL']").click();
  await expect(list.locator("[data-session-row]")).toHaveCount(2);
  await page.locator("[data-sessions-more]").click();
  await page.locator("[data-deleted-toggle]").click();
  await expect(list.locator("[data-session-row='s-gone']")).toBeVisible();
  await page.locator("[data-restore-session='s-gone']").click();
  await expect.poll(() => fake.calledWith("POST", "/questionnaire/sessions/s-gone/restore").length).toBe(1);
});

test("@qf:A18 @qf:B31 @qf:D2 a session with only a guest, on the workshop's primary form", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/sessions/new");
  const sheet = page.locator("[data-start-sheet]");
  await expect.poll(() => fake.calledWith("GET", "/questionnaire/form-for").some((c) => c.query.get("workshopId") === "w1")).toBe(true);
  await expect(sheet.getByRole("group", { name: "Mode" }).getByRole("button")).toHaveText(["Individual", "Group"]);
  await sheet.getByRole("button", { name: "Someone else" }).click();
  await page.getByRole("dialog").locator("[data-guest-name]").fill("Shopper at Johari Bazaar");
  await page.getByRole("dialog").locator("[data-guest-save]").click();
  await expect(sheet.locator("[data-start-guest='GUEST']")).toContainText("Shopper at Johari Bazaar");
  await sheet.getByRole("group", { name: "Record by" }).getByRole("button", { name: "Question" }).click();
  await expect(sheet.locator("[data-title-preview]")).toContainText("Bagru");
  await sheet.getByRole("button", { name: "Start session" }).click();
  await expect.poll(() => fake.calledWith("POST", "/questionnaire/sessions").length, { timeout: 15_000 }).toBe(1);
  const body = fake.calledWith("POST", "/questionnaire/sessions")[0].body as Record<string, unknown>;
  expect(body).toMatchObject({ questionnaireId: "f1", workshopId: "w1", participants: [], respondents: [{ name: "Shopper at Johari Bazaar", kind: "GUEST" }], recordBy: "QUESTION" });
  expect(body).not.toHaveProperty("title");
  await expect(page).toHaveURL(/\/questionnaire\/sessions\/s-new/, { timeout: 15_000 });
});

test("@qf:D4 @qf:C5 @qf:B13 @qf:D1 the read view's grid marks recorded, typed and overridden cells, and an admin sets an override from the take sheet", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/sessions/s-1/view");
  const grid = page.locator("[data-coverage-grid]");
  await expect(grid.getByRole("button", { name: "A Giriraj Prasad Chhipa: Recorded" })).toHaveText("●");
  await expect(grid.getByRole("button", { name: "A Shopper at Johari Bazaar: Typed · Add a recording?" })).toHaveText("✎ 1/2");
  await expect(grid.getByRole("button", { name: "B Giriraj Prasad Chhipa: Needs review" })).toHaveText("?");
  await page.goto("/questionnaire/sessions/s-1");
  await expect(page.locator("[data-coverage-grid]")).toHaveCount(0);
  await openSection(page, "A");
  await page.locator("[data-question='A1'] [data-question-state='SECTION_TAKE']").click();
  const override = page.locator("[data-section-override]");
  await override.getByRole("button", { name: "Marked complete" }).click();
  await expect.poll(() => fake.calledWith("PUT", "/questionnaire/completion").length).toBe(1);
  expect(fake.calledWith("PUT", "/questionnaire/completion")[0].body).toEqual({ artisanId: "a1", sectionId: "s1", status: "COMPLETED" });
});

test("@qf:C7 a content admin merges one sitting into another session", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/sessions/s-1");
  await sessionMenu(page, "Merge into another session");
  const dialog = page.getByRole("dialog");
  await dialog.locator("[data-searchable-select]").first().click();
  await page.getByRole("option", { name: "Interview_2026-10-21_Bagru_Second-Sitting" }).click();
  await dialog.getByRole("button", { name: "Merge", exact: true }).click();
  await expect.poll(() => fake.calledWith("POST", "/questionnaire/sessions/s-1/merge-into/s-2").length).toBe(1);
  await expect(page).toHaveURL(/\/questionnaire\/sessions\/s-2$/);
});

test("@qf:Q1 the start sheet keeps Record by in place while an artisan's consent loads late, and holds Start until it arrives", async ({ page }) => {
  const fake = new QuestionnaireFake();
  let release: () => void = () => undefined;
  const held = new Promise<void>((resolve) => {
    release = resolve;
  });
  await fake.install(page);
  await page.route(/\/api\/artisans\/a1\/consent$/, async (route) => {
    if (route.request().method() !== "GET") return route.fallback();
    await held;
    await route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ artisanId: "a1", purpose: "EXTERNAL_PROCESSING", state: "NOT_RECORDED", basis: null, source: null, recordedAt: null })
    });
  });
  await page.goto("/questionnaire/sessions/new?artisanId=a1");
  const sheet = page.locator("[data-start-sheet]");
  const question = sheet.getByRole("group", { name: "Record by" }).getByRole("button", { name: "Question" });
  const start = sheet.getByRole("button", { name: "Start session" });
  await expect(question).toBeVisible();
  await expect(sheet.locator("[data-consent-pending='a1']")).toHaveCount(1);
  await expect(start).toBeDisabled();
  await expect(sheet.locator("[data-coverage-pending]")).toHaveCount(0);
  await expect(sheet.locator("[data-provenance-pending]")).toHaveCount(0);
  await tapIgnoredWhileSettling(page, sheet, question);
  const before = await question.boundingBox();
  release();
  await expect(sheet.locator("[data-consent-pending]")).toHaveCount(0);
  await expect(sheet.locator("[data-consent-question='a1']")).toBeVisible();
  expect(await question.boundingBox()).toEqual(before);
  await question.click();
  await expect(question).toHaveAttribute("aria-pressed", "true");
  await expect(start).toBeEnabled();
  await start.click();
  await expect.poll(() => fake.calledWith("POST", "/questionnaire/sessions").length, { timeout: 15_000 }).toBe(1);
  expect(fake.calledWith("POST", "/questionnaire/sessions")[0].body).toMatchObject({ recordBy: "QUESTION" });
});

test("@qf:B33 @qf:C4 a refused artisan's consent shows on the start sheet and can be switched back on", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/sessions/new?artisanId=a2");
  await expect(page.locator("[data-start-sheet]")).toContainText("Recordings of Meena are not sent to outside services: consent was refused.");
  await page.getByRole("button", { name: "Switch back on" }).click();
  await expect.poll(() => fake.calledWith("POST", "/artisans/a2/consent").length).toBe(1);
  expect(fake.calledWith("POST", "/artisans/a2/consent")[0].body).toMatchObject({ state: "GRANTED" });
});

test("@qf:A11 @qf:A20 @qf:B21 someone else's answer is locked with who answered; a group answer and its note save", async ({ page }) => {
  const fake = new QuestionnaireFake();
  fake.role = "RESEARCHER";
  fake.sessions[0].researchers = [
    { userId: OTHER.id, name: OTHER.name, role: "LEAD" },
    { userId: ME.id, name: ME.name, role: "CONTRIBUTOR" }
  ];
  await open(page, fake, "/questionnaire/sessions/s-1");
  await openSection(page, "A");
  await typeAnswer(page, "A1");
  await typeAnswer(page, "A2");
  const a1 = page.locator("[data-answer-box='l1']");
  await a1.locator("[data-searchable-select]").first().click();
  await page.getByRole("option", { name: "Giriraj Prasad Chhipa" }).click();
  await expect(a1.locator("[role=textbox]")).toHaveAttribute("aria-readonly", "true");
  await expect(a1.locator("[data-p15]")).toHaveText("Answered by Priya. Only they or a lead can change it.");
  await a1.locator("[data-history]").click();
  await expect(page.locator("[data-answer-history]")).toContainText("Wooden blocks");
  await expect(page.locator("[data-answer-history]")).toContainText("Blocks");
  await page.getByRole("button", { name: "OK", exact: true }).click();
  const a2 = page.locator("[data-answer-box='l2']");
  await a2.getByRole("button", { name: "Add note" }).click();
  await a2.locator("[data-answer-note]").fill("Asked twice");
  await a2.locator("[role=textbox]").fill("Carved locally");
  await a2.locator("[role=textbox]").blur();
  await expect.poll(() => fake.calledWith("PUT", "/questionnaire/answers").length).toBeGreaterThan(0);
  const items = (fake.calledWith("PUT", "/questionnaire/answers").at(-1)!.body as { items: Record<string, unknown>[] }).items;
  expect(items).toEqual([
    expect.objectContaining({ artisanId: "a1", questionLineageId: "l2", text: "Carved locally", attribution: "GROUP_SHARED", note: "Asked twice" }),
    expect.objectContaining({ respondentId: "r1", questionLineageId: "l2", text: "Carved locally", attribution: "GROUP_SHARED", note: "Asked twice" })
  ]);
});

test("@qf:B22 @qf:C2 @qf:B23 @qf:C3 @qf:B18 @qf:B40 a take's transcript is offered as an answer; removed takes restore; a take has a history", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/sessions/s-1");
  await openSection(page, "A");
  await page.locator("[data-question='A1'] [data-question-state='SECTION_TAKE']").click();
  const sheet = page.locator("[data-take-sheet]");
  await expect(sheet).toContainText("Nandini");
  await page.getByRole("button", { name: "History" }).first().click();
  await expect(page.locator("[data-take-history]")).toContainText("moved");
  await page.getByRole("button", { name: "Show removed takes" }).click();
  await page.locator("[data-removed-takes]").getByRole("button", { name: "Restore" }).click();
  await expect.poll(() => fake.calledWith("POST", "/questionnaire/recordings/rec-gone/restore").length).toBe(1);
  await page.locator("[data-use-take]").click();
  await expect.poll(() => fake.calledWith("POST", "/questionnaire/recordings/rec-1/answer-proposals").length).toBe(1);
  const a2 = page.locator("[data-answer-box='l2']");
  await expect(a2.locator("[data-use-as-answer]")).toContainText("My uncle carves them in Pethapur.");
  await a2.locator("[data-use-as-answer]").getByRole("button", { name: "Use as answer" }).click();
  await a2.locator("[role=textbox]").focus();
  await a2.locator("[role=textbox]").blur();
  await expect.poll(() => fake.calledWith("PUT", "/questionnaire/answers").length).toBeGreaterThan(0);
  const items = (fake.calledWith("PUT", "/questionnaire/answers").at(-1)!.body as { items: Record<string, unknown>[] }).items;
  expect(items[0]).toMatchObject({ questionLineageId: "l2", text: "My uncle carves them in Pethapur.", origin: "TRANSCRIPT", sourceRecordingId: "rec-1" });
});

test("@qf:A19 @qf:B7 Finish reports the required questions unanswered and still finishes", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/sessions/s-1");
  await page.locator("[data-review-link]").click();
  await expect(page.locator("[data-review-summary]")).toContainText("questions answered");
  await page.locator("[data-review-finish-button]").click();
  const prompt = page.locator("[data-prompt='FINISH']");
  await expect(page.getByRole("dialog")).toContainText("required questions unanswered.");
  await prompt.getByRole("button", { name: "Finish" }).click();
  await expect.poll(() => fake.calledWith("POST", "/questionnaire/sessions/s-1/finish").length).toBe(1);
});

test("@qf:B6 @qf:A17 @qf:B9 a researcher is added, a guest's name corrected, and a content admin deletes the session", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/sessions/s-1");
  await sessionMenu(page, "Add researcher");
  const dialog = page.getByRole("dialog");
  await dialog.locator("[data-searchable-select]").first().click();
  await page.getByRole("option", { name: "Ravi Kumar" }).click();
  await dialog.getByRole("button", { name: "Add", exact: true }).click();
  await expect.poll(() => fake.calledWith("POST", "/questionnaire/sessions/s-1/researchers").length).toBe(1);
  expect(fake.calledWith("POST", "/questionnaire/sessions/s-1/researchers")[0].body).toEqual({ userId: "u-third", role: "CONTRIBUTOR" });

  await page.locator("[data-session-people] [data-guest='r1']").getByRole("button", { name: "Edit" }).click();
  await page.locator("[data-guest-name-edit]").fill("");
  await page.getByRole("dialog").getByRole("button", { name: "Save" }).click();
  await expect.poll(() => fake.calledWith("PATCH", "/questionnaire/sessions/s-1/respondents/r1").length).toBe(1);
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await expect(page.locator("[data-session-people] [data-guest='r1']")).toBeVisible();

  await sessionMenu(page, "Delete session");
  await expect(page.getByRole("alertdialog")).toContainText("Admins can restore it from Deleted.");
  await page.locator("[data-confirm-delete]").click();
  await expect.poll(() => fake.calledWith("DELETE", "/questionnaire/sessions/s-1").length).toBe(1);
  await expect(page).toHaveURL(/\/questionnaire$/);
});

test("@qf:B8 continue another day opens the next session", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/sessions/s-1");
  await sessionMenu(page, "Continue another day");
  await page.getByRole("dialog").getByRole("button", { name: "Start" }).click();
  await expect.poll(() => fake.calledWith("POST", "/questionnaire/sessions/continue").length).toBe(1);
  expect(fake.calledWith("POST", "/questionnaire/sessions/continue")[0].body).toMatchObject({ fromSessionId: "s-1", artisanIds: ["a1"], split: "ONE" });
  await expect(page).toHaveURL(/\/questionnaire\/sessions\/s-next$/);
});

test("@qf:C9 the start sheet fills the device's location in the Captured at card beside the typed place", async ({ page, context }) => {
  const fake = new QuestionnaireFake();
  await context.grantPermissions(["geolocation"]);
  await context.setGeolocation({ latitude: 26.82, longitude: 75.55, accuracy: 12 });
  await open(page, fake, "/questionnaire/sessions/new?artisanId=a1");
  const sheet = page.locator("[data-start-sheet]");
  await expect(sheet.locator('[data-session-place] input[name="latitude"]')).toHaveValue(/^26\.82/, { timeout: 20_000 });
  await sheet.getByRole("button", { name: "Start session" }).click();
  await expect.poll(() => fake.calledWith("POST", "/questionnaire/sessions").length).toBe(1);
  expect(fake.calledWith("POST", "/questionnaire/sessions")[0].body).toMatchObject({ workshopId: "w1", location: { latitude: 26.82, longitude: 75.55, accuracy: 12 } });
});

test("@qf:B24 a question mapped to an artisan column is prefilled from the artisan's record", async ({ page }) => {
  const fake = new QuestionnaireFake();
  fake.prefill = { l2: "craft" };
  await open(page, fake, "/questionnaire/sessions/s-1");
  await expect.poll(() => fake.calledWith("PUT", "/questionnaire/answers").length).toBe(1);
  const items = (fake.calledWith("PUT", "/questionnaire/answers")[0].body as { items: Record<string, unknown>[] }).items;
  expect(items).toEqual([expect.objectContaining({ artisanId: "a1", questionLineageId: "l2", text: "Hand Block Printing", origin: "PREFILL" })]);
});

test("@qf:C8 a formatted answer is written as the document and its plain text", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/sessions/s-1");
  await openSection(page, "A");
  await typeAnswer(page, "A1");
  await typeAnswer(page, "A2");
  const box = page.locator("[data-answer-box='l2'] [role=textbox]");
  await box.click();
  await page.keyboard.type("Indigo");
  await page.keyboard.press("ControlOrMeta+A");
  await page.keyboard.press("ControlOrMeta+B");
  await box.blur();
  await expect.poll(() => fake.calledWith("PUT", "/questionnaire/answers").length).toBeGreaterThan(0);
  const item = (fake.calledWith("PUT", "/questionnaire/answers").at(-1)!.body as { items: Record<string, unknown>[] }).items[0];
  expect(item.text).toBe("Indigo");
  expect(String(item.richText)).toContain("BOLD");
  expect(String(item.richText)).toContain("Indigo");
});

test("@qf:B12 workshop coverage reads the workshop", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/coverage");
  await expect(page.locator("[data-coverage-grid]")).toBeVisible();
  await expect.poll(() => fake.calledWith("GET", "/questionnaire/coverage").some((c) => c.query.get("workshopId") === "w1")).toBe(true);
});

async function typeahead(page: Page, fake: QuestionnaireFake, scope: string, field: string, apiField: string, term: string, option: RegExp) {
  await page.locator(`${scope} [data-filter-field='${field}'] button`).first().click();
  await page.locator("[data-anchored-popover] input").last().fill(term);
  await expect
    .poll(() => fake.calledWith("GET", "/questionnaire/filters").some((c) => c.query.get("field") === apiField && c.query.get("q") === term))
    .toBe(true);
  await page.getByRole("option", { name: option }).click();
  await page.keyboard.press("Escape");
}

test("@qf:E1 @qf:E2 @qf:E5 @qf:E6 the recordings list shows each take's chips, a tap filters by one, and Back keeps it", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/recordings");
  const row = page.locator("[data-recording-row='rec-1']");
  const chips = row.locator("[data-recording-chips]");
  await expect(chips).toContainText("A · Tools");
  await expect(chips).toContainText("2nd Craft Toolkit");
  await expect(chips).toContainText("Meena Devi · present");
  await expect(chips).toContainText("22 Oct 2026");
  await expect(chips).toContainText("Bagru block printing 2026");
  await expect(chips).toContainText("1:32");
  await chips.locator("[data-chip-filter='workshopId=w1']").click();
  await expect.poll(() => fake.calledWith("GET", "/questionnaire/recordings").some((c) => c.query.get("workshopId") === "w1")).toBe(true);
  await expect(page.locator("[data-active-filter='workshopId=w1']")).toContainText("Bagru block printing 2026");
  await page.locator("[data-filter-bar]").getByRole("searchbox").fill("Pethapur");
  await expect.poll(() => fake.calledWith("GET", "/questionnaire/recordings").some((c) => c.query.get("q") === "Pethapur" && c.query.get("workshopId") === "w1")).toBe(true);
  await row.getByRole("link").first().click();
  await expect(page).toHaveURL(/\/questionnaire\/sessions\/s-1\/view/);
  await page.goBack();
  await expect(page).toHaveURL(/workshopId=w1/);
  await expect(page.locator("[data-active-filter='workshopId=w1']")).toBeVisible();
});

test("@qf:E4 the forms library and a form's own sessions narrow by the shared filters", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaires?artisanId=a1");
  await expect.poll(() => fake.calledWith("GET", "/questionnaires").some((c) => c.query.get("artisanId") === "a1")).toBe(true);
  await expect(page.locator("[data-active-filter='artisanId=a1']")).toContainText("Giriraj Prasad Chhipa");
  await page.locator("[data-filter-bar]").getByRole("searchbox").fill("dyes");
  await expect.poll(() => fake.calledWith("GET", "/questionnaires").some((c) => c.query.get("q") === "dyes" && c.query.get("artisanId") === "a1")).toBe(true);
  await page.goto("/questionnaires/f1");
  const list = page.locator("[data-form-session-list]");
  await expect(list).toContainText("Hand-Block-Printing_s-1");
  await page.locator("[data-filters-toggle]").click();
  await page.locator("[data-filter-pill='source=UPLOAD']").click();
  await expect
    .poll(() => fake.calledWith("GET", "/questionnaire/sessions").some((c) => c.query.get("questionnaireId") === "f1" && c.query.get("source") === "UPLOAD"))
    .toBe(true);
  await expect(page).toHaveURL(/\/questionnaires\/f1\?source=UPLOAD/);
  await typeahead(page, fake, "[data-filters-panel]", "researcherId", "researchers", "Priya", /Priya Shah/);
  await expect
    .poll(() => fake.calledWith("GET", "/questionnaire/sessions").some((c) => c.query.get("questionnaireId") === "f1" && c.query.get("researcherId") === "u-other"))
    .toBe(true);
});

test("@qf:Q2 @qf:Q5 the session is an accordion of sections that counts questions, and opening one scrolls its header under the session header", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await page.setViewportSize({ width: 360, height: 640 });
  await open(page, fake, "/questionnaire/sessions/s-1");
  await expect(page.locator("[data-question-progress]")).toHaveText("2 of 3 questions");
  await expect(page.locator("[data-section='A'] > button")).toHaveAttribute("aria-label", "Section A, Tools, 2 of 2 · In the section take");
  await expect(page.locator("[data-section-body]")).toHaveCount(0);
  await openSection(page, "B");
  await expect(page.locator("[data-question='B1'] [data-question-state='NONE']")).toHaveText("Not asked");
  await openSection(page, "A");
  await expect(page.locator("[data-section-body='B']")).toHaveCount(0);
  await expect(page.locator("[data-question='A1'] [data-question-state='SECTION_TAKE']")).toHaveText("In the section take");
  await expect(page.locator("[data-question='A2'] [data-question-state='SECTION_TAKE']")).toHaveText("In the section take");
  await expect(page.getByRole("switch", { name: "Type answers" })).toHaveCount(0);
  await expect(page.getByRole("region", { name: "Section A actions" })).toBeVisible();
  const offsets = await page.evaluate(() => {
    const header = parseFloat(getComputedStyle(document.querySelector("[data-session-header]")!).height);
    const margin = parseFloat(getComputedStyle(document.querySelector("[data-section='A']")!).scrollMarginTop);
    return { header: Math.ceil(header), margin };
  });
  expect(offsets.margin).toBe(offsets.header);
  const row = page.getByRole("region", { name: "Section A actions" }).locator("[data-button-row]");
  const [record, upload] = [row.locator("[data-record-button]"), row.locator("[data-upload-button]")];
  const [r, u] = [await record.boundingBox(), await upload.boundingBox()];
  expect(Math.round(r!.width)).toBe(Math.round(u!.width));
  expect(Math.round(r!.height)).toBe(Math.round(u!.height));
  expect(Math.round(r!.y)).toBe(Math.round(u!.y));
});

test("@qf:Q1 @qf:Q8 the session menu leads with Record by, keeps its order, and a change is saved on the session", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await open(page, fake, "/questionnaire/sessions/s-1");
  await page.getByRole("button", { name: "Session options" }).click();
  const menu = page.locator("[data-session-actions]");
  await expect(menu.locator("[data-record-by]")).toContainText("Applies to this session");
  await expect(menu.getByRole("menuitem")).toHaveText([
    "Edit details",
    "Add researcher",
    "Join code and QR",
    "Read view",
    "Continue another day",
    "Merge into another session",
    "Delete session"
  ]);
  await menu.getByRole("button", { name: "Question" }).click();
  await expect.poll(() => fake.calledWith("PATCH", "/questionnaire/sessions/s-1").length).toBe(1);
  expect(fake.calledWith("PATCH", "/questionnaire/sessions/s-1")[0].body).toEqual({ version: 2, recordBy: "QUESTION" });
  await page.keyboard.press("Escape");
  await openSection(page, "B");
  const b1 = page.locator("[data-question='B1']");
  await expect(b1.locator("[data-record-button]")).toHaveText("Record");
  await expect(b1.locator("[data-upload-button]")).toHaveText("Upload");
  await expect(page.locator("[data-dock]")).toHaveCount(0);
  await b1.getByRole("button", { name: "More for B1" }).click();
  await expect(page.locator("[data-question-menu='B1']").getByRole("menuitem")).toHaveText(["Type an answer"]);
});

test("the take sheet leaves fill from recording out when the reader may not draft from the transcript", async ({ page }) => {
  const fake = new QuestionnaireFake();
  const view: Record<string, unknown> = { ...new TranscriptFake().view, mediaId: "m-rec-1", status: "READY" };
  view.permissions = { ...(view.permissions as Record<string, boolean>), autodraft: false };
  let read = 0;
  await fake.install(page);
  await page.route(/\/api\/transcripts\/m-rec-1(\?.*)?$/, (route) => {
    if (route.request().method() !== "GET") return route.fallback();
    read += 1;
    return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify(view) });
  });
  await page.goto("/questionnaire/sessions/s-1");
  await openSection(page, "A");
  await page.locator("[data-question='A1'] [data-question-state='SECTION_TAKE']").click();
  const row = page.locator("[data-take-sheet] [data-take-row='rec-1']");
  await row.locator("[data-take-play]").click();
  await expect(row.locator("[data-take-region='clip-rec-1'] [data-testid='preview-controls']")).toBeVisible();
  await expect.poll(() => read).toBeGreaterThan(1);
  await expect(row.locator("[data-fill-from-recording]")).toHaveCount(0);
});
