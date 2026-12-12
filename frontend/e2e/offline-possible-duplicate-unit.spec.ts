import { expect, test } from "@playwright/test";

import {
  differentPersonEntry,
  possibleDuplicateSentence,
  samePersonEntry,
  type OutboxEntry
} from "@/lib/offline";

function held(body: Record<string, unknown> = { name: "Giriraj", duplicateAcknowledged: [] }): OutboxEntry {
  return {
    id: 7,
    label: "Artisan · Giriraj",
    createdAt: 1,
    endpoint: "/artisans",
    method: "POST",
    body: JSON.stringify(body),
    media: [{ files: [], linkedRecordType: "artisan" }],
    attempts: 1,
    failure: "Not saved yet. This looks like Giriraj Prasaad (Bhuj).",
    possibleDuplicate: {
      message: "This may be Giriraj Prasaad (Bhuj), already recorded.",
      candidates: [
        { id: "a1", name: "Giriraj Prasaad", place: "Bhuj" },
        { id: "a2", name: "G. Prasad", place: null }
      ]
    }
  };
}

test("the tray sentence names the first candidate and its place", () => {
  expect(possibleDuplicateSentence(held())).toBe("Not saved yet. This looks like Giriraj Prasaad (Bhuj).");
  expect(possibleDuplicateSentence({ possibleDuplicate: { message: "", candidates: [{ id: "x", name: "Meena" }] } })).toBe(
    "Not saved yet. This looks like Meena."
  );
  expect(possibleDuplicateSentence({ possibleDuplicate: null })).toBeNull();
});

test("Same person: no create, the media goes to the existing artisan", () => {
  const next = samePersonEntry(held(), "a1");
  expect(next.created).toBe(true);
  expect(next.createdId).toBe("a1");
  expect(next.attachedToExisting).toBe(true);
  expect(next.failure).toBeNull();
  expect(next.possibleDuplicate).toBeNull();
  expect(next.body).toBe(held().body);
});

test("Different person: the create is re-sent with every candidate acknowledged", () => {
  const next = differentPersonEntry(held({ name: "Giriraj", duplicateAcknowledged: ["z9"] }));
  expect(next.created).toBeUndefined();
  expect(next.failure).toBeNull();
  expect(next.possibleDuplicate).toBeNull();
  expect(JSON.parse(next.body)).toEqual({ name: "Giriraj", duplicateAcknowledged: ["z9", "a1", "a2"] });
});

test("an old queued body without the field gains it on Different person", () => {
  const next = differentPersonEntry(held({ name: "Giriraj" }));
  expect(JSON.parse(next.body).duplicateAcknowledged).toEqual(["a1", "a2"]);
});
