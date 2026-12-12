import { expect, test } from "@playwright/test";

import {
  DIGEST_PATH,
  digestHref,
  digestPath,
  digestTiles,
  visibleLines,
  type WeeklyDigest
} from "@/lib/weeklyDigest";

const DIGEST: WeeklyDigest = {
  id: "dg1",
  weekStart: "2026-10-19",
  generatedAt: "2026-10-19T02:30:00+00:00",
  sections: [
    {
      key: "waiting",
      label: "Waiting for you",
      total: 4,
      lines: [
        { key: "records", label: "Records to review", count: 4, link: "/review" },
        { key: "tasks", label: "Tasks to check", count: 0, link: "/settings/tasks" }
      ],
      items: []
    },
    { key: "overdue", label: "Overdue", total: 0, lines: [], items: [] },
    {
      key: "new",
      label: "New this week",
      total: 11,
      lines: [{ key: "artisans", label: "Artisans", count: 11, link: "https://elsewhere.example" }],
      items: []
    }
  ],
  coverage: { label: "Districts documented", value: 41, of: null, percent: null }
};

test("the three routes are the shared contract", () => {
  expect(DIGEST_PATH).toBe("/notifications/digest");
  expect(digestPath("c 1")).toBe("/notifications/digests/c%201");
  expect(digestHref("dg1")).toBe("/digest/dg1");
});

test("the page draws four tiles and leaves out rows that count nothing", () => {
  expect(digestTiles(DIGEST)).toEqual([
    { key: "waiting", label: "Waiting for you", figure: "4" },
    { key: "overdue", label: "Overdue", figure: "0" },
    { key: "new", label: "New this week", figure: "11" },
    { key: "coverage", label: "Districts documented", figure: "41" }
  ]);
  expect(digestTiles({ ...DIGEST, coverage: { label: "Reports in", value: 41, of: 58, percent: 71 } })[3].figure).toBe("71%");
  expect(visibleLines(DIGEST.sections[0]).map((line) => line.key)).toEqual(["records"]);
  expect(visibleLines(DIGEST.sections[2])[0].link).toBeNull();
});
