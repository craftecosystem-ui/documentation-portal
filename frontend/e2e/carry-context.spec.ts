import { expect, test, type Page } from "@playwright/test";

const EMAIL = process.env.E2E_EMAIL ?? "";
const PASSWORD = process.env.E2E_PASSWORD ?? "";

test.skip(!EMAIL || !PASSWORD, "Set E2E_EMAIL and E2E_PASSWORD to run the signed-in specs.");

type ArtisanRow = { id: string; name: string; place: string; craftId?: string | null; craft?: { name?: string } | null };

async function signIn(page: Page) {
  await page.goto("/login");
  await page.getByPlaceholder("Enter your email").fill(EMAIL);
  await page.getByPlaceholder("Enter your password").fill(PASSWORD);
  await page.getByRole("button", { name: /sign in/i }).click();
  await page.waitForURL((url) => !url.pathname.startsWith("/login"), { timeout: 60_000 });
}

async function twoArtisans(page: Page): Promise<[ArtisanRow, ArtisanRow]> {
  const rows = await page.evaluate(async (apiBase) => {
    const token = window.localStorage.getItem("field_repo_token");
    const response = await fetch(`${apiBase}/api/artisans?pageSize=100`, { headers: { Authorization: `Bearer ${token}` } });
    return (await response.json()).items as ArtisanRow[];
  }, process.env.NEXT_PUBLIC_API_URL ?? "https://d2b34i3e92al6i.cloudfront.net");
  const byCraft = new Map<string, ArtisanRow[]>();
  for (const row of rows) {
    if (!row.craftId) continue;
    byCraft.set(row.craftId, [...(byCraft.get(row.craftId) ?? []), row]);
  }
  const pair = [...byCraft.values()].find((group) => group.length >= 2);
  if (!pair) throw new Error("Need two artisans sharing a craft to test the switch.");
  return [pair[0], pair[1]];
}

function handoffHref(path: string, artisan: ArtisanRow) {
  const params = new URLSearchParams({
    artisanId: artisan.id,
    artisanName: artisan.name,
    place: artisan.place,
    craftId: artisan.craftId ?? "",
    craftName: artisan.craft?.name ?? ""
  });
  return `${path}?${params.toString()}`;
}

test.describe("Carry-forward artisan context", () => {
  test.beforeEach(async ({ page }) => {
    await signIn(page);
    await page.evaluate(() => {
      for (const key of Object.keys(window.localStorage)) {
        if (key.startsWith("field_repo_carry_context:")) window.localStorage.removeItem(key);
      }
    });
  });

  test("never stores identity numbers, and never leaks across accounts", async ({ page }) => {
    const [first] = await twoArtisans(page);
    await page.goto(handoffHref("/products/new", first));
    await expect(page.getByRole("status").filter({ hasText: "Continuing with" })).toBeVisible();

    const stored = await page.evaluate(() => {
      const key = Object.keys(window.localStorage).find((k) => k.startsWith("field_repo_carry_context:"));
      return { key, raw: key ? window.localStorage.getItem(key) : null };
    });
    expect(stored.raw).toBeTruthy();
    expect(stored.raw?.toLowerCase()).not.toContain("aadhaar");
    expect(stored.raw?.toLowerCase()).not.toContain("pehchan");
    expect(JSON.parse(stored.raw as string).userId).toBeTruthy();
    expect(stored.key).toMatch(/^field_repo_carry_context:.+/);

    await page.evaluate((key) => {
      const row = JSON.parse(window.localStorage.getItem(key as string) as string);
      row.userId = "someone-else";
      window.localStorage.setItem(key as string, JSON.stringify(row));
    }, stored.key);
    await page.goto("/tools/new");
    await expect(page.getByRole("status").filter({ hasText: "Continuing with" })).toHaveCount(0);
  });
});
