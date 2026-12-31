import { expect, test } from "@playwright/test";

import { fieldSelect, pick } from "./fixtures/location";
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

test("a state that does not fit the workshop is named, and only a press changes it", async ({ page }) => {
  const fake = new QuestionnaireFake();
  await fake.install(page);
  await page.goto("/questionnaire/sessions/new?artisanId=a1");
  const place = page.locator("[data-start-sheet] [data-session-place]");
  const state = place.locator('input[name="state"]');
  const district = place.locator('input[name="district"]');
  const notice = place.getByRole("status").locator("[data-address-differs]");
  await expect(state).toHaveValue("Rajasthan");
  await expect(district).toHaveValue("Jaipur");
  await expect(notice).toHaveCount(0);

  await pick(page, "State", "Gujarat");
  await expect(notice).toContainText("The address here is Gujarat, but the workshop Bagru block printing 2026 is in Jaipur, Rajasthan.");
  await expect(state).toHaveValue("Gujarat");
  const town = place.getByLabel("Place", { exact: true });
  const title = page.locator("[data-start-sheet] [data-title-preview]");
  await expect(town).toHaveValue("");
  await expect(title).toContainText("Gujarat");
  await expect(title).not.toContainText("Bagru");
  await notice.getByRole("button", { name: "Keep mine" }).click();
  await expect(notice).toHaveCount(0);
  await expect(state).toHaveValue("Gujarat");
  await expect(town).toHaveValue("");

  await pick(page, "State", "Kerala");
  await expect(notice).toContainText("The address here is Kerala");
  await notice.getByRole("button", { name: "Take the workshop's address" }).click();
  await expect(notice).toHaveCount(0);
  await expect(state).toHaveValue("Rajasthan");
  await expect(district).toHaveValue("Jaipur");
  await expect(town).toHaveValue("Bagru");
  await expect(title).toContainText("Bagru");
  await page.locator("[data-start-sheet]").getByRole("button", { name: "Start session" }).click();
  await expect.poll(() => fake.calledWith("POST", "/questionnaire/sessions").length, { timeout: 15_000 }).toBe(1);
});

test("a typed town stays beside any address, and an edited address takes the workshop's town with it", async ({ page }) => {
  const fake = new QuestionnaireFake();
  Object.assign(fake.sessions[0], { place: "Bagru", workshop: { id: "w1", name: "Bagru block printing 2026" }, location: { latitude: 26.8, longitude: 75.5, state: "Rajasthan", district: "Jaipur" } });
  await fake.install(page);
  await page.goto("/questionnaire/sessions/new?artisanId=a1");
  const town = page.locator("[data-start-sheet]").getByLabel("Place", { exact: true });
  await expect(town).toHaveValue("Bagru");
  await town.fill("Bagr");
  await town.fill("Bagru");
  await pick(page, "State", "Gujarat");
  await expect(page.locator("[data-address-differs]")).toHaveCount(1);
  await expect(town).toHaveValue("Bagru");

  await page.goto("/questionnaire/sessions/s-1");
  await page.getByRole("button", { name: "Session options" }).click();
  await page.locator("[data-session-actions]").getByRole("menuitem", { name: "Edit details" }).click();
  const dialog = page.getByRole("dialog").first();
  await expect(dialog.getByLabel("Place", { exact: true })).toHaveValue("Bagru");
  await fieldSelect(page, "State").click();
  const open = page.locator("[data-anchored-popover]").last();
  await open.getByRole("combobox").fill("Gujarat");
  await open.getByRole("option", { name: "Gujarat", exact: true }).first().click();
  await expect(dialog.getByLabel("Place", { exact: true })).toHaveValue("");
  await dialog.getByRole("button", { name: "Save", exact: true }).click();
  await expect.poll(() => fake.calledWith("PATCH", "/questionnaire/sessions/s-1").length).toBe(1);
  expect(fake.calledWith("PATCH", "/questionnaire/sessions/s-1")[0].body).toMatchObject({ place: "Gujarat", location: { state: "Gujarat" } });
});
