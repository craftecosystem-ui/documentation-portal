import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

test("the coverage view never reaches a mapping library or a tile server", () => {
  const dir = join(__dirname, "../components/map/coverage");
  const files = [
    ...readdirSync(dir).map((name) => join(dir, name)),
    join(__dirname, "../components/map/shapeGeometry.ts")
  ];
  for (const file of files) {
    const source = readFileSync(file, "utf8");
    expect(source, file).not.toMatch(/maplibre|maptiler|googleapis|tile\.openstreetmap|mapbox/i);
    expect(source, file).not.toMatch(/<select/);
  }
});
