import type { Page } from "@playwright/test";
import { mkdirSync } from "node:fs";
import { join } from "node:path";

import { PUBLIC_SCREENS, SCREEN_ROUTES, type ScreenName } from "../lib/screens/registry.generated";
import { API, allowed, answeredLocally, type Gate } from "./gate";

export const WIDTHS = [
  { width: 360, height: 780 },
  { width: 768, height: 1024 },
  { width: 1280, height: 800 },
  { width: 1920, height: 1080 }
] as const;

export type Params = Record<string, string>;
export type Read = (path: string) => Promise<unknown>;
export type Resolver = (read: Read) => Promise<Params | null>;
export type Resolvers = Record<string, Resolver>;
export type Flow = { list: string; record: string };
export type Me = { id?: string; role?: string; features?: Record<string, unknown> };
export type Switch = { name: string; on: (read: Read, me: Me) => Promise<boolean> };
export type Portal = {
  resolvers: Resolvers;
  flows: Flow[];
  notOpened?: Record<string, string>;
  switches?: Record<string, Switch>;
};

export const flag = (name: string): Switch => ({ name, on: async (_read, me) => me.features?.[name] === true });

type Width = (typeof WIDTHS)[number];
type Screen = { route: string; name: ScreenName; open: boolean };
type Target = Screen & { url: string };
type Probe = {
  path: string;
  nextError: boolean;
  errorPanel: string | null;
  hasMain: boolean;
  scopeText: number;
  mainText: number;
  mainMedia: boolean;
  loading: string[];
  overflow: number;
  offenders: string[];
};

const OPEN_MS = 60_000;
const SETTLE_MS = 60_000;
const IDLE_MS = 10_000;
const SHOT_HEIGHT = 30_000;
const SIGNED_OUT_PATHS = ["/login", "/session-ended"];
const SESSION_LOST_AFTER = 3;
const LIST_KEYS = ["items", "data", "rows", "results", "records"];
const DESIGNED_DEAD_ENDS: Record<string, string> = { diagnostics: "error-not-found", session_ended: "error-session" };
const WIDEN = { filter: "Filter by workshop", choice: "All workshops" };
type Logged = { text: string; path: string; signedOut: boolean };
const CONSOLE_FILTERS: { name: string; why: string; test: (logged: Logged) => boolean }[] = [
  {
    name: "blocked-by-the-gate",
    why: "the gate aborts each refused write, and Chromium logs the abort; the write itself fails its row as a refused write",
    test: ({ text }) => text.includes("net::ERR_BLOCKED_BY_CLIENT")
  },
  {
    name: "signed-out-session-probe",
    why: "a signed-out page asks /api/me who is signed in, the API answers 401 and Chromium logs it; the app reads that as signed out",
    test: ({ text, path, signedOut }) => signedOut && text.includes("status of 401") && /^\/api\/(auth\/)?me$/.test(path)
  }
];

class Lane {
  console: string[] = [];
  pageErrors: string[] = [];
  writes: string[] = [];
  serverErrors: string[] = [];
  downloads: string[] = [];
  filtered: Record<string, number> = {};
  signedOut = false;

  constructor(
    readonly page: Page,
    readonly size: Width
  ) {
    page.on("console", (message) => {
      if (message.type() !== "error") return;
      const text = message.text();
      let path = "";
      try {
        path = new URL(message.location().url).pathname;
      } catch {
        path = "";
      }
      const filter = CONSOLE_FILTERS.find((entry) => entry.test({ text, path, signedOut: this.signedOut }));
      if (filter) this.filtered[filter.name] = (this.filtered[filter.name] ?? 0) + 1;
      else this.console.push(text);
    });
    page.on("pageerror", (error) => this.pageErrors.push(error.message));
    page.on("request", (request) => {
      if (allowed(request.method(), request.url()) || answeredLocally(request.method(), request.url())) return;
      this.writes.push(`${request.method()} ${new URL(request.url()).pathname}`);
    });
    page.on("response", (response) => {
      const url = new URL(response.url());
      const api = url.pathname.startsWith("/api/") || (API !== "" && url.origin === new URL(API).origin);
      if (api && response.status() >= 500) this.serverErrors.push(`${response.status()} ${url.pathname}`);
    });
    page.on("download", (download) => {
      this.downloads.push(download.suggestedFilename());
      void download.cancel().catch(() => undefined);
    });
  }

  get label(): string {
    return `${this.size.width}x${this.size.height}`;
  }

  reset() {
    this.console = [];
    this.pageErrors = [];
    this.writes = [];
    this.serverErrors = [];
    this.downloads = [];
  }
}

function slug(text: string): string {
  return text.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "root";
}

function firstLine(value: unknown): string {
  return (value instanceof Error ? value.message : String(value)).split("\n")[0].slice(0, 200);
}

function paramsOf(route: string): string[] {
  return [...route.matchAll(/\[([A-Za-z][A-Za-z0-9]*)\]/g)].map((match) => match[1]);
}

function fill(route: string, params: Params): string {
  return route.replace(/\[([A-Za-z][A-Za-z0-9]*)\]/g, (_, key: string) => encodeURIComponent(params[key]));
}

function pattern(route: string): RegExp {
  const body = route
    .split("/")
    .map((part) => (part.startsWith("[") ? "[^/]+" : part.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")))
    .join("/");
  return new RegExp(`^${body}/?$`);
}

export function screens(): Screen[] {
  return SCREEN_ROUTES.map(([route, name]) => ({ route, name, open: PUBLIC_SCREENS.has(name) }));
}

export function listOf(body: unknown): Record<string, unknown>[] {
  const record = body && typeof body === "object" && !Array.isArray(body) ? (body as Record<string, unknown>) : null;
  const named = record ? LIST_KEYS.map((key) => record[key]).find((value) => Array.isArray(value)) : undefined;
  const list = Array.isArray(body) ? body : (named ?? (record ? Object.values(record).find((value) => Array.isArray(value)) : undefined));
  return Array.isArray(list) ? list.filter((item): item is Record<string, unknown> => Boolean(item) && typeof item === "object") : [];
}

export function firstOf(body: unknown, field = "id"): string | null {
  for (const item of listOf(body)) {
    const value = item[field];
    if (typeof value === "string" || typeof value === "number") return String(value);
  }
  return null;
}

export function reader(page: Page, gate: Gate): Read {
  return async (path) => {
    const res = await page.request.get(`${API}${path}`, { headers: { Authorization: `Bearer ${gate.token}` } });
    if (res.status() !== 200) throw new Error(`GET ${path} answered ${res.status()}`);
    return res.json();
  };
}

function resolverFor(route: string, resolvers: Resolvers): Resolver | null {
  const wanted = paramsOf(route);
  const keys = Object.keys(resolvers)
    .filter((key) => route === key || route.startsWith(`${key}/`))
    .filter((key) => wanted.every((param) => paramsOf(key).includes(param)))
    .sort((a, b) => b.length - a.length);
  return keys.length ? resolvers[keys[0]] : null;
}

type Resolution = { params: Params } | { noData: string } | { error: string };

export async function resolveAll(routes: string[], resolvers: Resolvers, read: Read): Promise<Map<string, Resolution>> {
  const cache = new Map<Resolver, Promise<Params | null>>();
  const out = new Map<string, Resolution>();
  for (const route of routes) {
    if (!paramsOf(route).length) {
      out.set(route, { params: {} });
      continue;
    }
    const resolver = resolverFor(route, resolvers);
    if (!resolver) {
      out.set(route, { error: "no resolver names a real record for this route: add one to the screens spec" });
      continue;
    }
    if (!cache.has(resolver)) cache.set(resolver, resolver(read));
    try {
      const params = await cache.get(resolver)!;
      const missing = paramsOf(route).filter((param) => !params?.[param]);
      out.set(route, params && !missing.length ? { params } : { noData: `production holds no record for ${missing.join(", ") || "it"}` });
    } catch (error) {
      out.set(route, { error: `could not name a record: ${firstLine(error)}` });
    }
  }
  return out;
}

const NAVIGATING: Probe = {
  path: "",
  nextError: false,
  errorPanel: null,
  hasMain: false,
  scopeText: 0,
  mainText: 0,
  mainMedia: false,
  loading: ["the page was still navigating"],
  overflow: 0,
  offenders: []
};

async function probe(page: Page): Promise<Probe> {
  return page.evaluate(() => {
    const shown = (el: Element) => {
      const box = el.getBoundingClientRect();
      const style = getComputedStyle(el);
      return box.width > 2 && box.height > 2 && style.visibility !== "hidden" && style.display !== "none";
    };
    const describe = (el: Element) => {
      const id = el.id ? `#${el.id}` : "";
      const cls = typeof el.className === "string" ? el.className.split(/\s+/).filter(Boolean).slice(0, 3).map((c) => `.${c}`).join("") : "";
      const text = (el.textContent ?? "").trim().replace(/\s+/g, " ").slice(0, 40);
      return `${el.tagName.toLowerCase()}${id}${cls}${text ? ` "${text}"` : ""}`;
    };
    const main = document.querySelector("main#main-content") ?? document.querySelector("main") ?? document.querySelector('[role="main"]');
    const scope = main ?? document.body;
    const panel = document.querySelector('section[data-testid^="error-"]');
    const words = /^(loading|checking|reading|opening|fetching|preparing|starting|signing)\b[^\n]{0,60}…$/i;
    const busy = [...scope.querySelectorAll('[aria-busy="true"]')].filter(shown).map((el) => `busy ${describe(el)}`);
    const skeletons = [...scope.querySelectorAll('[aria-hidden="true"][class*="animate-pulse"]')]
      .filter((el) => shown(el) && el.getBoundingClientRect().height >= 12 && el.getBoundingClientRect().width >= 40)
      .map((el) => `skeleton ${describe(el)}`);
    const waiting = [...scope.querySelectorAll("p,span,div,h1,h2,h3,li")]
      .filter((el) => el.children.length === 0 && words.test((el.textContent ?? "").trim()) && shown(el))
      .map((el) => `waiting ${describe(el)}`);
    const root = document.documentElement;
    const width = root.clientWidth;
    const clipped = (el: Element) => {
      for (let node: Element | null = el; node && node !== document.body; node = node.parentElement) {
        const style = getComputedStyle(node);
        if (style.position === "fixed") return true;
        if (node !== el && ["hidden", "auto", "scroll", "clip"].includes(style.overflowX)) return true;
      }
      return false;
    };
    const overflow = root.scrollWidth - width;
    const wide = overflow > 1 ? [...document.body.querySelectorAll("*")].filter((el) => el.getBoundingClientRect().right > width + 1 && el.getBoundingClientRect().width > 0 && !clipped(el)) : [];
    const innermost = wide.filter((el) => !wide.some((other) => other !== el && el.contains(other)));
    const offenders = [wide[0], ...innermost.sort((a, b) => b.getBoundingClientRect().right - a.getBoundingClientRect().right)]
      .filter((el, index, all): el is Element => Boolean(el) && all.indexOf(el) === index)
      .slice(0, 4)
      .map((el) => `${describe(el)} right ${Math.round(el.getBoundingClientRect().right)}`);
    return {
      path: `${location.pathname}${location.search}`,
      nextError:
        document.querySelector("h1.next-error-h1") !== null ||
        /Application error: a (client|server)-side exception has occurred/.test(document.body?.innerText ?? ""),
      errorPanel: panel ? panel.getAttribute("data-testid") : document.querySelector('[data-testid="unreachable"]') ? "unreachable" : null,
      hasMain: main !== null,
      scopeText: (scope.textContent ?? "").trim().length,
      mainText: (main?.textContent ?? "").trim().length,
      mainMedia: scope.querySelector("img,svg,canvas,video,iframe") != null,
      loading: [...busy, ...skeletons, ...waiting].slice(0, 3),
      overflow,
      offenders
    };
  }).catch(() => ({ ...NAVIGATING, path: new URL(page.url()).pathname }));
}

async function settle(page: Page): Promise<Probe> {
  await page.waitForLoadState("load", { timeout: SETTLE_MS }).catch(() => undefined);
  await page.waitForLoadState("networkidle", { timeout: IDLE_MS }).catch(() => undefined);
  const until = Date.now() + SETTLE_MS;
  let state = await probe(page);
  while (state.loading.length && Date.now() < until) {
    await page.waitForTimeout(500);
    state = await probe(page);
  }
  return state;
}

function judge(lane: Lane, state: Probe, expectedPanel: string | null): string[] {
  const problems: string[] = [];
  if (state.nextError) problems.push("the Next error page");
  if (state.errorPanel !== expectedPanel) {
    problems.push(state.errorPanel ? `the app's error state ${state.errorPanel}` : `expected the designed ${expectedPanel}, saw none`);
  }
  if (!state.errorPanel && !(state.hasMain ? state.mainText : state.scopeText) && !state.mainMedia) {
    problems.push(state.hasMain ? "an empty main region" : "an empty page with no main region");
  }
  if (state.loading.length) problems.push(`still loading after ${SETTLE_MS / 1000}s: ${state.loading.join(" | ")}`);
  if (state.overflow > 1) problems.push(`${state.overflow}px wider than the ${lane.size.width}px screen: ${state.offenders.join(" | ")}`);
  for (const error of lane.pageErrors.slice(0, 2)) problems.push(`uncaught: ${error.slice(0, 200)}`);
  for (const error of lane.console.slice(0, 2)) problems.push(`console: ${error.slice(0, 200)}`);
  if (lane.writes.length) problems.push(`refused writes: ${[...new Set(lane.writes)].join(", ")}`);
  if (lane.serverErrors.length) problems.push(`server errors: ${[...new Set(lane.serverErrors)].slice(0, 3).join(", ")}`);
  return problems;
}

async function open(lane: Lane, url: string): Promise<string | null> {
  try {
    await lane.page.goto(url, { waitUntil: "domcontentloaded", timeout: OPEN_MS });
    return null;
  } catch (error) {
    const text = firstLine(error);
    return text.includes("Download is starting") ? null : `did not open: ${text}`;
  }
}

async function shoot(lane: Lane, dir: string, name: string): Promise<string> {
  const options = { path: join(dir, `${slug(name)}.jpg`), fullPage: true, type: "jpeg" as const, quality: 60, animations: "disabled" as const, timeout: OPEN_MS };
  const whole = await lane.page.screenshot(options).then(
    () => null,
    (error: unknown) => firstLine(error)
  );
  if (!whole) return "";
  const height = await lane.page.evaluate(() => document.documentElement.scrollHeight).catch(() => 0);
  const clip = { x: 0, y: 0, width: lane.size.width, height: Math.min(height || SHOT_HEIGHT, SHOT_HEIGHT) };
  const top = await lane.page.screenshot({ ...options, clip }).then(
    () => null,
    (error: unknown) => firstLine(error)
  );
  if (top) return `, no screenshot: ${whole}`;
  return height > SHOT_HEIGHT ? `, screenshot is the top ${SHOT_HEIGHT} of ${height} px` : `, screenshot retried after: ${whole}`;
}

async function visit(lane: Lane, gate: Gate, target: Target): Promise<{ problems: string[]; landed: string; state: Probe; shot: string }> {
  lane.reset();
  const failedOpen = await open(lane, target.url);
  const state = await settle(lane.page);
  const dir = join(gate.dir, lane.label);
  mkdirSync(dir, { recursive: true });
  const shot = await shoot(lane, dir, target.route);
  const expectedPanel = DESIGNED_DEAD_ENDS[target.name.split(".")[0]] ?? null;
  const problems = failedOpen ? [failedOpen, ...judge(lane, state, expectedPanel)] : judge(lane, state, expectedPanel);
  return { problems, landed: state.path, state, shot };
}

function signedOutAt(path: string): boolean {
  return SIGNED_OUT_PATHS.some((place) => path === place || path.startsWith(`${place}?`));
}

async function walk(lane: Lane, gate: Gate, targets: Target[]): Promise<void> {
  let lost = 0;
  for (const [index, target] of targets.entries()) {
    const { problems, landed, state: visited, shot } = await visit(lane, gate, target);
    const moved = landed.split("?")[0] !== new URL(target.url, "https://gate.invalid").pathname ? ` → ${landed}` : "";
    const saved = lane.downloads.length ? `, downloads ${lane.downloads.join(", ")}` : "";
    const landmark = visited.hasMain ? "" : ", no main landmark";
    if (!target.open && signedOutAt(landed)) {
      lost += 1;
      problems.unshift(`landed on ${landed}: signed out`);
    } else lost = 0;
    gate.expectRow(`${lane.label} ${target.route}`, "renders", `${problems.length ? problems.join("; ") : `renders${moved}${saved}${landmark}`}${shot}`, problems.length === 0);
    if (lost >= SESSION_LOST_AFTER) {
      const skipped = targets.slice(index + 1).filter((t) => !t.open);
      gate.expectRow(`${lane.label} session`, "stays signed in", `lost after ${target.route}; ${skipped.length} signed-in routes not visited`, false);
      return;
    }
  }
}

export async function everyScreen(page: Page, gate: Gate, portal: Portal): Promise<void> {
  const read = reader(page, gate);
  const me = ((await read("/api/auth/me").catch(() => null)) ?? {}) as Me;
  const switched = new Map<string, Promise<boolean>>();
  const off: Record<string, string> = {};
  for (const [route, entry] of Object.entries(portal.switches ?? {})) {
    if (!switched.has(entry.name)) switched.set(entry.name, entry.on(read, me).catch(() => true));
    if (!(await switched.get(entry.name))) off[route] = `the ${entry.name} feature is off in production`;
  }
  const skipped: Record<string, string> = { ...(portal.notOpened ?? {}), ...off };
  const all = screens();
  const resolved = await resolveAll(
    all.filter((screen) => !(screen.route in skipped)).map((screen) => screen.route),
    portal.resolvers,
    read
  );
  const targets: Target[] = [];
  let noData = 0;
  for (const screen of all) {
    const outcome = resolved.get(screen.route) ?? { noData: "" };
    if (screen.route in skipped) gate.expectRow(`all widths ${screen.route}`, "renders", `not opened: ${skipped[screen.route]}`, true);
    else if ("params" in outcome) targets.push({ ...screen, url: fill(screen.route, outcome.params) });
    else if ("noData" in outcome) {
      noData += 1;
      gate.expectRow(`all widths ${screen.route}`, "renders", `no data: ${outcome.noData}`, true);
    } else gate.expectRow(`all widths ${screen.route}`, "renders", outcome.error, false);
  }
  if (me.id) {
    await page.context().addInitScript((key) => window.localStorage.setItem(key, "on"), `field_repo_admin_view:${me.id}`);
  }
  const lanes = [new Lane(page, WIDTHS[0])];
  for (const size of WIDTHS.slice(1)) lanes.push(new Lane(await page.context().newPage(), size));
  for (const lane of lanes) await lane.page.setViewportSize({ width: lane.size.width, height: lane.size.height });
  const signedIn = targets.filter((target) => !target.open);
  const signedOut = targets.filter((target) => target.open);
  await Promise.all(lanes.map((lane) => walk(lane, gate, signedIn)));
  await page.context().clearCookies();
  for (const lane of lanes) lane.signedOut = true;
  await Promise.all(lanes.map((lane) => walk(lane, gate, signedOut)));
  const filtered = Object.assign({}, ...lanes.map((lane) => lane.filtered)) as Record<string, number>;
  gate.count({
    role: me.role ?? "unknown",
    adminView: me.id ? "on" : "unknown",
    screens: all.length,
    widths: WIDTHS.map((size) => `${size.width}x${size.height}`).join(" "),
    visits: targets.length * lanes.length,
    noData,
    notOpened: Object.keys(skipped).join(" ") || "none",
    consoleFilters: CONSOLE_FILTERS.map((entry) => `${entry.name} (${filtered[entry.name] ?? 0}): ${entry.why}`).join("; "),
    designedDeadEnds: Object.entries(DESIGNED_DEAD_ENDS)
      .map(([prefix, panel]) => `${prefix}.* screens show ${panel} unless a fault is set on the device`)
      .join("; ")
  });
  for (const lane of lanes.slice(1)) await lane.page.close();
}

async function step(lane: Lane, gate: Gate, item: string, expectedPath: RegExp, expectedPanel: string | null, move: () => Promise<unknown>) {
  lane.reset();
  let failed: string | null = null;
  try {
    await move();
  } catch (error) {
    const text = error instanceof Error ? error.message : String(error);
    const why = text.split("\n").find((line) => /intercepts pointer events|not visible|not stable|not enabled|outside of the viewport/.test(line));
    failed = [firstLine(error), why?.trim().slice(0, 200)].filter(Boolean).join(" ");
  }
  await lane.page.waitForURL((url) => expectedPath.test(url.pathname), { timeout: OPEN_MS }).catch(() => undefined);
  const state = await settle(lane.page);
  const problems = judge(lane, state, expectedPanel);
  if (failed) problems.unshift(failed);
  if (!expectedPath.test(state.path.split("?")[0])) problems.unshift(`at ${state.path}`);
  const shot = await shoot(lane, join(gate.dir, lane.label), item);
  return gate.expectRow(item, "renders", `${problems.length ? problems.join("; ") : `renders at ${state.path}`}${shot}`, problems.length === 0);
}

function recordLinks(page: Page): Promise<string[]> {
  return page
    .locator("main a[href]")
    .evaluateAll((links) =>
      links
        .filter((link) => link.checkVisibility({ opacityProperty: true, visibilityProperty: true }) && link.getBoundingClientRect().width > 0)
        .map((link) => new URL((link as HTMLAnchorElement).href).pathname)
    )
    .catch(() => []);
}

export async function listFlows(page: Page, gate: Gate, portal: Portal): Promise<void> {
  const { flows, resolvers } = portal;
  const size = WIDTHS[2];
  await page.setViewportSize({ width: size.width, height: size.height });
  const lane = new Lane(page, size);
  mkdirSync(join(gate.dir, lane.label), { recursive: true });
  const statics = new Set(screens().filter((screen) => !paramsOf(screen.route).length).map((screen) => screen.route));
  const resolved = await resolveAll(
    flows.map((flow) => flow.record),
    resolvers,
    reader(page, gate)
  );
  for (const flow of flows) {
    const outcome = resolved.get(flow.record)!;
    if ("noData" in outcome) {
      gate.expectRow(`${flow.list} → ${flow.record}`, "renders", `no data: ${outcome.noData}`, true);
      continue;
    }
    await page
      .evaluate(() => {
        window.localStorage.clear();
        window.sessionStorage.clear();
      })
      .catch(() => undefined);
    const listPath = pattern(flow.list);
    const recordPath = pattern(flow.record);
    if (!(await step(lane, gate, `${flow.list} opens`, listPath, null, () => page.goto(flow.list, { waitUntil: "domcontentloaded", timeout: OPEN_MS })))) continue;
    const named = "params" in outcome ? fill(flow.record, outcome.params) : null;
    const pick = (hrefs: string[]) => hrefs.find((path) => path === named) ?? hrefs.find((path) => recordPath.test(path) && !statics.has(path));
    let href = pick(await recordLinks(page));
    const filter = page.locator(`main button[aria-label="${WIDEN.filter}"]`).filter({ visible: true }).first();
    if (!href && (await filter.count())) {
      const widened = await filter
        .click({ timeout: OPEN_MS })
        .then(() => page.getByRole("option", { name: WIDEN.choice, exact: true }).first().click({ timeout: OPEN_MS }))
        .then(() => settle(page))
        .then(
          () => true,
          () => false
        );
      gate.expectRow(`${flow.list} widens ${WIDEN.filter} to ${WIDEN.choice}`, "widened", widened ? "widened" : "the filter did not open", widened);
      const until = Date.now() + IDLE_MS * 2;
      while (!(href = pick(await recordLinks(page))) && Date.now() < until) await page.waitForTimeout(500);
      await shoot(lane, join(gate.dir, lane.label), `${flow.list} widened`);
    }
    if (!href) {
      gate.expectRow(`${flow.list} → ${flow.record}`, "a record link on the list", "error" in outcome ? outcome.error : "the list shows no visible link to a record", false);
      continue;
    }
    const link = page.locator(`main a[href="${href}"], main a[href^="${href}?"]`).filter({ visible: true }).first();
    const exact = pattern(href);
    if (!(await step(lane, gate, `${flow.list} → ${href} by a click`, exact, null, () => link.click({ timeout: OPEN_MS })))) continue;
    await step(lane, gate, `${href} back to ${flow.list}`, listPath, null, () => page.goBack({ waitUntil: "domcontentloaded", timeout: OPEN_MS }));
    await step(lane, gate, `${flow.list} forward to ${href}`, exact, null, () => page.goForward({ waitUntil: "domcontentloaded", timeout: OPEN_MS }));
    await step(lane, gate, `${href} reloaded`, exact, null, () => page.reload({ waitUntil: "domcontentloaded", timeout: OPEN_MS }));
    const fresh = new Lane(await page.context().newPage(), size);
    await fresh.page.setViewportSize({ width: size.width, height: size.height });
    await step(fresh, gate, `${href} as a deep link in a new tab`, exact, null, () => fresh.page.goto(href, { waitUntil: "domcontentloaded", timeout: OPEN_MS }));
    await fresh.page.close();
  }
  gate.count({ flows: flows.length, width: lane.label });
}
