import { test as base, expect, type BrowserContext, type Page } from "@playwright/test";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { basename, join, resolve } from "node:path";

export { expect };

export const API = (process.env.GATE_API ?? "").replace(/\/$/, "");
export const WEB = (process.env.GATE_WEB ?? "").replace(/\/$/, "");
const EMAIL = process.env.GATE_EMAIL ?? "";
const PASSWORD = process.env.GATE_PASSWORD ?? "";
const OUT = process.env.GATE_OUT ?? resolve(process.cwd(), "..", "release-gate-out");
const SAFE_METHODS = new Set(["GET", "HEAD", "OPTIONS"]);
const CONSENT_PATH = "/api/usage/consent";

export const READ_ONLY_POSTS = new Set(
  readFileSync(resolve(process.cwd(), "..", "scripts", "release_gate", "read_only_posts.txt"), "utf8")
    .split(/\r?\n/)
    .map((line) => line.trim().split(/\s+/)[0])
    .filter(Boolean)
);

type Sent = { events?: unknown[]; path?: string } | null;

export const ANSWERED_LOCALLY: Record<string, (sent: Sent) => unknown> = {
  "/api/usage/screen-events": (sent) => ({
    recorded: 0,
    accepted: Array.isArray(sent?.events) ? sent.events.length : 0,
    duplicates: 0,
    refused: 0
  }),
  "/api/data/visits": (sent) => ({
    path: sent?.path ?? "",
    visitedAt: new Date().toISOString(),
    previousVisitAt: null,
    newFiles: 0,
    newTranscripts: 0
  })
};

function touchesApi(target: URL): boolean {
  const apiOrigin = API ? new URL(API).origin : "";
  return target.origin === apiOrigin || target.pathname.startsWith("/api/");
}

export function answeredLocally(method: string, url: string): string | null {
  const target = new URL(url);
  if (method.toUpperCase() !== "POST" || !touchesApi(target)) return null;
  return target.pathname in ANSWERED_LOCALLY ? target.pathname : null;
}

export function allowed(method: string, url: string): boolean {
  const verb = method.toUpperCase();
  if (SAFE_METHODS.has(verb)) return true;
  const target = new URL(url);
  if (!touchesApi(target)) return true;
  return verb === "POST" && READ_ONLY_POSTS.has(target.pathname);
}

export type Row = { item: string; expected: unknown; actual: unknown; ok: boolean };

export type Gate = {
  token: string;
  dir: string;
  shot: (name: string, page?: Page) => Promise<string>;
  count: (values: Record<string, unknown>) => void;
  expectRow: (item: string, expected: unknown, actual: unknown, ok?: boolean) => boolean;
  get: (path: string) => Promise<unknown>;
};

function slug(text: string): string {
  return text.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "");
}

async function signIn(page: Page): Promise<string> {
  expect(EMAIL && PASSWORD, "GATE_EMAIL and GATE_PASSWORD are set").toBeTruthy();
  const res = await page.request.post(`${API}/api/auth/login`, { data: { email: EMAIL, password: PASSWORD } });
  expect(res.status(), "sign-in answered").toBe(200);
  const body = await res.json();
  const token = (body.accessToken ?? body.access_token ?? "") as string;
  expect(token, "sign-in returned a token").not.toBe("");
  const web = new URL(WEB || "http://localhost:3000");
  const secure = web.protocol === "https:";
  const common = { url: web.origin, secure, sameSite: "Lax" as const };
  await page.context().addCookies([
    { name: secure ? "__Host-session" : "session", value: token, httpOnly: true, ...common },
    { name: secure ? "__Host-session-marker" : "session-marker", value: `gate-${Date.now().toString(36)}`, httpOnly: false, ...common }
  ]);
  return token;
}

async function shield(context: BrowserContext, blocked: string[], answered: Record<string, number>): Promise<void> {
  await context.addInitScript(() => {
    const send = navigator.sendBeacon?.bind(navigator);
    if (!send) return;
    navigator.sendBeacon = (url, data) => (new URL(String(url), location.href).pathname.startsWith("/api/") ? false : send(url, data));
  });
  await context.route("**/*", async (route) => {
    const request = route.request();
    const local = answeredLocally(request.method(), request.url());
    if (local) {
      answered[local] = (answered[local] ?? 0) + 1;
      let sent: Sent = null;
      try {
        sent = request.postDataJSON() as Sent;
      } catch {
        sent = null;
      }
      return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify(ANSWERED_LOCALLY[local](sent)) });
    }
    if (allowed(request.method(), request.url())) return route.fallback();
    blocked.push(`${request.method()} ${new URL(request.url()).pathname}`);
    return route.abort("blockedbyclient");
  });
}

async function answerUsageConsent(page: Page, token: string, rows: Row[], counts: Record<string, unknown>): Promise<void> {
  const me = await page.request.get(`${API}/api/auth/me`, { headers: { Authorization: `Bearer ${token}` } });
  if (me.status() !== 200) {
    rows.push({ item: "the account can be read before the checks", expected: 200, actual: me.status(), ok: false });
    return;
  }
  const user = (await me.json()) as { usageConsentGate?: { required?: boolean; state?: string } };
  const owed = user.usageConsentGate?.required === true;
  counts.usageConsent = owed ? "owed" : (user.usageConsentGate?.state ?? "not asked");
  if (!owed) return;
  await page.goto("/dashboard");
  const agree = page.getByRole("button", { name: "Agree and continue" });
  const shown = await agree.waitFor({ state: "visible", timeout: 60_000 }).then(
    () => true,
    () => false
  );
  rows.push({ item: "the usage-consent prompt appears while an answer is owed", expected: true, actual: shown, ok: shown });
  if (!shown) return;
  const saved = page.waitForResponse(
    (res) => res.request().method() === "POST" && new URL(res.url()).pathname === CONSENT_PATH,
    { timeout: 60_000 }
  );
  await agree.click();
  const status = await saved.then(
    (res) => res.status(),
    () => 0
  );
  const closed = await agree.waitFor({ state: "hidden", timeout: 60_000 }).then(
    () => true,
    () => false
  );
  rows.push({ item: "the default answer, agree, is saved", expected: 200, actual: status, ok: status === 200 });
  rows.push({ item: "the usage-consent prompt closes once answered", expected: true, actual: closed, ok: closed });
  counts.usageConsent = status === 200 ? "answered agree" : "owed; the answer was not saved";
}

export const test = base.extend<{ gate: Gate }>({
  gate: async ({ page }, provide, testInfo) => {
    const check = `web-${slug(basename(testInfo.file, ".spec.ts"))}-${slug(testInfo.title)}`;
    const dir = join(OUT, check);
    mkdirSync(dir, { recursive: true });
    const blocked: string[] = [];
    const answered: Record<string, number> = {};
    const counts: Record<string, unknown> = {};
    const rows: Row[] = [];
    await shield(page.context(), blocked, answered);
    const token = await signIn(page);
    await answerUsageConsent(page, token, rows, counts);
    const gate: Gate = {
      token,
      dir,
      shot: async (name, target = page) => {
        const path = join(dir, `${slug(name)}.png`);
        await target.screenshot({ path, fullPage: true });
        return path;
      },
      count: (values) => Object.assign(counts, values),
      expectRow: (item, expected, actual, ok) => {
        const passed = ok ?? JSON.stringify(expected) === JSON.stringify(actual);
        rows.push({ item, expected, actual, ok: passed });
        return passed;
      },
      get: async (path) => {
        const res = await page.request.get(`${API}${path}`, { headers: { Authorization: `Bearer ${token}` } });
        expect(res.status(), `GET ${path}`).toBe(200);
        return res.json();
      }
    };
    await provide(gate);
    const local = Object.entries(answered).map(([path, n]) => `${path} ${n}`);
    if (local.length) counts.answeredInTheBrowser = local.join(", ");
    const error =
      testInfo.status !== testInfo.expectedStatus ? (testInfo.error?.message ?? "the test failed") : "";
    const ok = !error && blocked.length === 0 && rows.every((row) => row.ok);
    writeFileSync(
      join(dir, "result.json"),
      `${JSON.stringify({ check, kind: "web", ok, error, blocked, counts, rows }, null, 2)}\n`
    );
    expect(blocked, "writes the read-only gate blocked").toEqual([]);
    expect(rows.filter((row) => !row.ok), "rows whose actual differs from expected").toEqual([]);
  }
});
