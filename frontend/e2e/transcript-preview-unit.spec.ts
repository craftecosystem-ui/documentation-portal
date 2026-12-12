import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { previewMarkdown, previewOf, type PreviewTurn } from "../lib/transcript/preview";

const CONTRACT = JSON.parse(readFileSync(join(__dirname, "..", "..", "shared", "transcript-contract.json"), "utf8"));

type PreviewCase = { name: string; markdown?: string; turns?: { speakerKey: string | null; speaker: string | null; text: string }[]; expected: unknown };

test.describe("transcript preview", () => {
  for (const vector of CONTRACT.fixtures.preview.cases as PreviewCase[]) {
    test(`fixtures.preview: ${vector.name}`, () => {
      const got = vector.markdown !== undefined ? previewMarkdown(vector.markdown) : previewOf((vector.turns ?? []) as PreviewTurn[]);
      expect(got).toEqual(vector.expected);
    });
  }
});
