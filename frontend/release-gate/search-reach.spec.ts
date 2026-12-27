import type { Locator, Page } from "@playwright/test";
import { join } from "node:path";

import { expect, type Gate, test } from "./gate";

type Group = { type: string; label: string; total: number; items: { id: string }[] };
type Scan = { word: string; groups: Group[] };
type Candidate = { word: string; group: Group; clicks: number; sized: boolean };

const WORDS = ["audio", "craft", "artisan", "workshop", "weaving", "indigo", "product", "tool"];
const ALL_VIEW_CLICK_BUDGET = 40;
const SETUP_ALLOWANCE_MS = 120_000;
const CLICK_ALLOWANCE_MS = 5_000;
const ARRIVAL_ROUNDS = 3;

function groupRows(page: Page, type: string): Locator {
  return page.getByTestId(`search-group-${type}`).locator(":scope > ul > li");
}

function focusedRows(page: Page): Locator {
  return page.getByTestId("search-results").getByRole("list", { name: "Results", exact: true }).locator(":scope > li");
}

function clicksFor(total: number, perPage: number): number {
  return Math.ceil(total / perPage) - 1;
}

function allViewCandidate(scans: Scan[], perPage: number): Candidate | undefined {
  const multiPage = scans.flatMap((scan) => scan.groups.filter((group) => group.total > perPage).map((group) => ({ word: scan.word, group })));
  const fitting = multiPage
    .filter((entry) => clicksFor(entry.group.total, perPage) <= ALL_VIEW_CLICK_BUDGET)
    .sort((a, b) => b.group.total - a.group.total)[0];
  if (fitting) return { ...fitting, clicks: ALL_VIEW_CLICK_BUDGET, sized: false };
  const smallest = [...multiPage].sort((a, b) => a.group.total - b.group.total)[0];
  return smallest ? { ...smallest, clicks: clicksFor(smallest.group.total, perPage), sized: true } : undefined;
}

async function settled(page: Page): Promise<void> {
  await expect(page.getByTestId("search-results")).not.toHaveAttribute("aria-busy", "true", { timeout: 60_000 });
}

async function loadMoreUntil(page: Page, rows: Locator, total: number, clicks: number): Promise<number> {
  const more = page.getByTestId("search-more");
  let used = 0;
  while (used < clicks) {
    await settled(page);
    const before = await rows.count();
    if (before >= total || (await more.count()) === 0) break;
    await more.click({ timeout: 60_000 });
    used += 1;
    await expect.poll(() => rows.count(), { timeout: 60_000 }).toBeGreaterThan(before);
  }
  await settled(page);
  return used;
}

async function totalNow(gate: Gate, word: string, type: string): Promise<number> {
  const answer = (await gate.get(`/api/search/unified?q=${encodeURIComponent(word)}&scope=local&limit=5&page=1`)) as { groups?: Group[] };
  return answer.groups?.find((group) => group.type === type)?.total ?? 0;
}

async function loadArrivals(page: Page, rows: Locator, gate: Gate, word: string, type: string, perPage: number): Promise<{ after: number; clicks: number }> {
  let after = await totalNow(gate, word, type);
  let clicks = 0;
  for (let round = 0; round < ARRIVAL_ROUNDS && after > (await rows.count()); round += 1) {
    const extra = Math.ceil((after - (await rows.count())) / perPage);
    test.setTimeout(test.info().timeout + extra * CLICK_ALLOWANCE_MS);
    const used = await loadMoreUntil(page, rows, after, extra);
    clicks += used;
    after = await totalNow(gate, word, type);
    if (used === 0) break;
  }
  return { after, clicks };
}

function expectReached(gate: Gate, item: string, first: number, after: number, reached: number): boolean {
  const least = Math.min(first, after);
  const most = Math.max(first, after);
  return gate.expectRow(item, least === most ? first : `${least} to ${most}`, reached, reached >= least && reached <= most);
}

async function search(page: Page, word: string): Promise<void> {
  await page.goto("/data");
  await page.getByRole("searchbox", { name: "Search all data" }).fill(word);
}

test("data search reaches the last result under All and under its busiest type", async ({ page, gate }) => {
  const scans: Scan[] = [];
  for (const word of WORDS) {
    const answer = (await gate.get(`/api/search/unified?q=${encodeURIComponent(word)}&scope=local&limit=5&page=1`)) as { groups?: Group[] };
    scans.push({ word, groups: answer.groups ?? [] });
  }
  const sum = (scan: Scan) => scan.groups.reduce((n, g) => n + g.total, 0);
  const busiestScan = scans.reduce((best, scan) => (sum(scan) > sum(best) ? scan : best));
  const busiest = [...busiestScan.groups].sort((a, b) => b.total - a.total)[0];
  expect(busiest, "the busiest word finds records").toBeTruthy();
  const apiPerPage = Math.max(...scans.flatMap((scan) => scan.groups.filter((g) => g.total > g.items.length).map((g) => g.items.length)), 1);
  const candidate = allViewCandidate(scans, apiPerPage);
  gate.count({ scanned: scans.map((s) => `${s.word}=${s.groups.map((g) => `${g.type}:${g.total}`).join(",")}`).join(" "), apiPerPage });
  expect(candidate, `some type of ${WORDS.join(", ")} needs more than one page of the All view`).toBeTruthy();

  const target = candidate!.group;
  await search(page, candidate!.word);
  const allRows = groupRows(page, target.type);
  await expect(allRows.first()).toBeVisible({ timeout: 60_000 });
  await gate.shot("all-first-page");
  await settled(page);
  const allPerPage = await allRows.count();
  expect(allPerPage, `the All view's first page of ${target.type} is a partial page`).toBeLessThan(target.total);
  const allClicks = candidate!.sized ? clicksFor(target.total, allPerPage) : ALL_VIEW_CLICK_BUDGET;
  test.setTimeout(SETUP_ALLOWANCE_MS + allClicks * CLICK_ALLOWANCE_MS);
  gate.count({
    allViewWord: candidate!.word,
    allViewType: target.type,
    allViewTotal: target.total,
    allPerPage,
    allViewBudget: allClicks,
    allViewBudgetSizedToType: candidate!.sized
  });

  const more = page.getByTestId("search-more");
  const usedClicks = await loadMoreUntil(page, allRows, target.total, allClicks);
  const allArrivals = await loadArrivals(page, allRows, gate, candidate!.word, target.type, allPerPage);
  await gate.shot(`all-${target.type}-complete`);
  gate.count({ allViewClicks: usedClicks, allViewTotalAfter: allArrivals.after, allViewArrivalClicks: allArrivals.clicks });
  expectReached(gate, `All view for “${candidate!.word}” reaches every ${target.total} ${target.type}`, target.total, allArrivals.after, await allRows.count());
  gate.expectRow(`All view offers no Show all once every ${target.type} is listed`, 0, await page.getByTestId(`search-all-${target.type}`).count());

  await search(page, busiestScan.word);
  await expect(page.getByTestId(`search-all-${busiest.type}`)).toBeVisible({ timeout: 60_000 });
  const focusedAnswer = page.waitForResponse((response) => {
    const url = new URL(response.url());
    return url.pathname.endsWith("/search/unified") && url.searchParams.get("type") === busiest.type && url.searchParams.get("page") === "1";
  });
  await page.getByTestId(`search-all-${busiest.type}`).click();
  await focusedAnswer;
  await settled(page);
  const busiestRows = focusedRows(page);
  await expect.poll(() => busiestRows.count(), { timeout: 60_000 }).toBeGreaterThan(allPerPage);
  const typePerPage = await busiestRows.count();
  const showAllClicks = Math.ceil(busiest.total / typePerPage);
  test.setTimeout(SETUP_ALLOWANCE_MS + (allClicks + allArrivals.clicks + showAllClicks) * CLICK_ALLOWANCE_MS);
  gate.count({ busiestWord: busiestScan.word, busiest: busiest.type, busiestTotal: busiest.total, typePerPage, showAllClicks });
  await loadMoreUntil(page, busiestRows, busiest.total, showAllClicks);
  const busiestArrivals = await loadArrivals(page, busiestRows, gate, busiestScan.word, busiest.type, typePerPage);
  gate.count({ busiestTotalAfter: busiestArrivals.after, busiestArrivalClicks: busiestArrivals.clicks });
  expectReached(gate, `Show all reaches every ${busiest.total} ${busiest.type}`, busiest.total, busiestArrivals.after, await busiestRows.count());
  gate.expectRow(`Show all ${busiest.total} ${busiest.type} has no Show more left`, 0, await more.count());
  await page.keyboard.press("End");
  await page.screenshot({ path: join(gate.dir, `${busiest.type}-last-page.png`) });
});
