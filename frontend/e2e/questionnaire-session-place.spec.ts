import { expect, test } from "@playwright/test";

import { QuestionnaireFake } from "./support/qv2Fake";

const SHOTS = process.env.E2E_SHOT_DIR ?? "test-results/questionnaire-session-place";
const WIDTHS = [390] as const;

test.describe.configure({ mode: "serial" });

for (const width of WIDTHS) {
  test(`editing a session pre-fills its saved location and crafts and saves a change at ${width}`, async ({ page }) => {
    await page.setViewportSize({ width, height: 1100 });
    const fake = new QuestionnaireFake();
    Object.assign(fake.sessions[0], {
      place: "Sanganer",
      crafts: ["Hand Block Printing", "Weaving"],
      craftsByHand: ["Weaving"],
      location: { latitude: 26.8213, longitude: 75.7849, accuracy: 9, placeName: "Sanganer", state: null, district: null, village: "Sanganer" }
    });
    await fake.install(page);
    await page.goto("/questionnaire/sessions/s-1");
    await page.getByRole("button", { name: "Session options" }).click();
    await page.locator("[data-session-actions]").getByRole("menuitem", { name: "Edit details" }).click();
    const dialog = page.getByRole("dialog");
    const place = dialog.locator("[data-session-place]");
    await expect(place.getByLabel("Place", { exact: true })).toHaveValue("Sanganer");
    await expect(place.locator('input[name="latitude"]')).toHaveValue("26.8213");
    await expect(place.locator('input[name="village"]')).toHaveValue("Sanganer");
    await expect(dialog.locator("[data-session-crafts-field]")).toContainText("Weaving");
    await dialog.screenshot({ path: `${SHOTS}/edit-session-captured-at-${width}.png` });
    await place.getByText("Captured at", { exact: true }).click();
    await place.locator('input[name="latitude"]').fill("26.9");
    await dialog.getByRole("button", { name: "Save" }).click();
    await expect.poll(() => fake.calledWith("PATCH", "/questionnaire/sessions/s-1").length).toBe(1);
    expect(fake.calledWith("PATCH", "/questionnaire/sessions/s-1")[0].body).toMatchObject({
      place: "Sanganer",
      location: { latitude: 26.9, longitude: 75.7849, village: "Sanganer" }
    });
  });
}
