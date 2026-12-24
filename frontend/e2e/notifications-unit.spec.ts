import { expect, test } from "@playwright/test";

import {
  safeLink
} from "@/lib/inAppNotifications";

test("only an app path is followed", () => {
  expect(safeLink("/tasks")).toBe("/tasks");
  expect(safeLink("https://elsewhere.example")).toBeNull();
  expect(safeLink("//elsewhere.example")).toBeNull();
  expect(safeLink(null)).toBeNull();
});
