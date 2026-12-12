import { expect, test } from "@playwright/test";

import { alsoApprovesLine, approvedReceipt, bulkReceipt, fileRefusalLabel, type ReviewReason } from "@/lib/review";

const MISSING: ReviewReason = { code: "MISSING_DETAILS", label: "Missing details", fixable: true, needsNote: false };
const DUPLICATE: ReviewReason = { code: "DUPLICATE", label: "Duplicate of another record", fixable: false, needsNote: false };

test.describe("the count that goes with an approval", () => {
  test("says how many files, and nothing when there are none", () => {
    expect(alsoApprovesLine(4)).toBe("Also approves 4 files.");
    expect(alsoApprovesLine(1)).toBe("Also approves 1 file.");
    expect(alsoApprovesLine(0)).toBeNull();
    expect(alsoApprovesLine(undefined)).toBeNull();
  });

  test("the receipt names the files only when some went with it", () => {
    expect(approvedReceipt(3)).toBe("Approved, with 3 files.");
    expect(approvedReceipt(0)).toBe("Approved.");
    expect(approvedReceipt(undefined)).toBe("Approved.");
    expect(bulkReceipt(3, 0, 4)).toBe("3 records approved, with 4 files.");
    expect(bulkReceipt(2, 1, 1)).toBe("2 approved with 1 file, 1 failed (still ticked).");
    expect(bulkReceipt(3, 0)).toBe("3 records approved.");
  });
});

test.describe("one file's Reject", () => {
  test("is labelled for a file, and a fixable reason sends it back instead", () => {
    expect(fileRefusalLabel(DUPLICATE)).toBe("Reject file");
    expect(fileRefusalLabel(null)).toBe("Reject file");
    expect(fileRefusalLabel(MISSING)).toBe("Send for revision");
  });
});
