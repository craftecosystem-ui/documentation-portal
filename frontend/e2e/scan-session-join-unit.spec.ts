import { expect, test } from "@playwright/test";

import { SCAN_COPY, SCAN_HREF, dispatchScan } from "@/lib/scanDispatch";
import { runScanAction, scanServices } from "@/lib/scanServices";

type Sent = { url: string; method: string; body: string };

function stubApi(reply: (sent: Sent) => Response): { sent: Sent[]; restore: () => void } {
  const original = globalThis.fetch;
  const sent: Sent[] = [];
  globalThis.fetch = (async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const call = { url: String(input), method: (init.method ?? "GET").toUpperCase(), body: init.body ? String(init.body) : "" };
    sent.push(call);
    return reply(call);
  }) as typeof globalThis.fetch;
  return { sent, restore: () => (globalThis.fetch = original) };
}

test("@qf:B4 a typed session code joins through POST /sessions/join and opens the session", async () => {
  const outcome = await dispatchScan("ab3-k9z", scanServices());
  expect(outcome.kind).toBe("JOIN_SESSION");
  expect(outcome.title).toBe(SCAN_COPY.session);
  expect(outcome.action?.label).toBe(SCAN_COPY.joinSession);

  const api = stubApi(
    () => new Response(JSON.stringify({ id: "cmsessionscan0001" }), { status: 200, headers: { "content-type": "application/json" } })
  );
  try {
    const next = await runScanAction(outcome.action!);
    expect(api.sent).toHaveLength(1);
    expect(api.sent[0].method).toBe("POST");
    expect(api.sent[0].url).toMatch(/\/sessions\/join$/);
    expect(JSON.parse(api.sent[0].body)).toEqual({ joinCode: "AB3K9Z" });
    expect(next).toEqual({ navigate: SCAN_HREF.session("cmsessionscan0001") });
  } finally {
    api.restore();
  }
});

test("a scanned session QR joins by its clientKey and never creates the session", async () => {
  const qr = { v: 1 as const, clientKey: "ck-lead-phone-1", questionnaireId: "q1", workshopId: "w1", sessionDate: "2026-10-20", participants: ["a1"] };
  const api = stubApi(
    () => new Response(JSON.stringify({ id: "cmsessionscan0002" }), { status: 200, headers: { "content-type": "application/json" } })
  );
  try {
    const next = await runScanAction({ type: "joinSession", label: SCAN_COPY.joinSession, joinCode: null, qr });
    expect(api.sent).toHaveLength(1);
    expect(api.sent[0].method).toBe("POST");
    expect(api.sent[0].url).toMatch(/\/sessions\/join-by-key$/);
    expect(JSON.parse(api.sent[0].body)).toEqual({ clientKey: "ck-lead-phone-1" });
    expect(next).toEqual({ navigate: SCAN_HREF.session("cmsessionscan0002") });
  } finally {
    api.restore();
  }
  const notYet = "This session hasn't synced yet. Try again once the lead's phone is online.";
  const refused = stubApi(
    () =>
      new Response(JSON.stringify({ detail: { code: "SESSION_UNKNOWN", message: notYet } }), {
        status: 404,
        headers: { "content-type": "application/json" }
      })
  );
  try {
    const next = await runScanAction({ type: "joinSession", label: SCAN_COPY.joinSession, joinCode: null, qr });
    expect(refused.sent.every((call) => !/\/sessions$/.test(call.url))).toBe(true);
    expect(next).toEqual({ outcome: { kind: "REFUSED", title: notYet } });
  } finally {
    refused.restore();
  }
});
