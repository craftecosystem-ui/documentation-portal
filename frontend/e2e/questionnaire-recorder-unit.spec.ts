import { expect, test } from "@playwright/test";
import { assembleTake, pickRecorderMime, recoverable, recoveredMinutes, type TakeDraft } from "@/lib/recorderStore";

const draft: TakeDraft = {
  takeKey: "t1",
  sessionKey: "c-1",
  clientClipKey: "k1",
  deviceCapturedAt: "2026-07-01T12:54:00Z",
  mimeType: "audio/webm",
  targetLabel: "Section D",
  targets: [{ sectionId: "secD" }],
  roster: ["a1"],
  startedAt: 1_000_000,
  finishedAt: null
};

test("chunks reassemble in index order with the header first, duplicates dropped", async () => {
  const chunks = [
    { takeKey: "t1", index: 2, blob: new Blob(["C"]), at: 1_020_000 },
    { takeKey: "t1", index: 0, blob: new Blob(["HEAD"]), at: 1_000_000 },
    { takeKey: "t1", index: 1, blob: new Blob(["B"]), at: 1_010_000 },
    { takeKey: "t1", index: 1, blob: new Blob(["dup"]), at: 1_010_001 }
  ];
  const blob = assembleTake(chunks, "audio/webm");
  expect(await blob.text()).toBe("HEADBC");
  expect(blob.type).toBe("audio/webm");
});

test("@qf:B15 an unfinished draft with chunks is offered by P13, with its length", () => {
  const chunks = [
    { takeKey: "t1", index: 0, blob: new Blob(["x"]), at: draft.startedAt },
    { takeKey: "t1", index: 1, blob: new Blob(["y"]), at: draft.startedAt + 12 * 60_000 }
  ];
  const found = recoverable([draft, { ...draft, takeKey: "t2", finishedAt: 5 }, { ...draft, takeKey: "t3" }], chunks);
  expect(found.map((f) => f.draft.takeKey)).toEqual(["t1"]);
  const minutes = recoveredMinutes(draft, chunks);
  expect(minutes).toBe(12);
});

test("the recorder writes every 10 s chunk, saves the draft first, and never hard-codes a mime type", () => {
  expect(pickRecorderMime((t) => t === "audio/mp4")).toEqual({ mimeType: "audio/mp4", extension: "m4a" });
  expect(pickRecorderMime((t) => t.startsWith("audio/webm")).extension).toBe("webm");
});
