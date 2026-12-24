import { expect, test } from "@playwright/test";

import { CLIENT_KEY_ENDPOINTS, endpointTakesClientKey, saveOrQueue } from "@/lib/offline";

function captureRequests(): { bodies: unknown[]; restore: () => void } {
  const bodies: unknown[] = [];
  const original = globalThis.fetch;
  globalThis.fetch = (async (_input: unknown, init?: { body?: unknown }) => {
    bodies.push(typeof init?.body === "string" ? JSON.parse(init.body) : init?.body);
    return new Response(JSON.stringify({ id: "srv-1" }), {
      status: 200,
      headers: { "content-type": "application/json" }
    });
  }) as unknown as typeof globalThis.fetch;
  return { bodies, restore: () => { globalThis.fetch = original; } };
}

async function sentBody(endpoint: string, method: "POST" | "PATCH", body: unknown): Promise<Record<string, unknown>> {
  const { bodies, restore } = captureRequests();
  try {
    const outcome = await saveOrQueue<{ id: string }>({ label: "test", endpoint, method, body });
    expect(outcome.queued, "this browser is online in a test — the online path is the one under test").toBe(false);
  } finally {
    restore();
  }
  expect(bodies.length, `${method} ${endpoint} must have made exactly one request`).toBe(1);
  return bodies[0] as Record<string, unknown>;
}

test("four create endpoints take a key, and /artisans deliberately does not", () => {
  expect([...CLIENT_KEY_ENDPOINTS].sort()).toEqual(["/processes", "/products", "/tools", "/workshops"]);
  for (const endpoint of CLIENT_KEY_ENDPOINTS) expect(endpointTakesClientKey(endpoint)).toBe(true);

  for (const endpoint of ["/artisans", "/media"]) {
    expect(endpointTakesClientKey(endpoint), `${endpoint} has no key column`).toBe(false);
  }
});

test("every keyed create endpoint is keyed, and each save gets its own key", async () => {
  const keys: string[] = [];
  for (const endpoint of CLIENT_KEY_ENDPOINTS) {
    const body = await sentBody(endpoint, "POST", { title: "x" });
    expect(typeof body.clientKey, `${endpoint} POST must be keyed`).toBe("string");
    keys.push(body.clientKey as string);
  }
  expect(new Set(keys).size, "one key per save — a shared key answers the second create from the first row").toBe(
    keys.length
  );
});

test("a PATCH is never keyed, because extra_forbidden is a 422 the outbox retries for ever", async () => {
  const body = await sentBody("/tools/tool-1", "PATCH", { toolkitName: "Anvil" });
  expect("clientKey" in body, "no key on an update, not even a null one").toBe(false);
});

test("an endpoint with no key column is never keyed either", async () => {
  for (const [endpoint, why] of [
    ["/artisans", "no clientKey column — guarded by the Aadhaar unique index instead"],
    ["/crafts", "no clientKey column"],
    ["/workshops/unmapped/map", "a POST that sits UNDER a keyed path and is not a create"]
  ] as const) {
    const body = await sentBody(endpoint, "POST", { name: "x" });
    expect("clientKey" in body, `${endpoint}: ${why}`).toBe(false);
  }
});

test("a caller that supplies its own key is never overruled", async () => {
  expect((await sentBody("/tools", "POST", { clientKey: "mine-1" })).clientKey).toBe("mine-1");
  expect((await sentBody("/tools", "POST", { clientKey: null })).clientKey).toBeNull();
});
