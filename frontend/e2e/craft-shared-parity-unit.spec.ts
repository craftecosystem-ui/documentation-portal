import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

const REPO = join(__dirname, "..", "..");
const SIBLING = [process.env.DESIGNER_PORTAL_DIR, join(REPO, "..", "designer-portal")].find(
  (dir): dir is string => Boolean(dir) && existsSync(join(dir as string, "frontend", "lib"))
);

const read = (root: string, rel: string) => readFileSync(join(root, rel), "utf8").replace(/\r\n/g, "\n");
const ANDROID: Array<[string, string]> = [
  ["android/app/src/main/java/com/fieldrepository/app/ui/CraftPicker.kt", "android/app/src/main/java/com/designprototype/workshop/ui/CraftPicker.kt"],
  [
    "android/app/src/main/java/com/fieldrepository/app/data/CraftCatalogueCache.kt",
    "android/app/src/main/java/com/designprototype/workshop/data/CraftCatalogueCache.kt"
  ]
];

for (const [here, there] of ANDROID) {
  test(`${here.split("/").pop()} is the same in both apps apart from the package`, () => {
    test.skip(!SIBLING || !existsSync(join(SIBLING, there)), "sibling checkout not beside this one");
    const normalise = (text: string) => text.replace(/com\.designprototype\.workshop/g, "com.fieldrepository.app");
    expect(normalise(read(REPO, here))).toBe(normalise(read(SIBLING as string, there)));
  });
}
