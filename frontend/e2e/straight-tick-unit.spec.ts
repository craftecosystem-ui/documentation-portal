import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative } from "node:path";

import { expect, test } from "@playwright/test";

import { cellMark } from "@/components/questionnaire/CoverageGrid";

const ROOT = join(__dirname, "..");
const TREES = ["components", "app", "lib"];
const CURVED = new Set(["CheckCircle", "CircleCheckBig", "SquareCheckBig", "CheckCircleIcon", "CircleCheckBigIcon", "SquareCheckBigIcon", "LucideCheckCircle", "LucideCircleCheckBig"]);

function files(dir: string): string[] {
  const out: string[] = [];
  for (const name of readdirSync(join(ROOT, dir))) {
    const rel = join(dir, name);
    if (statSync(join(ROOT, rel)).isDirectory()) out.push(...files(rel));
    else if (/\.(tsx?|json)$/.test(name)) out.push(rel);
  }
  return out;
}

const SOURCES = TREES.flatMap(files).map((rel) => ({ rel: relative(ROOT, join(ROOT, rel)).split("\\").join("/"), source: readFileSync(join(ROOT, rel), "utf8") }));

function lucideNames(source: string): string[] {
  return [...source.matchAll(/import\s*\{([^}]*)\}\s*from\s*["']lucide-react["']/g)].flatMap((match) =>
    match[1]
      .split(",")
      .map((name) => name.replace(/^\s*type\s+/, "").trim().split(/\s+as\s+/)[0])
      .filter(Boolean)
  );
}

test("no screen imports a curved tick icon", () => {
  const offenders = SOURCES.flatMap(({ rel, source }) => lucideNames(source).filter((name) => CURVED.has(name)).map((name) => `${rel}: ${name}`));
  expect(offenders, "draw ticks with the straight lucide Check").toEqual([]);
});

test("a completed coverage cell is the straight tick, not a glyph", () => {
  const mark = cellMark({ state: "COMPLETED", count: 0, partial: null } as Parameters<typeof cellMark>[0]);
  expect(mark.tick).toBe(true);
  expect(mark.mark).toBe("");
});
