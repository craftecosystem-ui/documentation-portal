import { expect, test } from "@playwright/test";

import { ApiError, apiErrorMessage, apiFieldErrors, describeApiBody } from "@/lib/api";

const NEW_SHAPE = {
  detail: [
    {
      type: "string_too_short",
      loc: ["body", "craftName"],
      field: "craftName",
      label: "Craft name",
      msg: "Craft name can't be empty."
    },
    {
      type: "missing",
      loc: ["body", "toolkitName"],
      field: "toolkitName",
      label: "Tool name",
      msg: "Tool name is required."
    }
  ],
  message: "Craft name can't be empty.",
  code: "validation_failed"
};

const OLD_SHAPE = {
  detail: [
    { type: "string_too_short", loc: ["body", "craftName"], msg: "String should have at least 1 character", input: "" },
    { type: "string_too_short", loc: ["body", "artisanName"], msg: "String should have at least 1 character", input: "" },
    { type: "value_error", loc: ["body", "replacementCost"], msg: "Value error, must be positive", input: -2 }
  ]
};

test("the top-level message wins on the new validation envelope", () => {
  expect(describeApiBody(NEW_SHAPE, "unused")).toBe("Craft name can't be empty.");
  expect(apiErrorMessage(new ApiError(422, "ignored", NEW_SHAPE), "unused")).toBe("Craft name can't be empty.");
});

test("a sentence or a coded object in detail passes through", () => {
  expect(describeApiBody({ detail: "This craft already exists." }, "unused")).toBe("This craft already exists.");
  expect(describeApiBody({ detail: { code: "duplicate", message: "That name is taken." } }, "unused")).toBe("That name is taken.");
});

test("field errors map to the field each entry names, in both shapes", () => {
  expect(apiFieldErrors(new ApiError(422, "x", NEW_SHAPE))).toEqual({
    craftName: "Craft name can't be empty.",
    toolkitName: "Tool name is required."
  });
  expect(apiFieldErrors(new ApiError(422, "x", OLD_SHAPE))).toEqual({
    craftName: "Craft name can't be empty.",
    artisanName: "Artisan name can't be empty.",
    replacementCost: "Replacement cost: must be positive"
  });
  expect(apiFieldErrors(new ApiError(409, "x", { detail: "Taken." }))).toEqual({});
  expect(apiFieldErrors(new Error("x"))).toEqual({});
});
