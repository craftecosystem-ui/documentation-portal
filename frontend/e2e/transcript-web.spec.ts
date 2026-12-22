import { expect, test, type Page } from "@playwright/test";

import type { Transcript } from "../lib/transcript/contract";
import { MEDIA_ID, TranscriptFake } from "./support/transcriptFake";

test.use({ launchOptions: { args: ["--autoplay-policy=no-user-gesture-required"] } });

async function open(page: Page, fake: TranscriptFake) {
  await page.context().grantPermissions(["clipboard-read", "clipboard-write"]);
  await fake.install(page);
  await page.goto(`/media/${MEDIA_ID}`);
  const viewer = page.locator(`[data-transcript-viewer="${MEDIA_ID}"]`);
  await expect(viewer).toBeVisible({ timeout: 30_000 });
  return viewer;
}

async function pick(page: Page, menuButton: ReturnType<Page["locator"]>, item: string) {
  await menuButton.click();
  await page.locator(`[role="menu"] [data-menu-item="${item}"]`).click();
}

test.describe("desktop actions", () => {
  test.use({ viewport: { width: 1280, height: 900 } });

  test("hostile markdown renders inert", async ({ page }) => {
    const fake = new TranscriptFake();
    fake.hostile = true;
    const viewer = await open(page, fake);
    const summary = viewer.locator("[data-transcript-summary]");
    await expect(summary).toContainText("Safe bold line.");
    await viewer.getByTestId("ask-open").click();
    await viewer.locator("[data-ask-panel] input").fill("What is in the paste?");
    await viewer.locator("[data-ask-panel] button[type=submit]").click();
    const answer = viewer.locator("[data-ask-answer]");
    await expect(answer).toContainText("Safe bold line.");
    for (const scope of [summary, answer]) {
      await expect(scope.locator("script, img, iframe, [onerror]")).toHaveCount(0);
      await expect(scope.locator('a[href^="javascript"]')).toHaveCount(0);
      await expect(scope.getByText("click me")).toBeVisible();
      const ok = scope.locator('a[href="https://example.org/"]');
      await expect(ok).toHaveAttribute("rel", "noopener noreferrer nofollow");
    }
    await clickIsHarmless(page, answer);
    expect(await page.evaluate(() => (window as unknown as { __pwned?: string }).__pwned ?? null)).toBeNull();
  });

  test("speaker names: one tap applies to every turn", async ({ page }) => {
    const fake = new TranscriptFake();
    const viewer = await open(page, fake);
    await viewer.getByTestId("speakers-open").click();
    await viewer.locator('[data-speaker-row="speaker_1"] [data-candidate="Meena Devi"]').click();
    await expect(viewer.locator('[data-turn-id="turn_b"] [data-speaker]')).toHaveText("Meena Devi");
    const put = fake.calledWith("PUT", `/transcripts/${MEDIA_ID}/speakers`)[0].body as { baseRevision: number; mappings: unknown[] };
    expect(put).toEqual({ baseRevision: 3, mappings: [{ speakerKey: "speaker_1", name: "Meena Devi", role: "ARTISAN", personId: "a_2" }] });
  });

  test("editing a turn marks it Edited and offers Re-translate this turn", async ({ page }) => {
    const fake = new TranscriptFake();
    const viewer = await open(page, fake);
    await viewer.getByRole("button", { name: "Edit Giriraj at 00:00:09" }).click();
    const editor = viewer.locator('[data-turn-id="turn_b"] [data-turn-editor]');
    await editor.locator("textarea").first().fill("हम dabu के लिए मिट्टी और गोंद मिलाते हैं।");
    await editor.getByRole("button", { name: "Save" }).click();
    const row = viewer.locator('[data-turn-id="turn_b"]');
    await expect(row).toContainText("Edited");
    expect(fake.calledWith("PATCH", `/transcripts/${MEDIA_ID}/turns/turn_b`)[0].body).toEqual({ baseRevision: 1, text: "हम dabu के लिए मिट्टी और गोंद मिलाते हैं।" });
    await viewer.locator('[data-tab="english"]').click();
    await expect(row).toContainText("Out of date");
    await row.locator('[data-retranslate="turn_b"]').click();
    await expect(row).toContainText("Re-translated:");
  });

  test("a read-only reader is told once and offered no edit, speaker or re-translate control", async ({ page }) => {
    const fake = new TranscriptFake();
    const message = "Read-only: part of a workshop you oversee.";
    const view = fake.view as unknown as Transcript;
    view.readOnly = { code: "HELD_POST", message };
    view.permissions = { ...view.permissions, edit: false, retry: false, autodraft: false, mapSpeakers: false };
    view.turns[1].translation.status = "STALE";
    const viewer = await open(page, fake);
    await expect(viewer.locator('[data-transcript-read-only="HELD_POST"]')).toHaveText(message);
    await expect(viewer.getByText(message)).toHaveCount(1);
    await expect(viewer.getByRole("button", { name: "Edit Giriraj at 00:00:09" })).toHaveCount(0);
    await expect(viewer.getByTestId("speakers-open")).toHaveCount(0);
    await viewer.locator('[data-tab="english"]').click();
    await expect(viewer.locator('[data-retranslate="turn_b"]')).toHaveCount(0);
    await expect(viewer.getByTestId("ask-open")).toBeVisible();
  });

  test("the Markdown download carries the server's name", async ({ page }) => {
    const viewer = await open(page, new TranscriptFake());
    const download = page.waitForEvent("download");
    await pick(page, viewer.getByTestId("download"), "md");
    expect((await download).suggestedFilename()).toBe("DesignWorkshop_Interview_2026-06-24_Giriraj-Prasad-Chhipa_Transcript.md");
  });

  test("Gemini declined: an editor adds the English, one paragraph per turn, and the notice goes", async ({ page }) => {
    const fake = declined(new TranscriptFake(), "DECLINED");
    const viewer = await open(page, fake);
    const notice = viewer.locator('[data-english-notice="DECLINED"]');
    await expect(notice).toContainText("This recording couldn't be translated automatically");
    await notice.getByTestId("add-english-open").click();
    await notice.getByTestId("add-english-text").fill("How do you make these colours?\n\nWe mix clay and gum.");
    await expect(notice.locator("[data-english-plan]")).toHaveText("2 paragraphs, one for each turn.");
    await notice.getByTestId("add-english-save").click();
    await expect(viewer.locator("[data-english-notice]")).toHaveCount(0);
    expect(fake.calledWith("POST", `/transcripts/${MEDIA_ID}/english`)[0].body).toEqual({
      baseRevision: 3,
      text: "How do you make these colours?\n\nWe mix clay and gum."
    });
    await viewer.locator('[data-tab="english"]').click();
    await expect(viewer.locator('[data-turn-id="turn_b"]')).toContainText("We mix clay and gum.");
  });
});

function declined(fake: TranscriptFake, notice: "DECLINED" | "UNAVAILABLE"): TranscriptFake {
  const view = fake.view as unknown as Transcript;
  view.turns = view.turns.map((turn) => ({ ...turn, translation: { ...turn.translation, text: null, status: "FAILED" } }));
  view.englishNotice = notice;
  view.manualEnglish = null;
  view.permissions = { ...view.permissions, addEnglish: notice === "DECLINED", edit: notice === "DECLINED" };
  if (notice === "UNAVAILABLE") view.badges = [];
  return fake;
}

async function clickIsHarmless(page: Page, scope: ReturnType<Page["locator"]>) {
  await scope.getByText("click me").click();
  await page.waitForTimeout(200);
}

test.describe("media transcription choice", () => {
  test.use({ viewport: { width: 1280, height: 900 } });

  test("@qf:F1 a video plays in the transcript viewer and karaoke follows the video", async ({ page }) => {
    const fake = new TranscriptFake().asVideo();
    const viewer = await open(page, fake);
    const video = viewer.getByTestId("transcript-video");
    await expect(video).toBeVisible();
    await expect(viewer.locator("audio[data-transcript-audio]")).toHaveCount(0);
    await viewer.locator('[data-turn-id="turn_a"] [data-word="3"]').click();
    await expect.poll(() => video.evaluate((element: HTMLVideoElement) => element.currentTime), { timeout: 10_000 }).toBeGreaterThanOrEqual(5.1);
    await expect(viewer.locator('[data-turn-id="turn_a"]')).toHaveAttribute("data-active", "true");
    await viewer.locator('[data-turn-id="turn_b"] [data-seek-ms="9000"]').click();
    await expect.poll(() => video.evaluate((element: HTMLVideoElement) => element.currentTime), { timeout: 10_000 }).toBeGreaterThanOrEqual(9);
    await expect(viewer.locator('[data-turn-id="turn_b"]')).toHaveAttribute("data-active", "true");
    await video.evaluate((element: HTMLVideoElement) => element.pause());
  });

  test("@qf:F5 the backfill ships off, shows its estimate and starts only after the confirmation", async ({ page }) => {
    const fake = new TranscriptFake();
    fake.role = "MASTER_ADMIN";
    await fake.install(page);
    await page.goto("/settings/api-keys");
    const panel = page.getByTestId("transcript-backfill");
    const backfill = panel.getByRole("switch", { name: "Transcribe and translate all previously uploaded media" });
    await expect(backfill).toHaveAttribute("aria-checked", "false", { timeout: 30_000 });
    await expect(panel.getByTestId("transcript-backfill-estimate")).toHaveText("42 files, about 10.5 h, about $3.57");
    await backfill.click();
    const confirm = panel.getByTestId("transcript-backfill-confirm");
    await expect(confirm).toBeVisible();
    await confirm.getByRole("button", { name: "Cancel" }).click();
    await expect(confirm).toHaveCount(0);
    await expect(backfill).toHaveAttribute("aria-checked", "false");
    expect(fake.calledWith("PUT", "/settings/transcription")).toHaveLength(0);
    await backfill.click();
    await panel.getByTestId("transcript-backfill-confirm").getByRole("button", { name: "Start backfill" }).click();
    await expect(backfill).toHaveAttribute("aria-checked", "true");
    expect(fake.calledWith("PUT", "/settings/transcription").map((call) => call.body)).toEqual([{ transcriptBackfill: true, confirmBackfill: true }]);
  });
});
