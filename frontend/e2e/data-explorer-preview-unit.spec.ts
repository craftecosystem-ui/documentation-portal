import { expect, test } from "@playwright/test";

import { transcriptPillCount } from "@/lib/dataExplorer/preview";

test.describe("transcripts tab", () => {
  test("a transcript count still loading is pending, never zero, and a partial list says so", () => {
    const counts = { all: 500, ready: 0, working: 0, failed: 0 };
    expect(transcriptPillCount("all", counts, { rows: false, statuses: false, more: false })).toBeNull();
    expect(transcriptPillCount("ready", counts, { rows: false, statuses: false, more: false })).toBeNull();
    expect(transcriptPillCount("all", counts, { rows: true, statuses: false, more: true })).toBe("500+");
    expect(transcriptPillCount("failed", counts, { rows: true, statuses: false, more: true })).toBeNull();
    expect(transcriptPillCount("failed", counts, { rows: true, statuses: true, more: true })).toBe("0");
    expect(transcriptPillCount("all", { all: 2544, ready: 2544, working: 0, failed: 0 }, { rows: true, statuses: true, more: false })).toBe("2,544");
  });
});
