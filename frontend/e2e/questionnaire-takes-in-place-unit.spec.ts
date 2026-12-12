import { expect, test } from "@playwright/test";
import { sectionTakes, withLanded } from "@/lib/questionnaire/takeInPlace";

const take = (id: string, extra: Partial<{ clientClipKey: string; capturedAt: string; removedAt: string | null; targets: { sectionId?: string | null; questionLineageId?: string | null }[] }> = {}) => ({
  id,
  mediaFileId: `m-${id}`,
  downloadName: `Take_${id}.m4a`,
  clientClipKey: `clip-${id}`,
  capturedAt: "2026-11-15T10:42:00Z",
  removedAt: null,
  targets: [{ sectionId: "s-e" }],
  ...extra
});

test("a take that just uploaded stays listed and keeps its key until the session reloads with it", () => {
  const before = [take("old")];
  const landed = [take("new", { clientClipKey: "clip-new" })];
  expect(withLanded(before, landed).map((r) => r.id)).toEqual(["old", "new"]);
  expect(withLanded([...before, take("new", { clientClipKey: "clip-new" })], landed).map((r) => r.id)).toEqual(["old", "new"]);
  const outbox = [{ clientClipKey: "clip-new", targets: [{ sectionId: "s-e" }] }];
  expect(sectionTakes("s-e", [], outbox).local.map((s) => s.clientClipKey)).toEqual(["clip-new"]);
  expect(sectionTakes("s-e", withLanded([], landed), outbox).server.map((r) => r.clientClipKey)).toEqual(["clip-new"]);
});
