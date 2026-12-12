import { expect, test } from "@playwright/test";

import { ApiError } from "@/lib/api";
import { uploadNeverLanded } from "@/lib/media";

test("a completion that finds no file in storage asks the client to upload again", () => {
  expect(uploadNeverLanded(new ApiError(409, "The file didn't reach storage. Upload it again.", { detail: "The file didn't reach storage. Upload it again." }))).toBe(true);
});
