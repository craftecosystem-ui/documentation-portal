type Fold = (value: string) => string;

const ASCII_ONLY = /^[\x00-\x7f]*$/;
const RETRY_AFTER_MS = 10_000;

let fold: Fold | null = null;
let loading: Promise<void> | null = null;
let failure: Error | null = null;
let failedAt = 0;

export class AsciiFoldPending extends Error {
  readonly then: Promise<void>["then"];

  constructor(pending: Promise<void>) {
    super("Names are still loading their transliteration table.");
    this.name = "AsciiFoldPending";
    this.then = pending.then.bind(pending);
  }
}

export class AsciiFoldUnavailable extends Error {
  constructor(cause: unknown) {
    super("Names in this script need a connection the first time. Connect and try again.", { cause });
    this.name = "AsciiFoldUnavailable";
  }
}

export function loadAsciiFold(): Promise<void> {
  if (fold) return Promise.resolve();
  if (!loading) {
    failure = null;
    loading = import("any-ascii").then(
      (module) => {
        fold = module.default;
      },
      (cause: unknown) => {
        loading = null;
        failure = new AsciiFoldUnavailable(cause);
        failedAt = Date.now();
        throw failure;
      }
    );
  }
  return loading;
}

export function asciiFoldReady(): boolean {
  return fold !== null;
}

export function asciiFold(value: string): string {
  if (ASCII_ONLY.test(value)) return value;
  if (fold) return fold(value);
  if (failure && Date.now() - failedAt < RETRY_AFTER_MS) throw failure;
  const pending = loadAsciiFold();
  pending.catch(() => undefined);
  throw new AsciiFoldPending(pending);
}

if (typeof window !== "undefined") {
  window.addEventListener("online", () => {
    failedAt = 0;
  });
  loadAsciiFold().catch(() => undefined);
}
