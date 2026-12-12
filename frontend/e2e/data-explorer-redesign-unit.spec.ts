import { expect, test } from "@playwright/test";

import { unifiedHits } from "@/components/dataExplorer/paletteSearch";
import { addressSearch, askAddress, searchOf, settleAddress } from "@/lib/dataExplorer/address";
import { extraOn, reportOptionParams, withExtra } from "@/lib/dataExplorer/api";
import { DEFAULT_REPORT_OPTIONS, withReportDefaults } from "@/lib/dataExplorer/contract";
import { mergeNavigation } from "@/lib/dataExplorer/explorerView";
import { fetchDownload, NotAFile } from "@/lib/dataExplorer/fetchDownload";
import { DEFAULT_URL_STATE } from "@/lib/dataExplorer/urlState";

test.describe("@qf:X13 xlsx is fetched, checked and never saved as an error", () => {
  const realFetch = globalThis.fetch;
  test.afterEach(() => {
    globalThis.fetch = realFetch;
  });

  test("a 200 that is not a workbook is refused", async () => {
    globalThis.fetch = async () => new Response("<html>oops</html>", { status: 200, headers: { "content-type": "text/html" } });
    await expect(fetchDownload("/api/data/report?format=xlsx", { expect: "xlsx", fallbackName: "r.xlsx" })).rejects.toBeInstanceOf(NotAFile);
  });

  test("a report never asks for a byte range, a file resumes from where it stopped", async () => {
    const asked: (string | null)[] = [];
    globalThis.fetch = async (_url, init) => {
      asked.push(new Headers(init?.headers).get("range"));
      return new Response(new Uint8Array([0x50, 0x4b, 0x03, 0x04]), { status: 200, headers: { "content-type": "application/octet-stream" } });
    };
    const resume = { chunks: [new Uint8Array([1, 2])], bytes: 2, total: 6, etag: null };
    await fetchDownload("/r", { expect: "xlsx", fallbackName: "r.xlsx", resume });
    await fetchDownload("/f", { expect: "any", fallbackName: "f.bin", resume });
    expect(asked).toEqual([null, "bytes=2-"]);
  });
});

test.describe("@qf:X14 the redesigned folder view", () => {
  test("a second navigation builds on the first before the URL commits", () => {
    const first = mergeNavigation(DEFAULT_URL_STATE, { view: "tables", q: "indigo" });
    const second = mergeNavigation(first, { browse: "tool", browseQ: "vat" });
    expect(second).toMatchObject({ view: "tables", q: "indigo", browse: "tool", browseQ: "vat" });
  });
});

test.describe("@qf:X15 tables, report options and saved views", () => {
  test("report options become query parameters, defaults send nothing", () => {
    expect(reportOptionParams(DEFAULT_REPORT_OPTIONS, "", "")).toEqual({ sheets: undefined, answers: undefined, rows: undefined, q: undefined, links: undefined, thumbnails: undefined, locale: undefined, extras: undefined, name: undefined });
    expect(
      reportOptionParams({ ...DEFAULT_REPORT_OPTIONS, sheets: ["Tools", "Media"], answers: "english", rows: "filtered", links: false, thumbnails: true, locale: "hi", extras: { quotes: true, glossary: false, charts: true } }, " indigo ", "Bagru.xlsx")
    ).toEqual({
      sheets: "Tools,Media",
      answers: "english",
      rows: "filtered",
      q: "indigo",
      links: 0,
      thumbnails: 1,
      locale: "hi",
      extras: "charts,quotes",
      name: "Bagru.xlsx"
    });
    expect(withReportDefaults({ sheets: ["Tools"], answers: "both", rows: "all", links: true } as never)).toEqual({ ...DEFAULT_REPORT_OPTIONS, sheets: ["Tools"] });
    expect(withReportDefaults({ locale: "fr" } as never).locale).toBe("en");
    expect(reportOptionParams({ ...DEFAULT_REPORT_OPTIONS, rows: "filtered" }, "", "").rows).toBeUndefined();
  });

  test("the default report ticks every sheet and every extra, and an untick is sent", () => {
    const offered = [{ key: "charts" }, { key: "everything" }, { key: "quotes" }];
    expect(DEFAULT_REPORT_OPTIONS.sheets).toBeNull();
    expect(offered.every((item) => extraOn(DEFAULT_REPORT_OPTIONS, item.key))).toBe(true);
    expect(reportOptionParams(DEFAULT_REPORT_OPTIONS, "", "").extras).toBeUndefined();
    expect(reportOptionParams({ ...DEFAULT_REPORT_OPTIONS, extras: { quotes: true } }, "", "").extras).toBeUndefined();
    const noQuotes = withExtra(DEFAULT_REPORT_OPTIONS, offered, "quotes", false);
    expect(noQuotes.extras).toEqual({ charts: true, everything: true, quotes: false });
    expect(reportOptionParams(noQuotes, "", "").extras).toBe("charts,everything");
    const none = offered.reduce((options, item) => withExtra(options, offered, item.key, false), DEFAULT_REPORT_OPTIONS);
    expect(reportOptionParams(none, "", "").extras).toBe("none");
    expect(reportOptionParams(withExtra(none, offered, "charts", true), "", "").extras).toBe("charts");
    expect(withReportDefaults(null).extras).toEqual({});
  });
});

test.describe("@qf:X16 the command palette's search", () => {
  test("unified groups become hits, the other portal's are left out", () => {
    const hits = unifiedHits({ groups: [{ type: "artisans", items: [{ id: "a1", title: "Kamla", subtitle: "Bagru", local: true }, { id: "r1", title: "Remote", local: false }] }, { type: "clusters", items: [{ id: "c", title: "x" }] }] });
    expect(hits).toEqual([{ id: "a1", title: "Kamla", subtitle: "Artisan · Bagru", type: "artisans", path: null }]);
  });
});

test("an address write builds on the one still in flight, so the search never drops the folder the explorer asked for", () => {
  expect(searchOf("/data?path=workshops&sq=artisan#top")).toBe("path=workshops&sq=artisan");
  expect(searchOf("/data")).toBe("");
  const asked = { search: "path=workshops", from: "" };
  expect(settleAddress(asked, "")).toEqual({ pending: asked, search: "path=workshops" });
  expect(settleAddress(asked, "path=workshops"), "once the address lands it is read as it is").toEqual({ pending: null, search: "path=workshops" });
  expect(settleAddress(asked, "sq=kamla"), "Back or another writer moved it: the old request is forgotten").toEqual({ pending: null, search: "sq=kamla" });
  expect(settleAddress(null, "view=tables")).toEqual({ pending: null, search: "view=tables" });
  expect(addressSearch("?path=crafts"), "with no window it reads the caller's own parameters").toBe("path=crafts");
  expect(askAddress("/data?path=crafts")).toBe("/data?path=crafts");
});
