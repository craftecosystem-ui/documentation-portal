import { expect, test } from "@playwright/test";

import { consentDescription, SHARED_FIELDS_FALLBACK } from "@/components/forms/SharingConsentToggle";

test("the consent names everything a lookup sends, from the server's list", () => {
  for (const item of ["phone number", "address", "place", "craft", "date of birth", "Pehchan card"]) {
    expect(SHARED_FIELDS_FALLBACK).toContain(item);
  }
  expect(consentDescription("name and phone number")).toContain("look up their name and phone number.");
});
