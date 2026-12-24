import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";

import { NO_BADGES, adoptBadgeOwner, badgesSnapshot, refreshBadges } from "@/lib/badges";

import { installSessionCookie } from "./support/fakeSessionCookie";

const FRONTEND = join(__dirname, "..");
const CONTRACT = join(FRONTEND, "..", "shared", "badges-contract.json");
const realFetch = globalThis.fetch;
const realWindow = (globalThis as Record<string, unknown>).window;
const realDocument = (globalThis as Record<string, unknown>).document;

const ANSWER = {
  unreadNotifications: 4,
  openTasks: 2,
  pendingAccess: { pending: 3 },
  awaitingApproval: null,
  awaitingInspection: null,
  awaitingSanction: null,
  preferences: { theme: "dark", reducedMotion: false, largerText: false, highContrast: false }
};

let owners = 0;

function freshOwner(): string {
  owners += 1;
  const id = `user-${owners}`;
  adoptBadgeOwner(id);
  return id;
}

function serve(answer: (url: string) => { status: number; body?: unknown }) {
  const asked: string[] = [];
  (globalThis as Record<string, unknown>).fetch = async (input: RequestInfo | URL) => {
    const url = String(input);
    asked.push(url);
    const reply = answer(url);
    return new Response(reply.body === undefined ? "" : JSON.stringify(reply.body), {
      status: reply.status,
      headers: { "content-type": "application/json" }
    });
  };
  return asked;
}

test.beforeEach(() => {
  installSessionCookie("a-perfectly-good-token");
  (globalThis as Record<string, unknown>).window = {
    location: { pathname: "/dashboard", search: "", protocol: "http:", assign: () => undefined, replace: () => undefined },
    addEventListener: () => undefined,
    removeEventListener: () => undefined
  };
  (globalThis as Record<string, unknown>).document = { visibilityState: "visible", cookie: "" };
});

test.afterEach(() => {
  adoptBadgeOwner(null);
  globalThis.fetch = realFetch;
  (globalThis as Record<string, unknown>).window = realWindow;
  (globalThis as Record<string, unknown>).document = realDocument;
});

test("another account's badges are never shown to the next one", async () => {
  serve(() => ({ status: 200, body: ANSWER }));
  freshOwner();
  await refreshBadges();
  expect(badgesSnapshot()).not.toBeNull();
  freshOwner();
  expect(badgesSnapshot()).toBeNull();
});

test("the store reads exactly the keys the shared badge contract names", () => {
  test.skip(!existsSync(CONTRACT), "the shared contract lands with the backend endpoint");
  const contract = JSON.parse(readFileSync(CONTRACT, "utf8")) as Record<string, unknown>;
  const keys = (contract.keys ?? contract.responseKeys) as string[];
  expect([...keys].sort()).toEqual(Object.keys(NO_BADGES).sort());
});
