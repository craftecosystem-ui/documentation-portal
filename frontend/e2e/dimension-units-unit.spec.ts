import { expect, test } from "@playwright/test";

import {
  cmTextFromInches,
  inchesTextFromCm,
  parseDimension,
  propagate
} from "@/components/forms/dimensionUnits";

const TABLE: Array<[string, string, string]> = [
  ["1", "2.54", "0.39"],
  ["12.34", "31.34", "4.86"],
  ["1.005", "2.55", "0.4"]
];

test.describe("the inch is 25.4 mm, and both directions say so", () => {
  for (const [input, cm, inches] of TABLE) {
    test(`${input} in → ${cm} cm`, () => {
      expect(cmTextFromInches(input)).toBe(cm);
    });
    test(`${input} cm → ${inches} in`, () => {
      expect(inchesTextFromCm(input)).toBe(inches);
    });
  }
});

test.describe("what is not a number", () => {
  for (const bad of ["-1", "1e3", "1,5"]) {
    test(`${JSON.stringify(bad)} is not a dimension`, () => {
      expect(parseDimension(bad)).toBeNull();
      expect(cmTextFromInches(bad)).toBeNull();
      expect(inchesTextFromCm(bad)).toBeNull();
    });
  }

  test("a value the column cannot hold writes nothing rather than a truncated number", () => {
    expect(cmTextFromInches("99999999.99")).toBeNull();
    expect(cmTextFromInches("39370078.74")).toBeNull();
    expect(cmTextFromInches("39370078")).toBe("99999998.12");
    expect(inchesTextFromCm("99999999.99")).toBe("39370078.74");
  });
});

test.describe("propagate: the three rules a keystroke obeys", () => {
  function spy() {
    const writes: string[] = [];
    return { writes, set: (value: string) => writes.push(value) };
  }

  test("an empty box CLEARS its partner — the one non-number that means something", () => {
    const partner = spy();
    propagate("", cmTextFromInches, partner.set);
    expect(partner.writes).toEqual([""]);
    const blank = spy();
    propagate("   ", cmTextFromInches, blank.set);
    expect(blank.writes).toEqual([""]);
  });

  test("anything else that is not a number writes NOTHING at all", () => {
    for (const bad of ["-", "abc", "1.2.3", "1e3", "99999999999"]) {
      const partner = spy();
      propagate(bad, cmTextFromInches, partner.set);
      expect(partner.writes, `${bad} must not reach the partner`).toEqual([]);
    }
  });

  test("a number writes the converted text, once", () => {
    const partner = spy();
    propagate("1.25", cmTextFromInches, partner.set);
    expect(partner.writes).toEqual(["3.18"]);
  });
});
