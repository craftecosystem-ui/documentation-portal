import { expect, test } from "@playwright/test";

import * as offline from "@/lib/offline";
import type { OutboxEntry } from "@/lib/offline";

type OwnerApi = {
  outboxEntryIsHeld: (owner: string | null | undefined, signedIn: string | null) => boolean;
  outboxEntriesForThisAccount: (entries: readonly OutboxEntry[], signedIn: string | null) => OutboxEntry[];
  outboxEntriesForAnotherAccount: (entries: readonly OutboxEntry[], signedIn: string | null) => number;
  outboxEntriesWithoutOwner: (entries: readonly OutboxEntry[], signedIn: string | null) => number;
};

const api = offline as unknown as OwnerApi;

function entry(label: string, ownerUserId: string | null | undefined, failure: string | null = null): OutboxEntry {
  return {
    id: label.length,
    label,
    createdAt: 0,
    endpoint: "/artisans",
    method: "POST",
    body: JSON.stringify({ name: "Dummy Person", aadhaarNumber: "234567890123" }),
    media: [],
    attempts: 0,
    failure,
    ownerUserId
  } as OutboxEntry;
}

test.describe("The offline outbox belongs to the account that queued it", () => {
  test("only the queuing account may send an entry; unknown owners and signed-out sessions are held", () => {
    expect(typeof api.outboxEntryIsHeld).toBe("function");
    expect(api.outboxEntryIsHeld("designer-a", "designer-a")).toBe(false);
    expect(api.outboxEntryIsHeld("designer-a", "designer-b")).toBe(true);
    expect(api.outboxEntryIsHeld(null, "designer-b")).toBe(true);
    expect(api.outboxEntryIsHeld(undefined, "designer-b")).toBe(true);
    expect(api.outboxEntryIsHeld("designer-a", null)).toBe(true);
  });

  test("the next account sees only its own entries, and a count for the rest", () => {
    const rows = [
      entry("Artisan · A", "designer-a"),
      entry("Artisan · A refused", "designer-a", "The server refused this."),
      entry("Artisan · B", "designer-b"),
      entry("Artisan · unknown", null)
    ];
    expect(api.outboxEntriesForThisAccount(rows, "designer-b").map((row) => row.label)).toEqual(["Artisan · B"]);
    expect(api.outboxEntriesForThisAccount(rows, null)).toEqual([]);
    expect(api.outboxEntriesForAnotherAccount(rows, "designer-b")).toBe(2);
    expect(api.outboxEntriesWithoutOwner(rows, "designer-b")).toBe(1);
  });

  test("an artisan save carrying an identity number is refused offline, with nothing queued", async () => {
    const original = Object.getOwnPropertyDescriptor(globalThis, "navigator");
    Object.defineProperty(globalThis, "navigator", { value: { onLine: false }, configurable: true });
    try {
      await expect(
        offline.saveOrQueue({
          label: "Artisan · Dummy Person",
          endpoint: "/artisans",
          method: "POST",
          body: { name: "Dummy Person", aadhaarNumber: "234567890123", aadhaarNotShared: false }
        })
      ).rejects.toThrow("never kept on this device");
    } finally {
      if (original) Object.defineProperty(globalThis, "navigator", original);
      else delete (globalThis as { navigator?: unknown }).navigator;
    }
  });

  test("an artisan save carrying an identity number whose request dropped on the way is told it may have been saved", async () => {
    const originalNavigator = Object.getOwnPropertyDescriptor(globalThis, "navigator");
    const originalFetch = globalThis.fetch;
    Object.defineProperty(globalThis, "navigator", { value: { onLine: true }, configurable: true });
    globalThis.fetch = async () => {
      throw new TypeError("Failed to fetch");
    };
    try {
      await expect(
        offline.saveOrQueue({
          label: "Artisan · Dummy Person",
          endpoint: "/artisans",
          method: "POST",
          body: { name: "Dummy Person", aadhaarNumber: "234567890123", aadhaarNotShared: false }
        })
      ).rejects.toThrow(
        "The connection dropped while this artisan was being saved, so it may or may not have been saved. When you are online, look for the artisan in the list before saving again; add the photos there if it is already recorded."
      );
    } finally {
      globalThis.fetch = originalFetch;
      if (originalNavigator) Object.defineProperty(globalThis, "navigator", originalNavigator);
      else delete (globalThis as { navigator?: unknown }).navigator;
    }
  });

  test("only a filled Aadhaar or Pehchan number is an identity number; a null clear and other fields are not", () => {
    const carries = offline.bodyCarriesIdentityNumber;
    expect(carries(JSON.stringify({ name: "Dummy Person", aadhaarNumber: "234567890123" }))).toBe(true);
    expect(carries(JSON.stringify({ pehchanCardAvailable: true, pehchanCardNumber: "PC-1" }))).toBe(true);
    expect(carries(JSON.stringify({ pehchanCardNumber: null }))).toBe(false);
    expect(carries(JSON.stringify({ aadhaarNumber: "" }))).toBe(false);
    expect(carries(JSON.stringify({ name: "Dummy Person", phone: "9876543210" }))).toBe(false);
    expect(carries("not json")).toBe(false);
  });

  test("an entry with another account's owner is never listed for discard, an unowned one is", () => {
    const rows = [
      { ...entry("Artisan · A", "designer-a"), id: 1 },
      { ...entry("Artisan · B", "designer-b"), id: 2 },
      { ...entry("Artisan · legacy", null), id: 3 },
      { ...entry("Artisan · legacy undefined", undefined), id: 4 }
    ];
    expect(offline.outboxEntryIdsToDiscard(rows)).toEqual([3, 4]);
  });
});
