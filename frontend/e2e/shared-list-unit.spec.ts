import { expect, test } from "@playwright/test";

import { apiFetch } from "@/lib/api";
import type { PageResult, Workshop } from "@/lib/types";
import { createWorkshopListLoader, loadWorkshopList } from "@/lib/workshopList";

function page<T>(items: T[]): PageResult<T> {
  return { items, total: items.length, page: 1, pageSize: 100, pages: 1 } as PageResult<T>;
}

test("user B never receives user A's cached or in-flight workshop list", async () => {
  const lists: Record<string, Workshop[]> = { a: [{ id: "wa" } as Workshop], b: [{ id: "wb" } as Workshop] };
  let reader = "a";
  let calls = 0;
  const loader = createWorkshopListLoader(async () => {
    calls += 1;
    const who = reader;
    await new Promise((resolve) => setTimeout(resolve, 5));
    return page(lists[who]);
  }, () => 0);

  expect((await loader.load("a")).items).toEqual(lists.a);
  reader = "b";
  expect((await loader.load("b")).items).toEqual(lists.b);
  expect(calls).toBe(2);

  loader.invalidate();
  reader = "a";
  const forA = loader.load("a");
  reader = "b";
  const forB = loader.load("b");
  expect((await forB).items).toEqual(lists.b);
  expect((await forA).items).toEqual(lists.a);
  expect((await loader.load("b")).items).toEqual(lists.b);
  expect(calls).toBe(4);

  await loader.load(null);
  await loader.load(null);
  expect(calls).toBe(6);
  expect((await loader.load("b")).items).toEqual(lists.b);
  expect(calls).toBe(6);
});

test("any successful write through the API client forgets the shared workshop list", async () => {
  const original = globalThis.fetch;
  let listReads = 0;
  globalThis.fetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    if (method === "GET" && url.startsWith("/api/workshops")) {
      listReads += 1;
      return new Response(JSON.stringify(page([])), { status: 200, headers: { "content-type": "application/json" } });
    }
    if (url.includes("/fails")) {
      return new Response(JSON.stringify({ detail: "no" }), { status: 500, headers: { "content-type": "application/json" } });
    }
    if (method === "DELETE") return new Response(null, { status: 204 });
    return new Response(JSON.stringify({ ok: true }), { status: 200, headers: { "content-type": "application/json" } });
  }) as typeof fetch;
  try {
    await loadWorkshopList("reader");
    await loadWorkshopList("reader");
    expect(listReads).toBe(1);

    await apiFetch("/review/workshop/w1", { method: "PATCH", body: JSON.stringify({ title: "x" }) });
    await loadWorkshopList("reader");
    expect(listReads).toBe(2);

    await apiFetch("/workshops/w1", { method: "DELETE" });
    await loadWorkshopList("reader");
    expect(listReads).toBe(3);

    await apiFetch("/artisans");
    await expect(apiFetch("/fails", { method: "POST" })).rejects.toThrow();
    await loadWorkshopList("reader");
    expect(listReads).toBe(3);
  } finally {
    globalThis.fetch = original;
  }
});
