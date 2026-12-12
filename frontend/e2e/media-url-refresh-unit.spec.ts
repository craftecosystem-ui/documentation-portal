import { expect, test } from "@playwright/test";

import {
  MEDIA_REFRESH_BUDGET,
  presignedUrlExpired,
  refreshesSpent,
  refreshVerdict,
  resetMediaRefreshLedger,
  resolveFailedMediaUrl,
  type MediaFailure
} from "@/lib/mediaUrlRefresh";

const MEDIA_ID = "cm-pit-loom-photo";
function signed(stamp: string, expiresIn: number): string {
  return (
    "https://bucket.s3.dualstack.ap-south-1.amazonaws.com/media/u1/pit-loom.jpg" +
    "?X-Amz-Algorithm=AWS4-HMAC-SHA256" +
    `&X-Amz-Date=${stamp}` +
    `&X-Amz-Expires=${expiresIn}` +
    "&X-Amz-SignedHeaders=host" +
    "&X-Amz-Signature=8f2c0b2ab1de"
  );
}

const NOON = Date.UTC(2026, 8, 3, 10, 0, 0);

const never = () => false;
const always = () => true;
const unspent = () => 0;
const overspent = () => MEDIA_REFRESH_BUDGET;

test.beforeEach(() => {
  resetMediaRefreshLedger();
});

test("a signature minted a minute ago is alive; one minted an hour ago is not", () => {
  expect(presignedUrlExpired(signed("20260903T095900Z", 900), NOON)).toBe(false);
  expect(presignedUrlExpired(signed("20260903T090000Z", 900), NOON)).toBe(true);
});

const FORBIDDEN: MediaFailure = { kind: "status", status: 403 };

test("a 403 on a row we can name is refreshed", () => {
  expect(
    refreshVerdict({
      mediaId: MEDIA_ID,
      url: signed("20260903T090000Z", 900),
      failure: FORBIDDEN,
      online: true,
      attempted: never,
      spent: unspent
    })
  ).toBe("refresh");
});

test("THE INNER LOOP GUARD: the same media and the same url are refreshed exactly once", () => {
  const url = signed("20260903T090000Z", 900);
  const input = { mediaId: MEDIA_ID, url, failure: FORBIDDEN, online: true, spent: unspent };

  expect(refreshVerdict({ ...input, attempted: never })).toBe("refresh");
  expect(refreshVerdict({ ...input, attempted: always })).toBe("already-tried");
});

test("THE TERMINATOR: a row out of budget is refused however new the url is", () => {
  expect(
    refreshVerdict({
      mediaId: MEDIA_ID,
      url: signed("20260903T101500Z", 900),
      failure: FORBIDDEN,
      online: true,
      attempted: never,
      spent: overspent
    })
  ).toBe("budget-spent");
  expect(
    refreshVerdict({
      mediaId: MEDIA_ID,
      url: signed("20260903T101500Z", 900),
      failure: { kind: "unreadable" },
      online: true,
      attempted: never,
      spent: overspent
    })
  ).toBe("budget-spent");
});

type Call = { url: string; range: string | null };

function stubNetwork(freshUrl: string | null, objectStatus = 403) {
  const calls: Call[] = [];
  const original = globalThis.fetch;
  globalThis.fetch = (async (input: unknown, init?: RequestInit) => {
    const url = String(input);
    const headers = new Headers(init?.headers);
    calls.push({ url, range: headers.get("Range") });
    if (url.includes("/api/media/")) {
      return new Response(JSON.stringify({ id: MEDIA_ID, url: freshUrl }), {
        status: 200,
        headers: { "Content-Type": "application/json" }
      });
    }
    return new Response("", { status: objectStatus });
  }) as typeof globalThis.fetch;
  return { calls, restore: () => { globalThis.fetch = original; } };
}

function stubMintingNetwork() {
  let minted = 0;
  const calls: Call[] = [];
  const original = globalThis.fetch;
  globalThis.fetch = (async (input: unknown, init?: RequestInit) => {
    const url = String(input);
    const headers = new Headers(init?.headers);
    calls.push({ url, range: headers.get("Range") });
    if (url.includes("/api/media/")) {
      minted += 1;
      const fresh = signed(`20260903T10${String(minted).padStart(2, "0")}00Z`, 900);
      return new Response(JSON.stringify({ id: MEDIA_ID, url: fresh }), {
        status: 200,
        headers: { "Content-Type": "application/json" }
      });
    }
    return new Response("", { status: 403 });
  }) as typeof globalThis.fetch;
  return { calls, restore: () => { globalThis.fetch = original; } };
}

test("a 403 becomes exactly one row re-read, and the fresh url is handed back", async () => {
  const stale = signed("20260903T090000Z", 900);
  const fresh = signed("20260903T100000Z", 900);
  const net = stubNetwork(fresh);
  try {
    expect(await resolveFailedMediaUrl({ id: MEDIA_ID, url: stale })).toBe(fresh);

    expect(net.calls[0].url).toBe(stale);
    expect(net.calls[0].range).toBe("bytes=0-0");
    expect(net.calls[1].url).toContain(`/api/media/${MEDIA_ID}`);
    expect(net.calls).toHaveLength(2);
  } finally {
    net.restore();
  }
});

test("A GENUINELY UNRENDERABLE FILE STOPS AT THE BUDGET, however many fresh urls it is handed", async () => {
  const net = stubMintingNetwork();
  try {
    let url: string | null = signed("20260903T090000Z", 900);
    const handed: string[] = [];
    for (let round = 0; round < 10 && url; round += 1) {
      const next: string | null = await resolveFailedMediaUrl({ id: MEDIA_ID, url });
      if (!next) break;
      handed.push(next);
      url = next;
    }

    expect(handed).toHaveLength(MEDIA_REFRESH_BUDGET);
    expect(new Set(handed).size).toBe(handed.length);
    expect(refreshesSpent(MEDIA_ID)).toBe(MEDIA_REFRESH_BUDGET);
    expect(net.calls.filter((call) => call.url.includes("/api/media/"))).toHaveLength(MEDIA_REFRESH_BUDGET);
    const spentUrl = handed[handed.length - 1];
    const before = net.calls.length;
    expect(await resolveFailedMediaUrl({ id: MEDIA_ID, url: spentUrl })).toBeNull();
    expect(net.calls).toHaveLength(before);
  } finally {
    net.restore();
  }
});

test("an expired url fails, is re-signed once, and a second failure of the fresh url ends in the error state", async () => {
  const stale = signed("20260903T090000Z", 900);
  const fresh = signed("20260903T100000Z", 900);
  const net = stubNetwork(fresh);
  try {
    expect(await resolveFailedMediaUrl({ id: MEDIA_ID, url: stale })).toBe(fresh);
    expect(net.calls.filter((call) => call.url.includes("/api/media/"))).toHaveLength(1);
    expect(await resolveFailedMediaUrl({ id: MEDIA_ID, url: fresh })).toBeNull();
    expect(net.calls.filter((call) => call.url.includes("/api/media/"))).toHaveLength(2);
  } finally {
    net.restore();
  }
});
