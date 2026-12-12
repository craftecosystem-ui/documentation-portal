import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { CARD_ALPHABET, cardShortCode, parseArtisanCard } from "@/lib/artisanCard";
import { maskedLast4, qrImageSrc, sheetRequestBody } from "@/lib/artisanCardApi";

type Vectors = {
  alphabet: string;
  shortCodes: { issuer: string; code: string; check: string; shortCode: string }[];
  parse: { input: string; expect?: Record<string, unknown>; error?: string }[];
  tags: { cases: { payload: string; issuer: string; code: string; keyVersion: number; tag: string }[] };
};

const root = join(__dirname, "..", "..");
const vectors = JSON.parse(readFileSync(join(root, "shared", "artisan-card-vectors.json"), "utf8")) as Vectors;

test("the alphabet and short codes match the shared vectors", () => {
  expect(CARD_ALPHABET).toBe(vectors.alphabet);
  for (const item of vectors.shortCodes) expect(cardShortCode(item.issuer, item.code)).toBe(item.shortCode);
});

test("every parse vector reads the same here as on the server", () => {
  for (const item of vectors.parse) {
    const parsed = parseArtisanCard(item.input);
    if (item.error) expect(parsed, item.input).toEqual({ ok: false, reason: item.error });
    else expect(parsed, item.input).toEqual({ ok: true, card: item.expect });
  }
});

test("a full QR payload parses to its code and tag, and carries nothing else", () => {
  for (const item of vectors.tags.cases) {
    const parsed = parseArtisanCard(item.payload);
    expect(parsed).toEqual({
      ok: true,
      card: { issuer: item.issuer, code: item.code, keyVersion: item.keyVersion, tag: item.tag, typed: false }
    });
    expect(item.payload).not.toMatch(/\d{12}/);
  }
});

test("the face masks Aadhaar to the last four, and the QR is shown as an image", () => {
  expect(maskedLast4("9012")).toBe("XXXX XXXX 9012");
  expect(maskedLast4(null)).toBeNull();
  expect(maskedLast4("123456789012")).toBeNull();
  expect(qrImageSrc('<svg xmlns="http://www.w3.org/2000/svg"/>')).toBe(
    "data:image/svg+xml;charset=utf-8,%3Csvg%20xmlns%3D%22http%3A%2F%2Fwww.w3.org%2F2000%2Fsvg%22%2F%3E"
  );
});

test("a sheet names exactly one source, the workshop on this portal", () => {
  expect(sheetRequestBody({ workshopId: "w1" }, "id1", true)).toEqual({
    artisanIds: null,
    workshopId: "w1",
    size: "id1",
    photo: true,
    source: "WEB"
  });
  expect(sheetRequestBody({ artisanIds: ["a1", "a2"] }, "a6", false)).toMatchObject({ artisanIds: ["a1", "a2"], workshopId: null });
});
