import { expect, test } from "@playwright/test";

import type { Recording } from "@/lib/questionnaireApi";
import { transcriptView } from "@/lib/questionnaireView";
import { CONTRACT } from "./questionnaire-contract-fixture";

const rec = CONTRACT.examples.Recording as Recording;

test("no answer on record is consent: the take is not held and offers nothing", () => {
  const view = transcriptView({ ...rec, consent: { verdict: "ALLOW", source: null } }, true);
  expect(view.offerConsent).toBe(false);
  expect(view.label).not.toMatch(/consent/i);
});
