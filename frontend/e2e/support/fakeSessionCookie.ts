import type { BrowserContext } from "@playwright/test";

import { resetSessionStateForTests } from "../../lib/session";
import {
  INSECURE_SESSION_COOKIE,
  INSECURE_SESSION_MARKER_COOKIE,
  SESSION_COOKIE,
  SESSION_MARKER_COOKIE
} from "../../lib/sessionCookie";

export type FakeSessionCookie = {
  readonly marker: string | null;
  current(): string | null;
  set(marker: string | null): void;
};

export function installSessionCookie(label: string | null): FakeSessionCookie {
  resetSessionStateForTests();
  const marker = label;
  let value = marker;
  (globalThis as Record<string, unknown>).document = {
    get cookie() {
      return value ? `${SESSION_MARKER_COOKIE}=${value}` : "";
    }
  };
  return {
    marker,
    current: () => value,
    set: (next) => {
      value = next;
    }
  };
}

export async function presentSessionCookies(context: BrowserContext, token: string): Promise<void> {
  const base = new URL(process.env.E2E_BASE_URL ?? "http://localhost:3000");
  const local = base.hostname === "localhost" || base.hostname === "127.0.0.1";
  const secure = base.protocol === "https:" || local;
  const url = secure ? `https://${base.host}` : base.origin;
  const common = { url, secure, sameSite: "Lax" as const };
  await context.addCookies([
    { name: secure ? SESSION_COOKIE : INSECURE_SESSION_COOKIE, value: token, httpOnly: true, ...common },
    {
      name: secure ? SESSION_MARKER_COOKIE : INSECURE_SESSION_MARKER_COOKIE,
      value: `e2e-${Date.now().toString(36)}`,
      httpOnly: false,
      ...common
    }
  ]);
}

export function removeSessionCookie(): void {
  delete (globalThis as Record<string, unknown>).document;
}

export function isSessionEndCall(input: unknown): boolean {
  const url = typeof input === "string" ? input : input instanceof URL ? input.href : (input as { url?: string })?.url ?? "";
  return url.endsWith("/api/session/end");
}
