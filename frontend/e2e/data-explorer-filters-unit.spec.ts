import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { activeCount, cleared, FACET_ORDER, FILTER_PARAMS, filterQuery, readFilters, RECORD_TYPE_VALUES, TRANSCRIPT_VALUES, urlFilterQuery, withValues, writeFilters } from "@/lib/dataExplorer/filters";

const CONTRACT = JSON.parse(readFileSync(join(__dirname, "..", "..", "shared", "data-explorer-contract.json"), "utf8"));

test("@qf:X13 the filter params, facet order and portal values are the contract's", () => {
  const section = CONTRACT.filters;
  expect([...FACET_ORDER]).toEqual(section.facetOrder);
  for (const { param, facet, label } of FILTER_PARAMS) {
    expect(section.params[param].facet).toBe(facet);
    expect(section.params[param].label).toBe(label);
  }
  expect(section.params.portals.values).toEqual(["this", "other"]);
  expect(section.params.recordTypes.values).toEqual([...RECORD_TYPE_VALUES]);
  expect(section.params.hasTranscript.values).toEqual([...TRANSCRIPT_VALUES]);
  expect(Object.keys(section.params).filter((param) => !["dateFrom", "dateTo", "portals"].includes(param))).toEqual(FILTER_PARAMS.map((entry) => entry.param));
  expect(section.params.portals.default).toEqual(["this"]);
  expect(CONTRACT.routes.some((route: { path: string }) => route.path === "/data/filters")).toBe(true);
  expect(CONTRACT.routes.some((route: { path: string }) => route.path === "/data/peer")).toBe(true);
});

test("@qf:X13 filters read CSV or repeated params and write CSV, leaving the rest of the URL alone", () => {
  const filters = readFilters(new URLSearchParams("path=a&craftIds=c1,c2&craftIds=c3&mediaTypes=VIDEO&dateFrom=2026-11-01&dateTo=bad&portals=this,other,elsewhere"));
  expect(filters.values.craftIds).toEqual(["c1", "c2", "c3"]);
  expect(filters.values.mediaTypes).toEqual(["VIDEO"]);
  expect(filters.dateFrom).toBe("2026-11-01");
  expect(filters.dateTo).toBe("");
  expect(filters.portals).toEqual(["this", "other"]);
  expect(filterQuery(filters)).toEqual({ craftIds: "c1,c2,c3", mediaTypes: "VIDEO", dateFrom: "2026-11-01" });
  expect(urlFilterQuery(filters).portals).toBe("this,other");
  const written = writeFilters(withValues(filters, "craftIds", []), new URLSearchParams("path=a&view=tables&craftIds=old"));
  expect(written.get("path")).toBe("a");
  expect(written.get("view")).toBe("tables");
  expect(written.get("craftIds")).toBeNull();
  expect(written.get("mediaTypes")).toBe("VIDEO");
  expect(activeCount(filters)).toBe(3);
  expect(activeCount(cleared())).toBe(0);
  expect(writeFilters(cleared(), new URLSearchParams("portals=other&path=a")).toString()).toBe("path=a");
});
