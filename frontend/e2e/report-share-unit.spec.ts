import { expect, test } from "@playwright/test";

import { filtersOf } from "@/lib/dataExplorer/reportShare";

test("filters keep only real values", () => {
  expect(filtersOf({ status: "APPROVED", empty: "", none: null, page: 2 })).toEqual({ status: "APPROVED", page: "2" });
  expect(filtersOf(undefined)).toEqual({});
});
