import { expect, test } from "@playwright/test";
import type { CoverageCheckResponse } from "@/lib/questionnaireApi";
import { alreadyRecorded } from "@/lib/questionnairePrompts";
import { CONTRACT } from "./questionnaire-contract-fixture";

const names = { a1: "Giriraj Prasad Chhipa", a2: "Meena Pal", a3: "Ravi Kumar" };

test("@qf:B11 the contract's check response renders P2 for a group: summary, rows, first-take line", () => {
  const base = CONTRACT.examples.CoverageCheckResponse as CoverageCheckResponse;
  const check: CoverageCheckResponse = {
    ...base,
    targets: [{ ...base.targets[0], perArtisan: [...base.targets[0].perArtisan, { artisanId: "a2", state: "NOT_RECORDED", viaSection: false, takes: [] }] }]
  };
  const { spec, covered, first } = alreadyRecorded({ check, names, targetLabel: "Section D", code: "D", part2Allowed: false, replaceAllowed: false });
  expect(spec.title).toBe("D is already recorded");
  expect(spec.body).toBe("Section D is recorded for 1 of 2 here.");
  expect(covered[0].line).toBe("Giriraj · 14 min · Nandini · 7 Jul · Group of 3");
  expect(first).toEqual(["Meena hasn't been recorded for D. Their take will be their first."]);
  expect(spec.buttons.map((b) => b.label)).toEqual(["Cancel", "Record again"]);
});
