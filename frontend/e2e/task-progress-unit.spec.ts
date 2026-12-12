import { expect, test } from "@playwright/test";

import { overrideTargets } from "@/components/tasks/TaskPrimitives";

test.describe("the review decision — approving is not the same act as overriding", () => {
  test("SUBMITTED is never a destination — an admin does not hand work in for somebody", () => {
    const everyOffer = (["OPEN", "IN_PROGRESS", "SUBMITTED", "DONE", "CANCELLED"] as const).flatMap(overrideTargets);
    expect(everyOffer).not.toContain("SUBMITTED");
    expect(everyOffer).not.toContain("CANCELLED");
  });
});
