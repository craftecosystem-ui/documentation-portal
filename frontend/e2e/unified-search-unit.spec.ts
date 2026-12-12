import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { ApiError } from "@/lib/api";
import {
  fetchUnified,
  UNIFIED_TYPES,
  unifiedQueryString,
  type UnifiedGroup,
  type UnifiedItem,
  type UnifiedResponse
} from "@/lib/unifiedSearch";

function item(over: Partial<UnifiedItem>): UnifiedItem {
  return { portal: "fieldRepository", local: true, type: "artisans", id: "a", title: "A", href: "/artisans/a", score: 0.01, ...over };
}

function group(type: UnifiedGroup["type"], items: UnifiedItem[]): UnifiedGroup {
  return { type, label: type, total: items.length, localTotal: items.length, remoteTotal: 0, items };
}

test("the vocabulary is the server's, in its order", () => {
  const server = readFileSync(join(__dirname, "..", "..", "backend", "app", "services", "cross_portal.py"), "utf8");
  const block = server.slice(server.indexOf("SEARCH_TYPES: tuple[str, ...] = ("), server.indexOf("CROSS_PORTAL_SEARCH_ROLES"));
  const names = [...block.matchAll(/"([a-zA-Z]+)"/g)].map((m) => m[1]);
  expect(names).toEqual([...UNIFIED_TYPES]);
});

test("a 404 falls back to the legacy search; other failures are thrown", async () => {
  const off = await fetchUnified({ q: "indigo" }, () => Promise.reject(new ApiError(404, "Not Found", null)));
  expect(off).toEqual({ kind: "legacy" });
  await expect(fetchUnified({ q: "indigo" }, () => Promise.reject(new ApiError(500, "boom", null)))).rejects.toThrow("boom");
  const paths: string[] = [];
  const answer: UnifiedResponse = {
    query: "indigo",
    mode: "text",
    groups: [group("media", [item({ type: "media" })]), group("artisans", [item({})])],
    remote: { portal: "designer", label: "Designer portal", status: "ok" },
    typesRefused: []
  };
  const on = await fetchUnified({ q: " indigo ", types: ["artisans", "media"], place: "Bagru" }, (path) => {
    paths.push(path);
    return Promise.resolve(answer);
  });
  expect(on.kind).toBe("unified");
  if (on.kind === "unified") expect(on.data.groups.map((g) => g.type)).toEqual(["artisans", "media"]);
  expect(paths[0]).toBe("/search/unified?q=indigo&types=artisans%2Cmedia&limit=5&place=Bagru");
});

test("one group pages with type and page; local scope is sent, all is the default", () => {
  expect(unifiedQueryString({ q: "x y", type: "products", page: 2, limit: 20 })).toBe("?q=x+y&limit=20&type=products&page=2");
  expect(unifiedQueryString({ q: "ab", scope: "local" })).toContain("scope=local");
  expect(unifiedQueryString({ q: "ab", scope: "all" })).not.toContain("scope");
});
