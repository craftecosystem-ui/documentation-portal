import { expect, test } from "@playwright/test";

import { safeInternalHref } from "@/lib/dataExplorer/goLinks";
import { canAccessRoute, routeGuardFor } from "@/lib/permissions";
import type { User } from "@/lib/types";

const plain = { id: "u1", email: "a@b.c", name: "Asha", role: "FIELD_CONTRIBUTOR", canDownloadDataset: false } as unknown as User;
const data = { id: "u2", email: "d@b.c", name: "Dev", role: "FIELD_CONTRIBUTOR", canDownloadDataset: true } as unknown as User;

test("report links open for anyone signed in, the Data page stays gated", () => {
  for (const path of ["/data/go/media/m1/download", "/data/go/open/artisan/a1", "/data/go/transcript/m1/docx"]) {
    expect(canAccessRoute(plain, path), path).toBe(true);
    expect(canAccessRoute(data, path), path).toBe(true);
    expect(canAccessRoute(null, path), path).toBe(false);
    expect(routeGuardFor(path)?.path).toBe("/data/go");
  }
  expect(canAccessRoute(plain, "/data")).toBe(false);
  expect(canAccessRoute(data, "/data")).toBe(true);
  expect(canAccessRoute(plain, "/data/report-schedules/s1")).toBe(false);
});

test("a go page only follows links inside the portal", () => {
  expect(safeInternalHref("/artisans/a1")).toBe("/artisans/a1");
  expect(safeInternalHref("//evil.example")).toBeNull();
  expect(safeInternalHref("https://evil.example")).toBeNull();
  expect(safeInternalHref(null)).toBeNull();
});
