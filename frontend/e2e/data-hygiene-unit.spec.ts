import { expect, test } from "@playwright/test";

import { defaultPicks, type MergeField } from "@/lib/artisanMerge";

const field = (partial: Partial<MergeField>): MergeField => ({
  key: "name",
  label: "Name",
  keep: "Ramesh Kumar",
  merge: "Ramesh K",
  same: false,
  default: "keep",
  allowBoth: false,
  ...partial
});

test("the merge starts from the server's default for every field that differs", () => {
  const picks = defaultPicks([
    field({}),
    field({ key: "aadhaarNumber", keep: null, merge: "XXXX XXXX 2346", default: "merge" }),
    field({ key: "place", keep: "Bagru", merge: "Bagru", same: true })
  ]);
  expect(picks).toEqual({ name: "keep", aadhaarNumber: "merge" });
});
