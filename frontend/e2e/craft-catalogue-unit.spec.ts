import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import {
  CRAFT_NO_MATCH,
  findCraftByText,
  foldCraftText,
  normaliseCatalogue,
  searchCraftCatalogue,
  type CraftCatalogue
} from "@/lib/craftCatalogue";

const FIXTURE = join(__dirname, "fixtures", "craft-catalogue.json");
const catalogue = normaliseCatalogue(JSON.parse(readFileSync(FIXTURE, "utf8"))) as CraftCatalogue;

test("search folds case, accents, hyphens and '&', and ranks the name first", () => {
  expect(foldCraftText("  Kútch–AJRAKH & Co ")).toBe("kutch ajrakh and co");
  const byName = searchCraftCatalogue(catalogue, "Tharu Embroidery");
  expect(byName[0].name).toBe("Tharu Embroidery");
  const byState = searchCraftCatalogue(catalogue, "gujarat");
  expect(byState.length).toBeGreaterThan(0);
  expect(searchCraftCatalogue(catalogue, "ajrakh gujarat").some((craft) => craft.name === "Kutch Ajrakh")).toBe(true);
  expect(searchCraftCatalogue(catalogue, "zzzz-not-a-craft")).toHaveLength(0);
  expect(CRAFT_NO_MATCH("zzzz")).toBe("No craft matches “zzzz”.");
});

test("free text resolves to a craft only when exactly one matches", () => {
  expect(findCraftByText(catalogue, "kutch ajrakh")?.slug).toBe("Kutch-Ajrakh");
  expect(findCraftByText(catalogue, "Kutch-Ajrakh")?.name).toBe("Kutch Ajrakh");
  expect(findCraftByText(catalogue, "")).toBeNull();
  expect(findCraftByText(catalogue, "Portrait, Jammu, Jammu & Kashmir")).toBeNull();
});

test("a body missing its arrays is refused, never half-read", () => {
  expect(normaliseCatalogue(null)).toBeNull();
  expect(normaliseCatalogue({ version: "x", categories: [] })).toBeNull();
  const thin = normaliseCatalogue({ version: "v", categories: [], crafts: [{ id: "a", slug: "A", name: "A" }] });
  expect(thin?.crafts[0].aliases).toEqual([]);
  expect(thin?.crafts[0].stateOfPractice).toEqual([]);
});
