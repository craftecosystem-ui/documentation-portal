import { expect, test } from "@playwright/test";

import {
  isPresignedUrl,
  presignedExpiryAt,
  presignedUrlExpired,
  presignedUrlExpiresSoon
} from "@/lib/mediaUrlRefresh";
const NOON = Date.UTC(2026, 8, 3, 10, 0, 0);
const CDN_HOST = "d111111abcdef8.cloudfront.net";

function cdnSigned(expiresAtSeconds: number): string {
  return (
    `https://${CDN_HOST}/media/u1/pit-loom.jpg` +
    "?response-content-disposition=inline%3B%20filename%3D%22pit-loom.jpg%22" +
    "&response-content-type=image%2Fjpeg" +
    `&Expires=${expiresAtSeconds}` +
    "&Signature=Q2xvdWRGcm9udA__~abc-def" +
    "&Key-Pair-Id=K2JCJMDEHXQW5F"
  );
}

test("a CloudFront signed url reads as signed and dies at its Expires", () => {
  const url = cdnSigned(NOON / 1000);
  expect(isPresignedUrl(url)).toBe(true);
  expect(presignedExpiryAt(url)).toBe(NOON);
  expect(presignedUrlExpired(url, NOON - 11_000)).toBe(false);
  expect(presignedUrlExpired(url, NOON - 10_000)).toBe(true);
  expect(presignedUrlExpiresSoon(url, NOON - 60_000)).toBe(true);
});
