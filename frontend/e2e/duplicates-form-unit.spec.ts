import { expect, test } from "@playwright/test";

import { ApiError } from "@/lib/api";
import {
  acknowledgedIds,
  holdFromPayload,
  possibleDuplicateHold,
  type DuplicateCandidate
} from "@/lib/duplicates";

function candidate(id: string, score: number, extra: Partial<DuplicateCandidate["artisan"]> = {}): DuplicateCandidate {
  return {
    artisan: { id, name: `Artisan ${id}`, place: "Bhuj", craft: "Ajrakh", birthYear: 1971, ...extra },
    score,
    band: score >= 0.9 ? "VERY_LIKELY" : score >= 0.75 ? "LIKELY" : "POSSIBLE",
    reasons: [{ code: "NAME", label: "Names 92% alike" }]
  };
}

test("acknowledged ids are unique, capped at twenty, and an empty list rather than nothing", () => {
  expect(acknowledgedIds([])).toEqual([]);
  expect(acknowledgedIds(["a", "a", "b", ""])).toEqual(["a", "b"]);
  expect(acknowledgedIds(Array.from({ length: 30 }, (_, i) => `id${i}`))).toHaveLength(20);
});

test("the 409 hold is told apart from the identity clash and from other errors", () => {
  const hold = {
    detail: {
      code: "artisan_possible_duplicate",
      message: "This may be Giriraj Prasaad (Bhuj), already recorded.",
      candidates: [candidate("a", 0.86)],
      existingArtisan: { id: "a", name: "Giriraj Prasaad" }
    }
  };
  expect(holdFromPayload(hold)?.candidates[0].artisan.id).toBe("a");
  expect(possibleDuplicateHold(new ApiError(409, "x", hold))?.code).toBe("artisan_possible_duplicate");
  expect(possibleDuplicateHold(new ApiError(409, "x", { detail: { code: "artisan_identity_conflict" } }))).toBeNull();
  expect(possibleDuplicateHold(new ApiError(422, "x", hold))).toBeNull();
});
