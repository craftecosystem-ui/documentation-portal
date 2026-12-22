import { APP_VERSION, CLIENT_APP, beaconQuietly, clockOffset, onRequestSucceeded, postQuietly } from "@/lib/api";
import {
  IGNORED_REQUESTS,
  REQUEST_RULES,
  SCREEN_ROUTES,
  type ScreenAction,
  type ScreenName
} from "@/lib/screens/registry.generated";

type ScreenEvent = {
  id: string;
  screen: ScreenName;
  action: ScreenAction;
  durationMs?: number;
  at: string;
  owner: string | null;
};

type Visit = {
  place: string;
  screen: ScreenName;
  owner: string | null;
  startedAt: string;
  visibleSince: number | null;
  viewed: boolean;
};

const ENDPOINT = "/usage/screen-events";
const SIGNED_IN_BATCH = 100;
const SIGNED_OUT_BATCH = 10;
const BEACON_BATCH = 100;
const FLUSH_AT = 40;
const FLUSH_AFTER_MS = 30_000;
const QUEUE_CEILING = 600;
const MIN_VIEW_MS = 250;

type Matcher = { screen: ScreenName; segments: string[]; dynamic: number };

const MATCHERS: Matcher[] = SCREEN_ROUTES.map(([route, screen]) => {
  const segments = route === "/" ? [] : route.slice(1).split("/");
  return { screen, segments, dynamic: segments.filter((part) => part.startsWith("[")).length };
}).sort((a, b) => a.dynamic - b.dynamic);

function segmentsOf(path: string): string[] {
  return path.split(/[?#]/)[0].split("/").filter(Boolean);
}

export function screenOf(pathname: string): ScreenName | null {
  const parts = segmentsOf(pathname);
  for (const matcher of MATCHERS) {
    if (matcher.segments.length !== parts.length) continue;
    if (matcher.segments.every((segment, i) => segment.startsWith("[") || segment === parts[i])) return matcher.screen;
  }
  return null;
}

function compileRoute(route: string): RegExp[] {
  return segmentsOf(route).map(
    (segment) => new RegExp(`^${segment.split("{id}").map((part) => part.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")).join("[^/]+")}$`)
  );
}

const IGNORED = IGNORED_REQUESTS.map(([method, route]) => ({ method, parts: compileRoute(route) }));
const RULES = REQUEST_RULES.map(([method, route, action]) => ({ method, parts: compileRoute(route), action }));

function routeMatches(parts: RegExp[], path: string[]): boolean {
  return parts.length === path.length && parts.every((pattern, i) => pattern.test(path[i]));
}

export function actionForRequest(method: string, path: string): ScreenAction | null {
  const upper = method.toUpperCase();
  const parts = segmentsOf(path);
  if (IGNORED.some((entry) => entry.method === upper && routeMatches(entry.parts, parts))) return null;
  return RULES.find((rule) => rule.method === upper && routeMatches(rule.parts, parts))?.action ?? null;
}

let queue: ScreenEvent[] = [];
let visit: Visit | null = null;
let owner: string | null = null;
let flushTimer: ReturnType<typeof setTimeout> | null = null;
let sending = false;
let listening = false;
let refused = false;

function now(): number {
  return Date.now() + (clockOffset()?.offsetMs ?? 0);
}

function newEventId(): string {
  if (typeof crypto.randomUUID === "function") return crypto.randomUUID();
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

function isVisible(): boolean {
  return typeof document === "undefined" || document.visibilityState !== "hidden";
}

function schedule() {
  if (queue.length >= FLUSH_AT) void flushScreenEvents();
  else if (!flushTimer) flushTimer = setTimeout(() => void flushScreenEvents(), FLUSH_AFTER_MS);
}

function push(event: Omit<ScreenEvent, "id">) {
  if (refused) return;
  queue.push({ id: newEventId(), ...event });
  if (queue.length > QUEUE_CEILING) queue = queue.slice(queue.length - QUEUE_CEILING);
  schedule();
}

function endVisit() {
  if (!visit || visit.visibleSince === null) return;
  const durationMs = Math.round(performance.now() - visit.visibleSince);
  const counted = durationMs >= MIN_VIEW_MS;
  if (counted) {
    push({ screen: visit.screen, action: visit.viewed ? "resume" : "view", durationMs, at: visit.startedAt, owner: visit.owner });
  }
  visit = { ...visit, visibleSince: null, viewed: visit.viewed || counted };
}

function startVisit() {
  if (!visit || visit.visibleSince !== null || !isVisible()) return;
  visit = { ...visit, owner: visit.owner ?? owner, startedAt: new Date(now()).toISOString(), visibleSince: performance.now() };
}

function listen() {
  if (listening) return;
  listening = true;
  onRequestSucceeded((method, path) => {
    const action = actionForRequest(method, path);
    if (action) trackAction(action);
  });
}

export function enterPlace(place: string) {
  listen();
  if (visit?.place === place) return;
  endVisit();
  const screen = screenOf(place);
  visit = screen ? { place, screen, owner, startedAt: new Date(now()).toISOString(), visibleSince: null, viewed: false } : null;
  startVisit();
}

export function setScreenOwner(next: string | null) {
  if (next === owner) return;
  owner = next;
  if (visit && visit.owner === null) visit = { ...visit, owner: next };
}

export function setScreenConsentRefused(next: boolean) {
  refused = next;
  if (!refused) return;
  queue = [];
  if (flushTimer) {
    clearTimeout(flushTimer);
    flushTimer = null;
  }
}

export function screenHidden() {
  endVisit();
  for (let sent = 0; sent < 3; sent += 1) if (!beaconBatch()) break;
}

export function screenShown() {
  startVisit();
}

export function trackAction(action: ScreenAction) {
  if (!visit || visit.visibleSince === null) return;
  if (action === "view" || action === "resume") return;
  push({ screen: visit.screen, action, at: new Date(now()).toISOString(), owner: visit.owner ?? owner });
}

function nextBatch(limit: number): ScreenEvent[] {
  if (refused) return [];
  queue = queue.filter((event) => event.owner === null || event.owner === owner);
  return queue.slice(0, Math.min(limit, owner ? SIGNED_IN_BATCH : SIGNED_OUT_BATCH));
}

function bodyOf(batch: ScreenEvent[]) {
  return {
    client: CLIENT_APP,
    appVersion: APP_VERSION,
    events: batch.map(({ id, screen, action, durationMs, at }) => ({ id, screen, action, durationMs: durationMs ?? null, at }))
  };
}

function forget(batch: ScreenEvent[]) {
  const sent = new Set(batch.map((event) => event.id));
  queue = queue.filter((event) => !sent.has(event.id));
}

function beaconBatch(): boolean {
  const batch = nextBatch(BEACON_BATCH);
  if (!batch.length || !beaconQuietly(ENDPOINT, bodyOf(batch))) return false;
  forget(batch);
  return true;
}

export async function flushScreenEvents() {
  if (flushTimer) {
    clearTimeout(flushTimer);
    flushTimer = null;
  }
  if (sending) return;
  const batch = nextBatch(SIGNED_IN_BATCH);
  if (!batch.length) return;
  sending = true;
  try {
    if ((await postQuietly(ENDPOINT, bodyOf(batch))) !== "retry") forget(batch);
  } finally {
    sending = false;
  }
  if (queue.length && !flushTimer) flushTimer = setTimeout(() => void flushScreenEvents(), FLUSH_AFTER_MS);
}
