import { expect, test, type Page, type Route } from "@playwright/test";

import { ListBackNavFake } from "./support/listBackNavFake";
import { ME } from "./support/qv2Fake";

const MIB = 1024 * 1024;
const SIZE = 33 * MIB;
const PART_SIZE = 16 * MIB;
const KEY = "media/u-lead/e2e/loom.mp4";

type Trace = {
  phase: 1 | 2;
  creates: number[];
  signed: { phase: number; parts: number[] }[];
  puts: { phase: number; part: number }[];
  assembled: { partNumber: number; etag: string }[][];
  linked: string[];
  aborts: number;
  held: Route | null;
};

async function answer(route: Route, json: unknown): Promise<void> {
  await route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify(json) });
}

async function routeUploads(page: Page, trace: Trace): Promise<void> {
  await page.route(
    (url) => url.pathname === "/e2e-blank",
    (route) => route.fulfill({ status: 200, contentType: "text/html", body: "<!doctype html><title>blank</title>" })
  );
  await page.route(
    (url) => url.pathname === "/e2e-storage/part",
    async (route) => {
      const part = Number(new URL(route.request().url()).searchParams.get("partNumber"));
      trace.puts.push({ phase: trace.phase, part });
      if (trace.phase === 1 && part === 2) {
        trace.held = route;
        return;
      }
      await route.fulfill({ status: 200, headers: { ETag: `"etag-${part}"` }, body: "" });
    }
  );
  await page.route(
    (url) => url.pathname.startsWith("/api/media/"),
    async (route) => {
      const request = route.request();
      const path = new URL(request.url()).pathname.replace(/^\/api/, "");
      const body = (request.postDataJSON() ?? {}) as { partNumbers?: number[]; parts?: { partNumber: number; etag: string }[] };
      if (path === "/media/multipart/create") {
        trace.creates.push(trace.phase);
        return answer(route, { objectKey: KEY, uploadId: "up-1", bucket: "e2e", partSize: PART_SIZE, partCount: 3, publicUrl: null });
      }
      if (path === "/media/multipart/presign-parts") {
        const parts = body.partNumbers ?? [];
        trace.signed.push({ phase: trace.phase, parts });
        const origin = new URL(page.url()).origin;
        return answer(route, {
          urls: Object.fromEntries(parts.map((n) => [String(n), `${origin}/e2e-storage/part?uploadId=up-1&partNumber=${n}`]))
        });
      }
      if (path === "/media/multipart/complete") {
        trace.assembled.push(body.parts ?? []);
        return answer(route, { objectKey: KEY, bucket: "e2e", publicUrl: null });
      }
      if (path === "/media/multipart/abort") {
        trace.aborts += 1;
        return answer(route, { aborted: true });
      }
      if (path === "/media/complete") {
        trace.linked.push(String((request.postDataJSON() as { objectKey?: string }).objectKey));
        return answer(route, { id: "media-1", objectKey: KEY, originalFilename: "loom.mp4", mediaType: "VIDEO", mimeType: "video/mp4", sizeBytes: SIZE });
      }
      return route.fallback();
    }
  );
}

async function queueCraftWithVideo(page: Page): Promise<void> {
  await page.goto("/e2e-blank");
  await page.evaluate(
    ({ size, owner }) =>
      new Promise<void>((resolve, reject) => {
        const open = indexedDB.open("field-repo-outbox", 1);
        open.onupgradeneeded = () => open.result.createObjectStore("entries", { keyPath: "id", autoIncrement: true });
        open.onerror = () => reject(open.error);
        open.onsuccess = () => {
          const db = open.result;
          const write = db.transaction("entries", "readwrite");
          write.objectStore("entries").add({
            label: "Craft: Loom video",
            createdAt: Date.now(),
            endpoint: "/crafts",
            method: "POST",
            body: "{}",
            media: [
              {
                files: [new File([new Uint8Array(size)], "loom.mp4", { type: "video/mp4", lastModified: 1_766_000_000_000 })],
                linkedRecordType: "craft",
                transcribe: [false],
                spokenLanguages: [null]
              }
            ],
            attempts: 0,
            failure: null,
            created: true,
            createdId: "craft-1",
            ownerUserId: owner,
            clientKey: null,
            idempotencyKey: null
          });
          write.oncomplete = () => {
            db.close();
            resolve();
          };
          write.onerror = () => reject(write.error);
        };
      }),
    { size: SIZE, owner: ME.id }
  );
}

function readOutbox(page: Page): Promise<{ rows: number; parts: number[] }> {
  return page.evaluate(
    () =>
      new Promise<{ rows: number; parts: number[] }>((resolve, reject) => {
        const open = indexedDB.open("field-repo-outbox", 1);
        open.onerror = () => reject(open.error);
        open.onsuccess = () => {
          const db = open.result;
          const read = db.transaction("entries", "readonly").objectStore("entries").getAll();
          read.onerror = () => reject(read.error);
          read.onsuccess = () => {
            db.close();
            const rows = read.result as { media: { uploads?: ({ partsDone: { partNumber: number }[] } | null)[] }[] }[];
            const upload = rows[0]?.media[0]?.uploads?.[0];
            resolve({ rows: rows.length, parts: (upload?.partsDone ?? []).map((part) => part.partNumber) });
          };
        };
      })
  );
}

async function sendWhenAsked(page: Page, started: () => boolean): Promise<boolean> {
  if (started()) return true;
  const sync = page.getByRole("button", { name: "Sync now" });
  if (await sync.isVisible()) await sync.click({ timeout: 2_000 }).catch(() => undefined);
  return started();
}

test("a queued file cut off mid-upload sends only its missing parts when the browser reconnects", async ({ context, page }) => {
  const trace: Trace = { phase: 1, creates: [], signed: [], puts: [], assembled: [], linked: [], aborts: 0, held: null };
  await new ListBackNavFake().install(page);
  await routeUploads(page, trace);
  await queueCraftWithVideo(page);
  await page.goto("/artisans");

  await expect.poll(() => sendWhenAsked(page, () => trace.creates.length > 0), { timeout: 45_000 }).toBe(true);
  await expect.poll(async () => (await readOutbox(page)).parts, { timeout: 45_000 }).toEqual([1, 3]);
  await expect.poll(() => trace.held !== null).toBe(true);

  await context.setOffline(true);
  await trace.held?.abort("internetdisconnected").catch(() => undefined);
  await expect.poll(async () => (await readOutbox(page)).parts).toEqual([1, 3]);
  await page.close();

  trace.phase = 2;
  await context.setOffline(false);
  const reopened = await context.newPage();
  await new ListBackNavFake().install(reopened);
  await routeUploads(reopened, trace);
  await reopened.goto("/artisans");

  await expect
    .poll(async () => (await sendWhenAsked(reopened, () => trace.linked.length > 0)) && (await readOutbox(reopened)).rows === 0, { timeout: 60_000 })
    .toBe(true);

  expect(trace.creates).toEqual([1]);
  expect(trace.signed.filter((call) => call.phase === 2).map((call) => call.parts)).toEqual([[2]]);
  expect(new Set(trace.puts.filter((put) => put.phase === 2).map((put) => put.part))).toEqual(new Set([2]));
  expect(trace.assembled).toEqual([
    [
      { partNumber: 1, etag: "etag-1" },
      { partNumber: 2, etag: "etag-2" },
      { partNumber: 3, etag: "etag-3" }
    ]
  ]);
  expect(trace.linked).toEqual([KEY]);
  expect(trace.aborts).toBe(0);
});
