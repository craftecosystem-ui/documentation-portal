import { expect, test } from "@playwright/test";

import {
  markOnePath,
  MARK_READ_PATH,
  notificationsPath,
  NOTIFICATIONS_HREF,
  safeLink,
  UNREAD_COUNT_PATH
} from "@/lib/inAppNotifications";

test("the four routes are the shared contract", () => {
  expect(notificationsPath()).toBe("/notifications?limit=30");
  expect(notificationsPath({ before: "n9", unreadOnly: true, limit: 10 })).toBe(
    "/notifications?limit=10&before=n9&unreadOnly=true"
  );
  expect(UNREAD_COUNT_PATH).toBe("/notifications/unread-count");
  expect(markOnePath("n 1")).toBe("/notifications/n%201/read");
  expect(MARK_READ_PATH).toBe("/notifications/read");
  expect(NOTIFICATIONS_HREF).toBe("/notifications");
});

test("only an app path is followed", () => {
  expect(safeLink("/tasks")).toBe("/tasks");
  expect(safeLink("https://elsewhere.example")).toBeNull();
  expect(safeLink("//elsewhere.example")).toBeNull();
  expect(safeLink(null)).toBeNull();
});
