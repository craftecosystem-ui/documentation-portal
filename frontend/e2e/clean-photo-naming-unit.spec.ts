import { expect, test } from "@playwright/test";

import { cleanedCopyFile } from "@/lib/cleanPhotoName";

test("the cleaned file is a JPEG carrying that name", () => {
  const file = cleanedCopyFile(new Blob([new Uint8Array([0xff, 0xd8])]), {
    linkedRecordType: "tool",
    recordedAt: "2026-07-01T18:24:00+05:30"
  });
  expect(file.type).toBe("image/jpeg");
  expect(file.name).toBe("FieldRepository_Tool_2026-07-01_1824_Cleaned-Photo.jpg");
});
