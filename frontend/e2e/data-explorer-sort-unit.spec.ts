import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import {
  DEFAULT_DIR,
  LIST_DEFAULT,
  SORT_DIRECTIONS,
  SORT_KEYS,
  SORT_LABEL,
  sortParam,
  type SortList
} from "@/lib/dataExplorer/sorting";

const SHARED = join(__dirname, "..", "..", "shared");

type Contract = {
  sorting: {
    keys: string[];
    labels: Record<string, string>;
    directions: Record<string, Record<string, string>>;
    defaultDir: Record<string, string>;
    routes: Record<string, { allowed: string[]; default: string }>;
  };
};

function contract(): Contract {
  return JSON.parse(readFileSync(join(SHARED, "data-explorer-contract.json"), "utf8")) as Contract;
}

test.describe("@qf:X1 sort choices", () => {
  test("the labels, direction words and defaults are the contract's", () => {
    const sorting = contract().sorting;
    expect([...SORT_KEYS]).toEqual(sorting.keys);
    expect(SORT_LABEL).toEqual(sorting.labels);
    expect(SORT_DIRECTIONS).toEqual(sorting.directions);
    expect(DEFAULT_DIR).toEqual(sorting.defaultDir);
    for (const [list, route] of Object.entries(sorting.routes)) {
      const fallback = LIST_DEFAULT[list as SortList];
      expect(`${fallback.key}:${fallback.dir}`).toBe(route.default);
      expect(route.allowed).toContain(fallback.key);
    }
  });

  test("the default is never sent and each list has its own default", () => {
    expect(sortParam({ key: "name", dir: "asc" }, "tree")).toBeUndefined();
    expect(sortParam({ key: "name", dir: "desc" }, "tree")).toBe("name:desc");
    expect(sortParam({ key: "folder", dir: "asc" }, "transcripts-list")).toBeUndefined();
    expect(sortParam({ key: "added", dir: "desc" }, "browse")).toBeUndefined();
    expect(sortParam({ key: "name", dir: "asc" }, "browse")).toBe("name:asc");
    expect(sortParam(null, "search-unified")).toBeUndefined();
  });
});
