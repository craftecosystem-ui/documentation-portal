import { expect, test } from "@playwright/test";
import {
  artisanSetKey,
  workshopArtisanParams
} from "@/components/questionnaires/interviewArtisans";

test.describe("the artisan request", () => {
  test("carries the chosen workshop as the PLURAL scope", () => {
    expect(workshopArtisanParams("w-3", 1)).toEqual({ workshopIds: "w-3", page: 1, pageSize: 100 });
  });

  test("does not send the singular workshopId beside it", () => {
    expect(Object.keys(workshopArtisanParams("w-3", 1))).not.toContain("workshopId");
  });

  test("asks for everybody when no workshop is chosen", () => {
    expect(workshopArtisanParams("", 1)).toEqual({ workshopIds: undefined, page: 1, pageSize: 100 });
  });
});

test.describe("artisanSetKey", () => {
  test("two tick orders are one interview", () => {
    expect(artisanSetKey(["a-ramesh", "a-sita"])).toBe(artisanSetKey(["a-sita", "a-ramesh"]));
  });

  test("blanks and duplicates never make a different set", () => {
    expect(artisanSetKey(["a-ramesh", "", "a-ramesh"])).toBe("a-ramesh");
    expect(artisanSetKey([])).toBe("");
  });
});
