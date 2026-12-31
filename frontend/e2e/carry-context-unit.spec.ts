import { expect, test } from "@playwright/test";

import { carriedStillThere, carryMayFill, exceptCarried, type CarryContext } from "@/lib/carryContext";

const asha = { artisanId: "asha", artisanName: "Asha", craftId: "embroidery", craftName: "Embroidery" } as CarryContext;

test("what is carried over never fills a form somebody already filled", () => {
  expect(carryMayFill("||", "||")).toBe(true);
  expect(carryMayFill("||", "|bina|")).toBe(false);
});

test("the line Continuing with goes when what it names is no longer in the form", () => {
  const before = carriedStillThere(asha, ["embroidery", "Embroidery", "asha", "Asha", "Bhuj"]).length;
  expect(before).toBe(2);
  expect(carriedStillThere(asha, ["embroidery", "Embroidery", "bina", "Bina", "Patan"]).length).toBeLessThan(before);
  expect(carriedStillThere(asha, ["", "", "asha", "Asha", "Bhuj"]).length).toBeLessThan(before);
  expect(carriedStillThere(asha, ["embroidery", "Embroidery", "asha", "Asha", "another place"]).length).toBe(before);
  expect(carriedStillThere(null, ["asha"])).toEqual([]);
});

test("Change empties what was carried over, never what somebody chose since", () => {
  expect(exceptCarried("Bhuj", "Bhuj")).toBe("");
  expect(exceptCarried("Patan", "Bhuj")).toBe("Patan");
  expect(exceptCarried("Patan", null)).toBe("Patan");
});
