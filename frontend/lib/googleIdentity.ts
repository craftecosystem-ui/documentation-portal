declare global {
  interface Window {
    google?: {
      accounts: {
        id: {
          initialize: (config: { client_id: string; callback: (response: { credential: string }) => void }) => void;
          renderButton: (element: HTMLElement, options: Record<string, string | boolean | number>) => void;
        };
      };
    };
  }
}

export const GOOGLE_IDENTITY_SCRIPT = "https://accounts.google.com/gsi/client";
export const GOOGLE_IDLE_TIMEOUT_MS = 2_000;

export function googleClientId(): string | null {
  const id = process.env.NEXT_PUBLIC_GOOGLE_CLIENT_ID?.trim();
  return id ? id : null;
}

const INTENT_EVENTS = ["pointerdown", "pointermove", "touchstart", "keydown", "focusin", "wheel"] as const;

let intent: Promise<void> | null = null;

function activatedBeforeHydration(): boolean {
  return window.navigator?.userActivation?.hasBeenActive === true;
}

function whenIdle(done: () => void): () => void {
  if (typeof window.requestIdleCallback === "function") {
    const handle = window.requestIdleCallback(done, { timeout: GOOGLE_IDLE_TIMEOUT_MS });
    return () => window.cancelIdleCallback?.(handle);
  }
  const timer = window.setTimeout(done, GOOGLE_IDLE_TIMEOUT_MS);
  return () => window.clearTimeout(timer);
}

export function afterIntentOrIdle(): Promise<void> {
  if (typeof window === "undefined") return Promise.reject(new Error("no window"));
  if (window.google || activatedBeforeHydration()) return Promise.resolve();
  if (!intent) {
    intent = new Promise((resolve) => {
      let cancelIdle: (() => void) | null = null;
      const go = () => {
        INTENT_EVENTS.forEach((name) => window.removeEventListener(name, go, true));
        cancelIdle?.();
        cancelIdle = null;
        resolve();
      };
      INTENT_EVENTS.forEach((name) => window.addEventListener(name, go, { capture: true, passive: true }));
      cancelIdle = whenIdle(go);
    });
  }
  return intent;
}

export function resetGoogleIntentForTests(): void {
  intent = null;
}

export function loadGoogleIdentity(): Promise<void> {
  if (typeof window === "undefined") return Promise.reject(new Error("no window"));
  if (window.google) return Promise.resolve();
  return new Promise((resolve, reject) => {
    const existing = document.querySelector<HTMLScriptElement>(`script[src="${GOOGLE_IDENTITY_SCRIPT}"]`);
    const script = existing ?? document.createElement("script");
    script.addEventListener("load", () => resolve(), { once: true });
    script.addEventListener("error", () => reject(new Error("Google sign-in could not be loaded")), { once: true });
    if (!existing) {
      script.src = GOOGLE_IDENTITY_SCRIPT;
      script.async = true;
      script.defer = true;
      document.body.appendChild(script);
    }
  });
}
