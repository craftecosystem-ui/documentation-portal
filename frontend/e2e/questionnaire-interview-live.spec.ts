import { readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

import { expect, test, type Locator, type Page } from "@playwright/test";

import {
  INTERVIEW_API,
  INTERVIEW_SEED_MISSING,
  MEERA,
  S,
  as,
  audioFile,
  boardSession,
  createSession,
  escape,
  fillStartSheet,
  holdUploads,
  openSection,
  openSession,
  raw,
  section,
  seed,
  signInAs,
  uploadTake
} from "./support/interviewStack";

test.skip(Boolean(INTERVIEW_SEED_MISSING), INTERVIEW_SEED_MISSING);
test.use({
  viewport: { width: 1280, height: 900 },
  permissions: ["microphone"],
  launchOptions: { args: ["--use-fake-device-for-media-stream", "--use-fake-ui-for-media-stream"] }
});

const FILES = join(process.env.INTERVIEW_FILES ?? tmpdir(), "interview-uploads");

test.beforeEach(async ({ context }) => {
  await signInAs(context);
});

async function sessionMenu(page: Page) {
  await page.getByRole("button", { name: S.sessionOptions }).click();
  return page.getByRole("dialog", { name: S.sessionOptions });
}

function sectionHeader(page: Page, code: string) {
  const title = seed().sectionTitles[code];
  return page.getByRole("button", { name: new RegExp(`^(Section )?${code},? ${escape(title)}`) }).first();
}

async function serverRecordBy(id: string): Promise<string | undefined> {
  const detail = (await as().getSession(id)) as unknown as { recordBy?: string };
  return detail.recordBy;
}

test("@qf:Q1 a session started by section sends recordBy SECTION and opens at no questions answered", async ({ page }) => {
  await page.goto("/questionnaire/sessions/new");
  const sheet = await fillStartSheet(page, [MEERA]);
  const group = sheet.getByRole("group", { name: S.fieldRecordBy });
  await expect(group.getByRole("button", { name: S.recordBySection, exact: true })).toHaveAttribute("aria-pressed", "true");
  await expect(sheet.getByText(S.fromThisWorkshop).first()).toBeVisible();
  const created = page.waitForResponse((r) => r.request().method() === "POST" && /\/questionnaire\/sessions$/.test(new URL(r.url()).pathname));
  await sheet.getByRole("button", { name: S.startSession }).click();
  const response = await created;
  expect(response.request().postDataJSON()).toMatchObject({ recordBy: "SECTION" });
  const session = (await response.json()) as { id: string; recordBy?: string };
  expect(session.recordBy).toBe("SECTION");
  await expect(page).toHaveURL(new RegExp(`/questionnaire/sessions/${escape(session.id)}`), { timeout: 30_000 });
  await expect(page.getByText(S.questionsOfTotal({ answered: 0, total: 108 }))).toBeVisible();
  await expect(page.getByRole("button", { name: S.review })).toBeVisible();
});

test("@qf:Q1 a Record by change made offline is queued and reaches the server when the signal returns", async ({ page, context }) => {
  const session = await createSession({ recordBy: "QUESTION" });
  await openSession(page, session);
  await context.setOffline(true);
  await page.getByRole("alertdialog").getByRole("button", { name: "Continue offline" }).click();
  const menu = await sessionMenu(page);
  await menu.getByRole("group", { name: S.fieldRecordBy }).getByRole("button", { name: S.recordBySection, exact: true }).click();
  await page.keyboard.press("Escape");
  await expect(page.getByText(S.waitingForSignal).first()).toBeVisible();
  expect(await serverRecordBy(session.id)).toBe("QUESTION");
  await context.setOffline(false);
  await expect.poll(() => serverRecordBy(session.id), { timeout: 60_000 }).toBe("SECTION");
});

test("@qf:Q4 @qf:Q3 several files upload at once, a file already uploaded is flagged and skipped", async ({ page }) => {
  const session = await createSession({ recordBy: "SECTION" });
  const dup = audioFile(FILES, "E-take-already.wav", 2);
  await uploadTake(session, { sectionId: section("E") }, { bytes: new Uint8Array(readFileSync(dup.path)) });
  const original = (await as().getSession(session.id)).recordings[0]?.id;
  const first = audioFile(FILES, "E-take-1.wav", 1);
  const second = audioFile(FILES, "E-take-2.wav", 1);
  await openSession(page, session);
  await openSection(page, "E");
  const record = page.getByRole("button", { name: S.recordSection }).first();
  const upload = page.getByRole("button", { name: S.upload, exact: true }).first();
  const [r, u] = [await record.boundingBox(), await upload.boundingBox()];
  expect(Math.abs(r!.width - u!.width)).toBeLessThanOrEqual(1);
  await upload.click();
  const dialog = page.getByRole("dialog", { name: S.uploadRecordings });
  await expect(dialog).toBeVisible();
  await dialog.locator("input[type=file]").setInputFiles([dup.path, first.path, second.path]);
  await expect(dialog.getByText(/^Already uploaded on /)).toBeVisible({ timeout: 30_000 });
  await expect(dialog.getByRole("radio", { name: S.attachSections, exact: true })).toBeChecked();
  await expect(dialog.locator("[data-sections-helper]")).toHaveText(S.countsForSections({ codes: "E" }));
  await dialog.getByRole("button", { name: S.uploadFiles({ count: 2 }) }).click();
  const again = page.getByRole("dialog", { name: S.alreadyRecordedCode({ code: "E" }) });
  await expect(again).toBeVisible();
  await again.getByRole("button", { name: S.uploadAgain, exact: true }).click();
  await expect
    .poll(async () => (await as().getSession(session.id)).recordings.length, { timeout: 90_000 })
    .toBe(3);
  const takes = (await as().getSession(session.id)).recordings.map((x) => x.id);
  const found = await as().shaLookup([dup.sha256, first.sha256, second.sha256], session.id);
  expect(found.find((m) => m.sha === dup.sha256)?.recordingId, "the duplicate stays the earlier take").toBe(original);
  for (const file of [first, second]) {
    const match = found.find((m) => m.sha === file.sha256);
    expect(match?.sameSession, `${file.path} landed in this session`).toBe(true);
    expect(takes).toContain(match?.recordingId);
  }
});

test("@qf:Q6 Finish lives on Review, and a finished session opens read only", async ({ page }) => {
  const session = await boardSession();
  await openSession(page, session);
  await expect(page.getByRole("button", { name: S.finish, exact: true })).toHaveCount(0);
  await page.getByRole("button", { name: S.review }).click();
  const finished = page.waitForResponse((r) => r.request().method() === "POST" && r.url().endsWith(`/questionnaire/sessions/${session.id}/finish`));
  await page.getByRole("button", { name: S.finish, exact: true }).click();
  const confirm = page.getByRole("dialog").getByRole("button", { name: S.finish, exact: true });
  const confirmed = confirm
    .waitFor({ state: "visible" })
    .then(() => confirm.click())
    .catch(() => undefined);
  const response = await Promise.race([finished, confirmed.then(() => finished)]);
  expect(response.ok()).toBe(true);
  await openSession(page, session);
  await expect(page.getByText(/^Finished on .+\. Read only\.$/)).toBeVisible();
  await openSection(page, "E");
  await expect(page.getByRole("button", { name: S.recordSection })).toHaveCount(0);
  await expect(page.getByRole("button", { name: S.upload, exact: true })).toHaveCount(0);
});

async function uploadThroughSheet(page: Page, opener: Locator, files: string[], confirm: string) {
  await opener.click();
  const dialog = page.getByRole("dialog", { name: S.uploadRecordings });
  await expect(dialog).toBeVisible();
  await dialog.locator("input[type=file]").setInputFiles(files);
  const button = dialog.getByRole("button", { name: confirm });
  await expect(button).toBeEnabled({ timeout: 30_000 });
  return { dialog, button };
}

test("@qf:Q6 leaving with a take still uploading says it keeps going in this tab, and it lands after the user leaves", async ({ page }) => {
  const session = await createSession({ recordBy: "SECTION" });
  const file = audioFile(FILES, "Leave-while-sending.wav", 1);
  await openSession(page, session);
  await openSection(page, "C");
  const release = await holdUploads(page);
  const { button } = await uploadThroughSheet(page, page.getByRole("button", { name: S.upload, exact: true }).first(), [file.path], S.uploadOneFile);
  await button.click();
  await expect(page.locator("[data-section-takes='C'] [data-take-upload='UPLOADING']")).toHaveCount(1, { timeout: 15_000 });
  await page.getByRole("link", { name: S.backToSessions }).click();
  const prompt = page.getByRole("dialog", { name: S.leaveTitle }).or(page.getByRole("alertdialog", { name: S.leaveTitle }));
  await expect(prompt).toBeVisible();
  await expect(prompt).toContainText(S.leaveBodyWebOne);
  await expect(prompt).not.toContainText(/background/i);
  await prompt.getByRole("button", { name: S.leave, exact: true }).click();
  await expect(page).toHaveURL(/\/questionnaire$/, { timeout: 30_000 });
  release();
  await expect
    .poll(async () => (await as().getSession(session.id)).recordings.length, { timeout: 90_000, message: "the take kept uploading after leaving the session" })
    .toBe(1);
});

async function chooseSections(page: Page, scope: Locator, codes: string[]) {
  await scope.getByRole("button", { name: new RegExp(`^${escape(S.attachSections)}\\b`) }).click();
  for (const code of codes) await page.getByRole("option", { name: new RegExp(`^${escape(S.chipSection({ code }))} ·`) }).click();
  await page.keyboard.press("Escape");
}

test("@qf:Q4 Change sections moves a whole-session take into sections, a stale version is reloaded and said, and clearing them moves it back", async ({ page }) => {
  const session = await createSession({ recordBy: "SECTION" });
  await uploadTake(session, null, { durationMs: 70_000 });
  const take = (await as().getSession(session.id)).recordings[0];
  await openSession(page, session);
  const whole = page.locator("[data-whole-session]");
  await expect(whole.locator("[data-whole-take]")).toHaveCount(1);
  await whole.locator("[data-change-sections-open]").click();
  const dialog = page.getByRole("dialog", { name: S.changeSections });
  await expect(dialog.locator("[data-sections-helper]")).toHaveText(S.marksNoSection);
  await chooseSections(page, dialog, ["B", "D"]);
  await expect(dialog.locator("[data-sections-helper]")).toHaveText(S.countsForSections({ codes: "B, D" }));
  await as().patchRecording(take.id, { version: take.version, targets: [] });
  await dialog.locator("[data-change-sections-save]").click();
  await expect(dialog.locator("[data-change-sections-notice]")).toHaveText(S.takeChangedReloaded);
  await dialog.locator("[data-change-sections-save]").click();
  await expect(dialog).toBeHidden({ timeout: 30_000 });
  await expect(sectionHeader(page, "B")).toHaveAttribute("aria-expanded", "true");
  await expect(page.locator("[data-section-body='B'] [data-question-state='SECTION_TAKE']").first()).toBeVisible();
  await expect(sectionHeader(page, "D")).toContainText(S.inSectionTake);
  await expect(whole.locator("[data-whole-take]")).toHaveCount(0);
  const moved = (await as().getSession(session.id)) as unknown as { recordings: { targets: { sectionId: string | null }[] }[]; progress?: { answeredQuestions: number } };
  expect(moved.recordings[0].targets.map((x) => x.sectionId).sort()).toEqual([section("B"), section("D")].sort());
  expect(moved.progress?.answeredQuestions ?? 0, "the session's progress counts sections B and D").toBeGreaterThan(0);

  const row = page.locator("[data-section-takes='B'] [data-take-row-in-place]");
  await row.locator("[data-change-sections-open]").click();
  await expect(dialog.getByRole("button", { name: new RegExp(`^${escape(S.attachSections)}\\b`) })).toContainText("2 selected");
  await expect(dialog.locator("[data-sections-helper]")).toHaveText(S.countsForSections({ codes: "B, D" }));
  for (const code of ["B", "D"]) await dialog.getByRole("button", { name: new RegExp(`^Remove ${escape(S.chipSection({ code }))}`) }).click();
  await expect(dialog.locator("[data-sections-helper]")).toHaveText(S.marksNoSection);
  await dialog.locator("[data-change-sections-save]").click();
  await expect(dialog).toBeHidden({ timeout: 30_000 });
  await expect(whole.locator("[data-whole-take]")).toHaveCount(1);
  await expect(whole.locator("[data-whole-take]")).toBeInViewport();
  expect((await as().getSession(session.id)).recordings[0].targets, "clearing every section moves it back to the whole session").toEqual([]);
});

test("@qf:Q6 every request says what this browser's outbox holds, and the admin list shows the phones holding recordings", async ({ page, browser }) => {
  const session = await createSession({ recordBy: "SECTION" });
  const file = audioFile(FILES, "Held-on-this-browser.wav", 1);
  await openSession(page, session);
  await openSection(page, "B");
  const release = await holdUploads(page);
  const { button } = await uploadThroughSheet(page, page.getByRole("button", { name: S.upload, exact: true }).first(), [file.path], S.uploadOneFile);
  await button.click();
  await expect(page.locator("[data-section-takes='B'] [data-take-upload='UPLOADING']")).toHaveCount(1, { timeout: 15_000 });
  const reported = page.waitForRequest((r) => new URL(r.url()).pathname.startsWith("/api/") && r.headers()["x-outbox-pending"] === "1", { timeout: 60_000 });
  await page.getByRole("button", { name: S.review }).first().click();
  const headers = (await reported).headers();
  expect(headers["x-install-id"]).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/);
  expect(headers["x-outbox-failed"]).toBe("0");
  expect(Number.isNaN(Date.parse(headers["x-outbox-oldest"] ?? ""))).toBe(false);
  release();

  const install = `e2e-${Date.now().toString(36)}-phone`;
  const sent = await fetch(`${INTERVIEW_API}/api/questionnaire/sessions?limit=1`, {
    headers: {
      Authorization: `Bearer ${seed().tokens.other}`,
      "X-App-Platform": "android",
      "X-App-Version": "0.0.7",
      "X-App-Version-Code": "27",
      "X-Install-Id": install,
      "X-Outbox-Pending": "4",
      "X-Outbox-Failed": "1",
      "X-Outbox-Oldest": "2026-11-10T08:00:00Z"
    }
  });
  expect(sent.ok).toBe(true);
  type Holding = { items: { installId: string; pending: number; failed: number; platform: string; oldestAt: string | null; name: string }[] };
  await expect
    .poll(async () => (await raw<Holding>("admin", "GET", "/admin/outbox-reports")).items.find((i) => i.installId === install) ?? null, { timeout: 30_000 })
    .toMatchObject({ pending: 4, failed: 1, platform: "android", oldestAt: "2026-11-10T08:00:00Z", name: seed().users.other.name });
  const listed = (await raw<Holding>("admin", "GET", "/admin/outbox-reports")).items.map((i) => i.oldestAt ?? "");
  expect(listed, "oldest first").toEqual([...listed].sort((a, b) => (a && b ? a.localeCompare(b) : a ? -1 : 1)));

  const admin = await browser.newContext({ viewport: { width: 1280, height: 900 } });
  try {
    await signInAs(admin, "admin");
    await admin.addInitScript((key) => window.localStorage.setItem(key, "on"), `field_repo_admin_view:${seed().users.admin.id}`);
    const adminPage = await admin.newPage();
    await adminPage.goto("/admin");
    const row = adminPage.locator(`[data-phone-row='${install}']`);
    await expect(adminPage.getByRole("heading", { name: S.phonesHoldingTitle })).toBeVisible({ timeout: 30_000 });
    await expect(row).toContainText(S.holdingWaiting({ count: 4 }));
    await expect(row).toContainText(S.holdingFailed({ count: 1 }));
    await expect(row).toContainText(seed().users.other.name);
    await expect(row).toContainText("Android");
  } finally {
    await admin.close();
  }
});
