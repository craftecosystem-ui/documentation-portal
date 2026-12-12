import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

const read = (...parts: string[]) => readFileSync(join(__dirname, "..", ...parts), "utf8");

test("the pending-access count is read from the shared badge call", () => {
  const hook = read("components/hooks/usePendingAccessCount.ts");
  expect(hook).toContain("useBadges(permitted)?.pendingAccess?.pending");
  expect(hook).toContain("refreshBadges({ fresh: true })");
  expect(hook).not.toContain("setInterval");
  expect(hook).not.toContain("accessRosterPendingCount");
});

test("the island, the admin hub and the roster keep the hook's shape", () => {
  for (const file of ["components/DynamicIslandNav.tsx", "app/(protected)/admin/page.tsx", "app/(protected)/admin/access-roster/page.tsx"]) {
    expect(read(file), file).toContain("usePendingAccessCount()");
  }
});
