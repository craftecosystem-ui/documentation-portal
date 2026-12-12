import { expect, test, type Browser, type Locator, type Page } from "@playwright/test";

import { DataExplorerFake, expectedBytes } from "./support/dataExplorerFake";

type Size = { name: string; width: number; height: number; mobile: boolean };

const DESKTOP: Size = { name: "desktop", width: 1366, height: 900, mobile: false };

async function openExplorer(browser: Browser, options: { size?: Size; theme?: "light" | "dark"; path?: string; query?: string } = {}) {
  const size = options.size ?? DESKTOP;
  const context = await browser.newContext({
    viewport: { width: size.width, height: size.height },
    isMobile: size.mobile,
    hasTouch: size.mobile,
    colorScheme: options.theme ?? "light",
    serviceWorkers: "block",
    acceptDownloads: true
  });
  const fake = new DataExplorerFake();
  await fake.install(context, options.theme ?? "light");
  const page = await context.newPage();
  const search = new URLSearchParams(options.query ?? "");
  if (options.path) search.set("path", options.path);
  const text = search.toString();
  await page.goto(`/data${text ? `?${text}` : ""}`);
  await expect(page.getByTestId("download-folder")).toBeVisible();
  return { context, page, fake };
}

function readZip(bytes: Buffer): { name: string; size: number; data: Buffer }[] {
  let end = bytes.length - 22;
  while (end >= 0 && bytes.readUInt32LE(end) !== 0x06054b50) end -= 1;
  const count = bytes.readUInt16LE(end + 10);
  let at = bytes.readUInt32LE(end + 16);
  const out: { name: string; size: number; data: Buffer }[] = [];
  for (let i = 0; i < count; i += 1) {
    const size = bytes.readUInt32LE(at + 24);
    const nameLength = bytes.readUInt16LE(at + 28);
    const extra = bytes.readUInt16LE(at + 30);
    const offset = bytes.readUInt32LE(at + 42);
    const name = bytes.subarray(at + 46, at + 46 + nameLength).toString("utf8");
    const start = offset + 30 + bytes.readUInt16LE(offset + 26) + bytes.readUInt16LE(offset + 28);
    out.push({ name, size, data: bytes.subarray(start, start + size) });
    at += 46 + nameLength + extra;
  }
  return out;
}

async function savedZip(page: Page): Promise<Buffer> {
  const encoded = await page.evaluate(async () => {
    const name = (window as unknown as { __savedAs?: string }).__savedAs ?? "download.zip";
    const root = await navigator.storage.getDirectory();
    const file = await (await root.getFileHandle(name)).getFile();
    return await new Promise<string>((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => {
        const url = String(reader.result);
        resolve(url.slice(url.indexOf(",") + 1));
      };
      reader.onerror = () => reject(reader.error);
      reader.readAsDataURL(file);
    });
  });
  return Buffer.from(encoded, "base64");
}

function fileRow(page: Page, name: string): Locator {
  return page.locator("[data-file-row]").filter({ hasText: name });
}

async function rowAction(page: Page, name: string, action: string | RegExp): Promise<Locator> {
  const row = fileRow(page, name);
  await expect(row).toBeVisible();
  if ((page.viewportSize()?.width ?? 1280) < 640) await row.getByRole("button", { name: `More for ${name}` }).click();
  const button = row.getByRole("button", { name: action });
  await button.evaluate((node) => node.scrollIntoView({ block: "center" }));
  return button;
}

function tray(page: Page): Locator {
  return page.getByTestId("downloads-tray");
}

function trayItem(page: Page, label: string | RegExp): Locator {
  return tray(page).getByTestId("tray-item").filter({ hasText: label });
}

function folderDownload(page: Page): Locator {
  return page.getByTestId("download-folder").getByRole("button", { name: /^Download( folder| workshop|$| ·)/ });
}

test.describe("@qf:X4 thumbnails", () => {
  test("a folder shows thumbnails and never loads the originals", async ({ browser }) => {
    const { context, page, fake } = await openExplorer(browser, { path: "workshops/bagru" });
    try {
      await expect(page.locator('img[src*="/thumbnail"]').first()).toBeVisible();
      await expect.poll(() => fake.calledWith("GET", "/data/media/img1/thumbnail").length).toBeGreaterThan(0);
      expect(fake.servedFiles.filter((id) => id.startsWith("original-"))).toEqual([]);
    } finally {
      await context.close();
    }
  });
});

test.describe("@qf:X5 previews", () => {
  test("a time link opens the file at that second and a file without a transcript says so", async ({ browser }) => {
    const { context, page } = await openExplorer(browser, { path: "workshops/bagru", query: "preview=vid1&t=12" });
    try {
      const dialog = page.getByRole("dialog", { name: "loom.mp4" });
      await expect(dialog.locator("video")).toHaveAttribute("src", /#t=12$/);
      await expect(dialog.getByText("No transcript for this file.")).toBeVisible();
    } finally {
      await context.close();
    }
  });
});

test.describe("@qf:X12 transcripts on demand", () => {
  test("@qf:X7 every transcript format comes as one zip, per file and per folder, through the tray", async ({ browser }) => {
    const { context, page, fake } = await openExplorer(browser, { path: "workshops/bagru" });
    try {
      await fileRow(page, "interview.m4a").getByRole("button", { name: "Transcript", exact: true }).click();
      await fileRow(page, "interview.m4a").getByRole("button", { name: "All formats (.zip), interview.m4a" }).click();
      await expect(trayItem(page, "Transcript · interview.m4a")).toHaveAttribute("data-status", "saved");
      expect(fake.calls.some((call) => call.path === "/transcripts/aud1/download" && call.query.get("format") === "zip")).toBe(true);
      await page.getByRole("tab", { name: /Transcripts/ }).click();
      await page.getByTestId("transcripts-tab").getByRole("button", { name: /^Transcripts \(\.zip\)/ }).click();
      await expect(trayItem(page, "Transcripts · Bagru 2026")).toHaveAttribute("data-status", "saved");
      expect(fake.calls.some((call) => call.path === "/data/transcript-bundle" && call.query.get("path") === "workshops/bagru")).toBe(true);
    } finally {
      await context.close();
    }
  });
});

test.describe("@qf:X10 downloads go through one tray", () => {
  test("a folder zip streams to disk, lists the failed file and says so aloud", async ({ browser }) => {
    const { context, page } = await openExplorer(browser, { path: "workshops/bagru" });
    try {
      await folderDownload(page).click();
      const item = trayItem(page, "Bagru 2026");
      await expect(item).toContainText(/Saved 6 of 7 files\. 1 failed\./);
      await expect(item.getByTestId("failed-files")).toContainText("missing.jpg");
      await expect(item).toHaveAttribute("data-outcome", "partial");
      await expect(item).toContainText("Partly saved");
      await expect(item).not.toHaveClass(/bg-success-100|border-green-300/);
      await expect(item).toHaveClass(/bg-amber-50/);
      await expect(page.getByTestId("download-announcer")).toHaveText(/Download finished\. 1 file failed\./);
      const entries = readZip(await savedZip(page));
      const names = entries.map((entry) => entry.name);
      expect(names).toContain("details.txt");
      expect(names).toContain("kamla/portrait.jpg");
      expect(names).toContain("_failed-downloads.txt");
      expect(names).not.toContain("missing.jpg");
      expect(entries.find((entry) => entry.name === "loom.mp4")!.data.equals(expectedBytes("vid1", 90_000))).toBe(true);
      await expect(tray(page)).toContainText("Closing this tab asks first.");
    } finally {
      await context.close();
    }
  });

  test("a broken file turns its tray card and row red and Retry tries again", async ({ browser }) => {
    const { context, page } = await openExplorer(browser, { path: "workshops/bagru" });
    try {
      await page.route("**/api/data/media/img1/download", (route) => route.fulfill({ status: 404, contentType: "application/json", body: JSON.stringify({ detail: "This file is gone." }) }));
      await (await rowAction(page, "photo.jpg", "Download photo.jpg")).click();
      const item = trayItem(page, "photo.jpg");
      await expect(item).toHaveAttribute("data-status", "failed");
      await expect(item).toHaveClass(/bg-error-100/);
      await expect(fileRow(page, "photo.jpg")).toHaveClass(/bg-error-100/);
      await page.unroute("**/api/data/media/img1/download");
      await item.getByRole("button", { name: /Retry|Try now/ }).click();
      await expect(item).toHaveAttribute("data-status", "saved");
    } finally {
      await context.close();
    }
  });
});

test.describe("@qf:X6 the report never saves an error as a file", () => {
  test("Report (.xlsx) asks for options, then the checked workbook lands in the tray", async ({ browser }) => {
    const { context, page, fake } = await openExplorer(browser, { path: "workshops/bagru" });
    try {
      await page.getByTestId("download-folder").getByRole("button", { name: "Report (.xlsx)" }).click();
      const dialog = page.getByRole("dialog", { name: "Report (.xlsx)" });
      await expect(dialog.getByRole("list", { name: "Sheets" })).toContainText("Artisans");
      await dialog.getByRole("button", { name: "Make report" }).click();
      await expect(dialog).toHaveCount(0);
      const item = trayItem(page, "Report (.xlsx) · Bagru 2026");
      await expect(item).toHaveAttribute("data-status", "saved");
      await expect(item).toHaveClass(/bg-success-100/);
      const asked = fake.calls.filter((call) => call.path === "/data/report" && call.query.get("format") === "xlsx");
      expect(asked).toHaveLength(1);
      expect(asked[0].query.get("path")).toBe("workshops/bagru");
      expect(asked[0].headers.range ?? null).toBeNull();
    } finally {
      await context.close();
    }
  });

  test("a failed build is a red card in the tray and on Tables, nothing is saved, and Try now builds it", async ({ browser }) => {
    const { context, page, fake } = await openExplorer(browser, { path: "workshops/bagru", query: "view=tables" });
    try {
      fake.xlsxFailures = 1;
      const downloads: string[] = [];
      page.on("download", (download) => downloads.push(download.suggestedFilename()));
      await page.getByRole("region", { name: "Data tables" }).getByRole("button", { name: "Full report (.xlsx)" }).click();
      await page.getByRole("dialog", { name: "Report (.xlsx)" }).getByRole("button", { name: "Make report" }).click();
      const item = trayItem(page, "Report (.xlsx) · Bagru 2026");
      await expect(item).toHaveAttribute("data-status", "failed");
      await expect(item).toHaveClass(/bg-error-100/);
      await expect(item).toContainText("Nothing was saved.");
      const card = page.getByRole("region", { name: "Data tables" }).getByRole("alert").filter({ hasText: "Nothing was saved." });
      await expect(card).toContainText(/try again automatically in \d+ s/);
      expect(downloads).toEqual([]);
      await card.getByRole("button", { name: "Try now" }).click();
      await expect(item).toHaveAttribute("data-status", "saved");
      await expect.poll(() => downloads.length).toBe(1);
    } finally {
      await context.close();
    }
  });
});

test.describe("@qf:X8 browse by type", () => {
  test("pages through every record and says where the list is cut", async ({ browser }) => {
    const { context, page } = await openExplorer(browser, { path: "workshops" });
    try {
      await page.locator('button[aria-label="Browse by type"]').click();
      await page.getByRole("option", { name: "Artisans" }).click();
      await expect(page.getByText("Showing 1–50 of 120 artisans.")).toBeVisible();
      await page.getByRole("button", { name: "Next", exact: true }).last().click();
      await expect(page.getByText("Showing 51–100 of 120 artisans.")).toBeVisible();
      await expect(page).toHaveURL(/page=2/);
      await page.getByRole("searchbox", { name: "Search all artisans" }).fill("Artisan 119");
      await expect(page.getByRole("region", { name: "Artisans list" })).toContainText("Artisan 119");
      await expect(page).toHaveURL(/find=Artisan/);
    } finally {
      await context.close();
    }
  });
});

test.describe("@qf:X9 transcript language filter", () => {
  test("the language filter offers the languages on file", async ({ browser }) => {
    const { context, page } = await openExplorer(browser, { path: "workshops" });
    try {
      const toggle = page.locator("[data-transcript-data-toggle]");
      test.skip((await toggle.count()) === 0, "this portal has no transcript data panel");
      await toggle.click();
      await page.locator('button[aria-label="Language"]').click();
      await expect(page.getByRole("option", { name: "Hindi · 3" })).toBeVisible();
    } finally {
      await context.close();
    }
  });
});

test.describe("@qf:X6 report options overhaul", () => {
  async function openReportDialog(page: Page) {
    await page.getByTestId("download-folder").getByRole("button", { name: "Report (.xlsx)" }).click();
    const dialog = page.getByRole("dialog", { name: "Report (.xlsx)" });
    await expect(dialog.getByRole("list", { name: "Sheets" })).toContainText("Artisans");
    return dialog;
  }

  test("a live link is made and turned off from the report options", async ({ browser }) => {
    const { context, page, fake } = await openExplorer(browser, { path: "workshops/bagru" });
    try {
      const dialog = await openReportDialog(page);
      await dialog.getByRole("button", { name: "Make link" }).click();
      await expect(dialog.getByRole("textbox", { name: "Live link" })).toHaveValue(/report-share\/token-sh1/);
      expect(fake.calledWith("POST", "/data/report/shares")[0].body).toMatchObject({ path: "workshops/bagru", expiresInDays: 7 });
      await dialog.getByRole("button", { name: "Turn off" }).click();
      await dialog.getByRole("button", { name: "Turn off" }).click();
      await expect.poll(() => fake.calledWith("DELETE", "/data/report/shares/sh1").length).toBe(1);
      await expect(dialog.getByRole("textbox", { name: "Live link" })).toHaveCount(0);
    } finally {
      await context.close();
    }
  });
});

test.describe("search reaches every record", () => {
  test("All pages past the first five, and Show all reaches the last artisan", async ({ browser }) => {
    const { context, page, fake } = await openExplorer(browser);
    fake.searchCorpus = [
      { type: "artisans", label: "Artisans", singular: "Artisan", total: 31 },
      { type: "tools", label: "Tools", singular: "Tool", total: 7 }
    ];
    try {
      await page.getByRole("searchbox", { name: "Search all data" }).fill("artisan");
      const artisans = page.getByTestId("search-group-artisans");
      await expect(artisans.getByText("Artisan 5 of 31", { exact: true })).toBeVisible();
      await expect(artisans.getByText("Artisan 6 of 31", { exact: true })).toHaveCount(0);
      await page.getByTestId("search-more").click();
      await expect(artisans.getByText("Artisan 10 of 31", { exact: true })).toBeVisible();
      await expect(page.getByTestId("search-group-tools").getByText("Tool 7 of 7", { exact: true })).toBeVisible();
      const unpaged = fake.calls.filter((call) => call.path === "/search/unified" && !call.query.get("type") && call.query.get("page") === "2");
      expect(unpaged.length).toBeGreaterThan(0);
      await page.getByTestId("search-all-artisans").click();
      await expect(page.getByText("Artisan 20 of 31", { exact: true })).toBeVisible();
      await page.getByTestId("search-more").click();
      await expect(page.getByText("Artisan 31 of 31", { exact: true })).toBeVisible();
      await expect(page.getByTestId("search-more")).toHaveCount(0);
    } finally {
      await context.close();
    }
  });
});

async function freshExplorer(browser: Browser) {
  const context = await browser.newContext({ viewport: { width: DESKTOP.width, height: DESKTOP.height }, colorScheme: "light", serviceWorkers: "block" });
  const fake = new DataExplorerFake();
  await fake.install(context);
  return { context, fake };
}

test.describe("a typed search is never lost", () => {
  test("typing the moment Data opens, while the folders still load, still runs the search", async ({ browser }) => {
    const { context, fake } = await freshExplorer(browser);
    fake.searchCorpus = [{ type: "artisans", label: "Artisans", singular: "Artisan", total: 31 }];
    const page = await context.newPage();
    let openFolders: () => void = () => undefined;
    const folders = new Promise<void>((resolve) => (openFolders = () => resolve()));
    let openAddress: () => void = () => undefined;
    const address = new Promise<void>((resolve) => (openAddress = () => resolve()));
    let heldAddress = false;
    const isSearchAddress = (url: URL) => url.pathname === "/data" && url.searchParams.get("sq") === "artisan" && url.searchParams.has("_rsc");
    await page.route(
      (url) => url.pathname.endsWith("/api/data/tree") || url.pathname.endsWith("/api/data/stats"),
      async (route) => {
        await folders;
        await route.fallback();
      }
    );
    await page.route(isSearchAddress, async (route) => {
      if (heldAddress) return route.fallback();
      heldAddress = true;
      await address;
      await route.fallback();
    });
    try {
      await page.goto("/data");
      const box = page.getByRole("searchbox", { name: "Search all data" });
      const addressAsked = page.waitForRequest((request) => isSearchAddress(new URL(request.url())), { timeout: 10_000 }).catch(() => null);
      await box.fill("artisan");
      await addressAsked;
      openFolders();
      await expect(page).toHaveURL(/path=workshops/);
      openAddress();
      await expect(page.getByTestId("search-group-artisans")).toBeVisible();
      await expect(box).toHaveValue("artisan");
      await expect(page).toHaveURL(/sq=artisan/);
      await expect(page).toHaveURL(/path=workshops/);
      expect(fake.calls.some((call) => call.path === "/search/unified" && call.query.get("q") === "artisan")).toBe(true);
    } finally {
      openFolders();
      openAddress();
      await context.close();
    }
  });
});
