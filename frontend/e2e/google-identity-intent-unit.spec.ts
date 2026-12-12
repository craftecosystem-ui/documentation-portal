import { expect, test } from "@playwright/test";

import { GOOGLE_IDLE_TIMEOUT_MS, afterIntentOrIdle, resetGoogleIntentForTests } from "@/lib/googleIdentity";

type Handler = () => void;

const realWindow = (globalThis as Record<string, unknown>).window;

function fakeWindow(options: { activated?: boolean; idleCallback?: boolean } = {}) {
  const listeners = new Map<string, Set<Handler>>();
  const idle: { run: Handler; timeout?: number; cancelled: boolean }[] = [];
  const timers: { run: Handler; ms: number; cleared: boolean }[] = [];
  const win: Record<string, unknown> = {
    navigator: { userActivation: { hasBeenActive: options.activated === true } },
    addEventListener: (name: string, run: Handler) => {
      if (!listeners.has(name)) listeners.set(name, new Set());
      listeners.get(name)!.add(run);
    },
    removeEventListener: (name: string, run: Handler) => listeners.get(name)?.delete(run),
    setTimeout: (run: Handler, ms: number) => timers.push({ run, ms, cleared: false }),
    clearTimeout: (id: number) => {
      timers[id - 1].cleared = true;
    }
  };
  if (options.idleCallback !== false) {
    win.requestIdleCallback = (run: Handler, opts?: { timeout?: number }) => idle.push({ run, timeout: opts?.timeout, cancelled: false });
    win.cancelIdleCallback = (id: number) => {
      idle[id - 1].cancelled = true;
    };
  }
  (globalThis as Record<string, unknown>).window = win;
  const listening = () => [...listeners.values()].reduce((sum, set) => sum + set.size, 0);
  const fire = (name: string) => [...(listeners.get(name) ?? [])].forEach((run) => run());
  return { idle, timers, listening, fire };
}

async function settled(promise: Promise<void>): Promise<"loaded" | "waiting"> {
  return Promise.race([
    promise.then(() => "loaded" as const),
    new Promise<"waiting">((resolve) => setImmediate(() => resolve("waiting")))
  ]);
}

test.beforeEach(() => {
  resetGoogleIntentForTests();
});

test.afterEach(() => {
  resetGoogleIntentForTests();
  (globalThis as Record<string, unknown>).window = realWindow;
});

test("the first pointer move loads Google's script and drops the idle wait", async () => {
  const page = fakeWindow();
  const ready = afterIntentOrIdle();
  expect(await settled(ready)).toBe("waiting");
  page.fire("pointermove");
  expect(await settled(ready)).toBe("loaded");
  expect(page.listening()).toBe(0);
  expect(page.idle[0].cancelled).toBe(true);
});

test("a tap or key made before the page hydrated counts as the first interaction", async () => {
  const page = fakeWindow({ activated: true });
  expect(await settled(afterIntentOrIdle())).toBe("loaded");
  expect(page.listening()).toBe(0);
  expect(page.idle).toHaveLength(0);
});

test("with no interaction since hydration, the script loads once the page is idle", async () => {
  const page = fakeWindow();
  const ready = afterIntentOrIdle();
  expect(page.idle).toHaveLength(1);
  expect(page.idle[0].timeout).toBe(GOOGLE_IDLE_TIMEOUT_MS);
  expect(GOOGLE_IDLE_TIMEOUT_MS).toBeLessThanOrEqual(2_000);
  expect(await settled(ready)).toBe("waiting");
  page.idle[0].run();
  expect(await settled(ready)).toBe("loaded");
  expect(page.listening()).toBe(0);
});

test("without requestIdleCallback a timer of the same length stands in, and an interaction clears it", async () => {
  const quiet = fakeWindow({ idleCallback: false });
  const ready = afterIntentOrIdle();
  expect(quiet.timers).toHaveLength(1);
  expect(quiet.timers[0].ms).toBe(GOOGLE_IDLE_TIMEOUT_MS);
  quiet.timers[0].run();
  expect(await settled(ready)).toBe("loaded");

  resetGoogleIntentForTests();
  const busy = fakeWindow({ idleCallback: false });
  const again = afterIntentOrIdle();
  busy.fire("keydown");
  expect(await settled(again)).toBe("loaded");
  expect(busy.timers[0].cleared).toBe(true);
});
