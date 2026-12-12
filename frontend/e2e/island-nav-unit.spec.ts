import { expect, test } from "@playwright/test";

import { NAV_GROUPS, NAV_ITEMS, isNavItemVisible } from "@/components/DynamicIslandNav";
import { islandSlots, splitIsland, type IslandEntry, type IslandSlot } from "@/lib/islandNav";
import type { User, UserRole } from "@/lib/types";

const entry = (label: string, badge = 0): IslandEntry<string> => ({ label, href: `/${label}`, icon: "star", badge });

const user = (role: UserRole): User => ({ id: `u-${role}`, email: `${role}@example.org`, name: role, role }) as User;

function slotsFor(role: UserRole, adminMode: boolean): IslandSlot<string>[] {
  const items = NAV_ITEMS.filter((item) => isNavItemVisible(item, user(role), adminMode));
  const rootEntries = items.filter((item) => item.group === null).map((item) => entry(item.label));
  const groupEntries = NAV_GROUPS.map((label) => ({
    label,
    entries: items.filter((item) => item.group === label).map((item) => entry(item.label))
  }));
  return islandSlots(rootEntries, groupEntries);
}

test("a volunteer has five slots and no More", () => {
  const split = splitIsland(slotsFor("CROWDSOURCE_VOLUNTEER", false));
  expect(split.hasMore).toBe(false);
  expect(split.shown.map((slot) => slot.label)).toEqual(["Dashboard", "Walkthrough", "Record", "Browse", "Account"]);
});

test("an admin with admin view off keeps only the Admin entries that are not admin chrome", () => {
  const split = splitIsland(slotsFor("ADMIN", false));
  const admin = [...split.shown, ...split.overflow].find((slot) => slot.label === "Admin");
  const labels = admin && admin.kind === "group" ? admin.group.entries.map((e) => e.label) : [];
  expect(labels).not.toContain("Settings hub");
  expect(labels).not.toContain("Manage users");
});
