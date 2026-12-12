import { expect, test } from "@playwright/test";
import { uploadButtonLabel } from "@/components/questionnaire/UploadSheet";
import { ApiError } from "@/lib/api";
import { prompts } from "@/lib/questionnaire/prompts";
import { qs } from "@/lib/questionnaire/qs";
import {
  memoryQueueStore,
  newSessionUnit,
  existingSessionUnit,
  queuedRecordBy,
  runUnit,
  sendDetails,
  withRecordBy,
  type QueueApi,
  type SessionUnit
} from "@/lib/questionnaire/queue";
import { flagDuplicates, recordedAtOf, toUpload } from "@/lib/questionnaire/uploads";
const OPTS = { multipartThresholdBytes: 8 * 1024 * 1024, partSizeBytes: 5 * 1024 * 1024 };
const noBytes = { put: async () => ({ etag: null }) } as never;

test("@qf:Q4 the upload dialog flags and skips a file already uploaded, counts only what uploads, and dates a file by its metadata", () => {
  const rows = [
    { key: "k1", sha: "aaa", duplicateOn: null as string | null },
    { key: "k2", sha: "bbb", duplicateOn: null as string | null },
    { key: "k3", sha: "ccc", duplicateOn: null as string | null }
  ];
  const flagged = flagDuplicates(rows, [{ sha: "bbb", uploadedAt: "2026-11-14T10:00:00Z" }], { ccc: "2026-11-13T09:00:00Z" }, "2026-11-15");
  expect(flagged).toEqual({ k2: "2026-11-14T10:00:00Z", k3: "2026-11-13T09:00:00Z" });
  const marked = rows.map((r) => ({ ...r, duplicateOn: flagged[r.key] ?? null }));
  expect(toUpload(marked).map((r) => r.key)).toEqual(["k1"]);
  expect(uploadButtonLabel(1)).toBe("Upload 1 file");
  expect(uploadButtonLabel(3)).toBe("Upload 3 files");
  expect(qs("alreadyUploadedOn", { date: "14 Nov" })).toBe("Already uploaded on 14 Nov");
  const now = new Date("2026-11-15T12:00:00Z");
  expect(recordedAtOf({ lastModified: Date.parse("2026-11-14T10:42:00Z") }, "2026-11-15", now)).toEqual({ at: "2026-11-14T10:42:00.000Z", source: "FILE_METADATA" });
  expect(recordedAtOf({ lastModified: 0 }, "2026-11-15", now)).toEqual({ at: "2026-11-15T06:30:00.000Z", source: "SESSION_DATE" });
  expect(prompts.micOff().buttons.map((b) => b.label)).toEqual(["Upload instead", "Open Settings"]);
});

test("@qf:Q1 Record by edits a session still waiting to be created in place, and otherwise queues one details step", () => {
  const body = {
    clientKey: "ck-1",
    questionnaireId: "f1",
    workshopId: null,
    designWorkshopId: null,
    sessionDate: "2026-11-15",
    startedAt: "2026-11-15T05:00:00Z",
    purpose: "FIRST_SITTING" as const,
    place: null,
    languageCode: null,
    languageOther: null,
    note: null,
    participants: [{ artisanId: "a1" }]
  };
  const fresh = withRecordBy(newSessionUnit(body), "QUESTION", 0);
  expect(fresh.steps).toHaveLength(1);
  expect(fresh.steps[0]).toMatchObject({ kind: "session", body: { recordBy: "QUESTION" } });
  expect(queuedRecordBy(fresh)).toBe("QUESTION");
  const saved = existingSessionUnit({ id: "s-1", clientKey: "ck-s-1" });
  const once = withRecordBy(saved, "QUESTION", 3, "d1");
  const twice = withRecordBy(once, "SECTION", 3, "d2");
  expect(twice.steps.filter((s) => s.kind === "details")).toEqual([{ kind: "details", status: "PENDING", key: "d2", version: 3, recordBy: "SECTION" }]);
  expect(queuedRecordBy(twice)).toBe("SECTION");
});

test("@qf:Q1 an offline Record by change replays as a PATCH, and a 409 is sent again on the fresh version", async () => {
  const calls: { name: string; body?: unknown }[] = [];
  let stale = true;
  const api = new Proxy({} as QueueApi, {
    get(_t, name: string) {
      return async (...args: unknown[]) => {
        calls.push({ name, body: args[1] });
        if (name === "patchSession") {
          if (stale) {
            stale = false;
            throw new ApiError(409, "STALE_VERSION", { detail: { code: "STALE_VERSION" } });
          }
          return { id: "s-1", version: 9, recordBy: (args[1] as { recordBy: string }).recordBy };
        }
        if (name === "getSession") return { id: "s-1", version: 8 };
        throw new Error(`unexpected ${name}`);
      };
    }
  });
  const store = memoryQueueStore();
  const unit: SessionUnit = withRecordBy(existingSessionUnit({ id: "s-1", clientKey: "ck-s-1" }), "QUESTION", 7, "d1");
  await store.save(unit);
  await runUnit(structuredClone(unit), api, store, noBytes, OPTS);
  expect(calls.map((c) => c.name)).toEqual(["patchSession", "getSession", "patchSession"]);
  expect(calls[0].body).toEqual({ version: 7, recordBy: "QUESTION" });
  expect(calls[2].body).toEqual({ version: 8, recordBy: "QUESTION" });
  expect(await store.get(unit.id)).toBeNull();
  await expect(sendDetails({}, "s-1", { version: 1, recordBy: "SECTION" })).rejects.toThrow();
});
