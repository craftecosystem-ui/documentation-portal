import type { Locator } from "@playwright/test";

import { expect, test } from "./gate";

type Group = { type: string; label: string; total: number; items: { id: string }[] };

const WORDS = ["audio", "craft", "artisan", "workshop", "weaving", "indigo", "product", "tool"];
const ALL_VIEW_CLICK_BUDGET = 40;
const SETUP_ALLOWANCE_MS = 120_000;
const CLICK_ALLOWANCE_MS = 5_000;

function rowsOf(group: Locator): Locator {
  return group.locator(":scope > ul > li");
}

async function loadMoreUntil(more: Locator, rows: Locator, total: number, clicks: number): Promise<number> {
  let used = 0;
  while (used < clicks && (await rows.count()) < total && (await more.count()) > 0) {
    const before = await rows.count();
    await more.click();
    used += 1;
    await expect.poll(() => rows.count(), { timeout: 60_000 }).toBeGreaterThan(before);
  }
  return used;
}

test("data search reaches the last result under All and under its busiest type", async ({ page, gate }) => {
  let word = WORDS[0];
  let groups: Group[] = [];
  for (const candidate of WORDS) {
    const answer = (await gate.get(`/api/search/unified?q=${encodeURIComponent(candidate)}&scope=local&limit=5&page=1`)) as { groups?: Group[] };
    const found = answer.groups ?? [];
    if (found.reduce((n, g) => n + g.total, 0) > groups.reduce((n, g) => n + g.total, 0)) {
      word = candidate;
      groups = found;
    }
  }
  const busiest = [...groups].sort((a, b) => b.total - a.total)[0];
  expect(busiest, "the busiest word finds records").toBeTruthy();

  await page.route(
    (url) => url.pathname.endsWith("/data/visits"),
    async (route) => {
      if (route.request().method() !== "POST") return route.fallback();
      const sent = (route.request().postDataJSON() ?? {}) as { path?: string };
      return route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({ path: sent.path ?? "", visitedAt: new Date().toISOString(), previousVisitAt: null, newFiles: 0, newTranscripts: 0 }),
      });
    },
  );

  await page.goto("/data");
  await page.getByRole("searchbox", { name: "Search all data" }).fill(word);
  const busiestInAll = rowsOf(page.getByTestId(`search-group-${busiest.type}`));
  await expect(busiestInAll.first()).toBeVisible({ timeout: 60_000 });
  await gate.shot("all-first-page");
  const allPerPage = await busiestInAll.count();
  const withinBudget = groups
    .filter((g) => g.total > allPerPage && Math.ceil(g.total / allPerPage) - 1 <= ALL_VIEW_CLICK_BUDGET)
    .sort((a, b) => b.total - a.total)[0];
  gate.count({ query: word, groups: groups.map((g) => `${g.type}:${g.total}`).join(" "), allPerPage, allViewType: withinBudget?.type ?? "none" });
  expect(withinBudget, `a type of “${word}” needs more than one page and fits ${ALL_VIEW_CLICK_BUDGET} Load more clicks`).toBeTruthy();
  test.setTimeout(SETUP_ALLOWANCE_MS + ALL_VIEW_CLICK_BUDGET * CLICK_ALLOWANCE_MS);

  const more = page.getByTestId("search-more");
  const allRows = rowsOf(page.getByTestId(`search-group-${withinBudget.type}`));
  const allClicks = await loadMoreUntil(more, allRows, withinBudget.total, ALL_VIEW_CLICK_BUDGET);
  await gate.shot(`all-${withinBudget.type}-complete`);
  gate.count({ allViewTotal: withinBudget.total, allViewClicks: allClicks });
  gate.expectRow(`All view reaches every ${withinBudget.total} ${withinBudget.type}`, withinBudget.total, await allRows.count());
  gate.expectRow(`All view offers no Show all once every ${withinBudget.type} is listed`, 0, await page.getByTestId(`search-all-${withinBudget.type}`).count());

  await page.goto("/data");
  await page.getByRole("searchbox", { name: "Search all data" }).fill(word);
  await expect(page.getByTestId(`search-all-${busiest.type}`)).toBeVisible({ timeout: 60_000 });
  await page.getByTestId(`search-all-${busiest.type}`).click();
  const busiestRows = rowsOf(page.getByTestId(`search-group-${busiest.type}`));
  await expect.poll(() => busiestRows.count(), { timeout: 60_000 }).toBeGreaterThan(allPerPage);
  const typePerPage = await busiestRows.count();
  const showAllClicks = Math.ceil(busiest.total / typePerPage);
  test.setTimeout(SETUP_ALLOWANCE_MS + (ALL_VIEW_CLICK_BUDGET + showAllClicks) * CLICK_ALLOWANCE_MS);
  gate.count({ busiest: busiest.type, busiestTotal: busiest.total, typePerPage, showAllClicks });
  await loadMoreUntil(more, busiestRows, busiest.total, showAllClicks);
  await page.keyboard.press("End");
  await gate.shot(`${busiest.type}-last-page`);
  gate.expectRow(`Show all reaches every ${busiest.total} ${busiest.type}`, busiest.total, await busiestRows.count());
  gate.expectRow(`Show all ${busiest.total} ${busiest.type} has no Show more left`, 0, await more.count());
});
