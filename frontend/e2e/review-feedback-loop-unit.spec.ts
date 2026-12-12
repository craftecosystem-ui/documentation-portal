import { expect, test } from "@playwright/test";

import {
  decisionBody,
  queueFiltersFrom,
  queueQuery,
  refusalButtonLabel,
  refusalOutcome,
  reviewQueueHref,
  reviseReasons,
  type ReviewReason
} from "@/lib/review";

const MISSING: ReviewReason = { code: "MISSING_DETAILS", label: "Missing details", fixable: true, needsNote: false };
const DUPLICATE: ReviewReason = { code: "DUPLICATE", label: "Duplicate of another record", fixable: false, needsNote: false };
const OTHER: ReviewReason = { code: "OTHER", label: "Other", fixable: false, needsNote: true };

test.describe("a reason picked from the short list", () => {
  test("a fixable reason sends the record back instead of rejecting it", () => {
    expect(refusalOutcome(MISSING)).toBe("NEEDS_REVISION");
    expect(refusalButtonLabel(MISSING)).toBe("Send for revision");
    expect(refusalOutcome(DUPLICATE)).toBe("REJECTED");
    expect(refusalButtonLabel(DUPLICATE)).toBe("Reject record");
    expect(refusalOutcome(null)).toBe("REJECTED");
  });

  test("Send for revision offers only the fixable reasons, and a reason travels only when picked", () => {
    expect(reviseReasons([MISSING, DUPLICATE, OTHER])).toEqual([MISSING]);
    expect(decisionBody("  Add the village. ", MISSING)).toEqual({ notes: "Add the village.", reason: "MISSING_DETAILS" });
    expect(decisionBody("", null)).toEqual({ notes: null });
  });
});

test.describe("the queue's filters", () => {
  test("Tasks' link seeds them and the query carries them", () => {
    const filters = queueFiltersFrom(new URLSearchParams("createdById=u1&workshopId=w1&recordType=product&order=newest"));
    expect(filters).toEqual({ createdById: "u1", workshopId: "w1", recordType: "product", order: "newest" });
    expect(queueQuery(2, 20, filters)).toBe("?page=2&pageSize=20&workshopId=w1&createdById=u1&recordType=product&order=newest");
    expect(queueQuery(1, 20, {})).toBe("?page=1&pageSize=20");
    expect(queueFiltersFrom(new URLSearchParams("order=sideways")).order).toBeUndefined();
    expect(reviewQueueHref({ createdById: "u1", workshopId: "w1" })).toBe("/review?createdById=u1&workshopId=w1");
    const task = queueFiltersFrom(new URLSearchParams("createdById=u1&recordType=product&artisanId=a1,a2"));
    expect(task.artisanId).toBe("a1,a2");
    expect(queueQuery(1, 20, task)).toBe("?page=1&pageSize=20&createdById=u1&recordType=product&artisanId=a1%2Ca2");
  });
});
