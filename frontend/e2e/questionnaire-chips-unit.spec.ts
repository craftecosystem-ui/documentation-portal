import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { type RecordingChips } from "@/lib/questionnaire/chips";
import { activeCount, filtersAsParams, filtersFromQuery, filtersToQuery, FILTER_KEYS, MULTI_KEYS, type Filters } from "@/lib/questionnaire/filters";

type Vectors = {
  maxTargets: number;
  maxPeople: number;
  filterKeys: string[];
  multiKeys: string[];
  cases: { name: string; chips: RecordingChips; expect: unknown[] }[];
  applyCases: { name: string; before: Filters; chip: { key: string; value: string }; after: Filters }[];
  queryCases: { filters: Filters; query: string }[];
};

const vectors = JSON.parse(readFileSync(join(__dirname, "..", "..", "shared", "questionnaire-chips.json"), "utf-8")) as Vectors;

test("@qf:E3 @qf:E6 the filters travel as one canonical query, and read back from it", () => {
  expect([...FILTER_KEYS]).toEqual(vectors.filterKeys);
  expect([...MULTI_KEYS]).toEqual(vectors.multiKeys);
  for (const c of vectors.queryCases) {
    expect(filtersToQuery(c.filters), JSON.stringify(c.filters)).toBe(c.query);
    expect(filtersFromQuery(c.query)).toEqual(c.filters);
  }
  expect(filtersFromQuery("artisanId=a1&artisanId=a2,a1&page=3")).toEqual({ artisanId: ["a1", "a2"] });
  expect(filtersAsParams({ artisanId: ["a1", "a2"], q: "loom" })).toEqual({ q: "loom", artisanId: "a1,a2" });
  expect(activeCount({ q: "loom", artisanId: ["a1", "a2"], dateFrom: "2026-10-01" })).toBe(3);
});
