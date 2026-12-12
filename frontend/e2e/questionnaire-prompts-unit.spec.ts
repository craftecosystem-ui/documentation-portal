import { expect, test } from "@playwright/test";

import { alreadyRecorded, DISMISSED, prompts, type PromptSpec } from "@/lib/questionnairePrompts";

const ALL: [string, PromptSpec][] = [
  ["P1", prompts.p1({ researcher: "Nandini", artisans: "Giriraj and Meena", time: "10:12" })],
  ["P3", prompts.p3({ target: "Section D", elapsed: "12:40", code: "F3" })],
  ["P5", prompts.p5({ name: "Giriraj", date: "7 Jul", case: "OTHER" })],
  ["P7", prompts.p7({ position: 1, target: "Section D" })],
  ["P7r", prompts.p7r({ position: 2, target: "Section D" })],
  ["P8", prompts.p8({ name: "Giriraj", code: "D3", researcher: "Nandini", date: "7 Jul" })],
  ["P9", prompts.p9({ researcher: "Nandini", name: "Giriraj", code: "D3", time: "11:04" })],
  ["P10", prompts.p10({ name: "Ravi", count: 3 })],
  ["P11", prompts.p11({ count: 12 })],
  ["P12", prompts.p12()],
  ["P13", prompts.p13({ minutes: 12, target: "Section D" })],
  ["P14", prompts.p14()],
  ["LEAVE", prompts.leave({ count: 2 })],
  ["FINISH", prompts.finish({ sections: 6, artisans: 3, pending: 2 })]
];

test("every prompt names a safe dismissal; P13 keeps the take and Finish does nothing (audit H16)", () => {
  const byId = Object.fromEntries(ALL);
  expect(byId.P13.dismiss).toBe("keep");
  expect(byId.FINISH.dismiss).toBeNull();
  expect(byId.P1.dismiss, "neither starts nor joins").toBeNull();
  expect(byId.P9.dismiss, "both answers wait").toBeNull();
  expect(byId.P3.dismiss).toBe("keep");
  expect(byId.P8.dismiss).toBe("keep");
  expect(byId.LEAVE.dismiss).toBe("stay");
  for (const [id, spec] of ALL) {
    expect(spec, `${id} declares its dismissal`).toHaveProperty("dismiss");
    if (spec.dismiss === null) continue;
    const button = spec.buttons.find((b) => b.id === spec.dismiss);
    expect(button, `${id} dismisses to one of its own buttons`).toBeTruthy();
    expect(button?.tone, `${id} never dismisses to a destructive button`).not.toBe("danger");
    expect(["discard", "remove", "finish", "replace", "leave", "stop", "mine", "theirs", "join", "new"], `${id} dismisses to a choice that loses nothing`).not.toContain(spec.dismiss);
  }
  const p2 = alreadyRecorded({
    check: { asOf: "", identical: null, targets: [], suggestedReason: null },
    names: {},
    targetLabel: "Section D",
    code: "D",
    part2Allowed: false,
    replaceAllowed: false
  }).spec;
  expect(p2.dismiss).toBe("cancel");
  expect(DISMISSED).toBe("dismissed");
});
