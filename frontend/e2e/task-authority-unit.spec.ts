import { expect, test } from "@playwright/test";

import { overrideTargets } from "@/components/tasks/TaskPrimitives";

test.describe("which moves the board offers, and which it refuses", () => {
  test("a cancelled task offers nothing — withdrawal is not this board's to undo", () => {
    expect(overrideTargets("CANCELLED")).toEqual([]);
  });
});
