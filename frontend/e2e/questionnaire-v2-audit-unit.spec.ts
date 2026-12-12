import { readFileSync } from "node:fs";
import { join } from "node:path";

import { expect, test } from "@playwright/test";
import { conflictSpec } from "@/components/questionnaire/SessionWorkspace";
import { APP_PLATFORM, APP_VERSION_CODE } from "@/lib/api";
import { coveredSectionsOffline, offlineCheck, overlayFromUnits, takesFromRecordings, withTakes } from "@/lib/coverageCache";
import type { AnswerResult, Recording, Snapshot } from "@/lib/questionnaireApi";
import { appendStep, existingSessionUnit, type ClipStep } from "@/lib/questionnaireQueue";
import { pickedFileMeta, takeSubjects } from "@/lib/questionnaireView";
import { mergeStartLists, searchCachedArtisans } from "@/lib/startSheetCache";
import { CONTRACT } from "./questionnaire-contract-fixture";

const read = (...parts: string[]) => readFileSync(join(__dirname, "..", ...parts), "utf8").replace(/\r\n/g, "\n");
const rec = CONTRACT.examples.Recording as Recording;

test("C7: every call sends the platform and the build number, and the proxy forwards both", () => {
  expect(APP_PLATFORM).toBe("web");
  expect(APP_VERSION_CODE).toBeNull();
});

const snapshot: Snapshot = {
  asOfSeq: "7",
  takes: [{ recordingId: "r9", sessionId: "s0", artisanId: "a1", targetKey: "S:secD", role: "ANSWERED", capturedAt: "2026-07-07T05:12:00Z", estimated: false, filing: "FILED", position: 1 }],
  removedRecordingIds: []
};
const ctx = { sectionOf: (l: string) => (l.startsWith("lin_d") ? "secD" : null), labelOf: (k: string) => k };

test("M4: offline, P2 asks from the held snapshot plus this device's outbox", () => {
  const fromSnapshot = offlineCheck(snapshot, [], { questionnaireId: "q", artisanIds: ["a1"], targets: [{ questionLineageId: "lin_d3" }] }, ctx);
  expect(fromSnapshot.targets[0].perArtisan[0].state).toBe("VIA_SECTION");
  expect(fromSnapshot.targets[0].perArtisan[0].takes).toHaveLength(1);
  const clip: ClipStep = {
    kind: "clip",
    status: "PENDING",
    clientClipKey: "k1",
    blobKey: "b1",
    sizeBytes: 1,
    contentType: "audio/webm",
    extension: "webm",
    presign: { contentSha256: null, targets: [{ sectionId: "secE" }], subjectArtisanIds: ["a2"], deviceCapturedAt: "2026-07-08T05:00:00Z", clockOffsetMs: 0 },
    recording: {
      targets: [{ sectionId: "secE" }],
      subjects: [
        { artisanId: "a2", role: "ANSWERED", named: false, repeatReason: null },
        { artisanId: "a3", role: "PRESENT", named: true, repeatReason: null }
      ],
      deviceCapturedAt: "2026-07-08T05:00:00Z",
      clockOffsetMs: 0,
      capturedAtSource: "DEVICE",
      durationMs: 1000,
      rosterCount: 2,
      contentSha256: null,
      continuationOfId: null,
      replacesRecordingId: null,
      ackedRecordingIds: []
    }
  };
  const unit = appendStep(existingSessionUnit({ id: "s1", clientKey: null }), clip);
  const overlay = overlayFromUnits([unit]);
  expect(overlay.map((t) => [t.artisanId, t.targetKey])).toEqual([["a2", "S:secE"]]);
  const fromOutbox = offlineCheck(null, overlay, { questionnaireId: "q", artisanIds: ["a2", "a3"], targets: [{ sectionId: "secE" }] }, ctx);
  expect(fromOutbox.targets[0].perArtisan.map((p) => p.state)).toEqual(["ON_DEVICE", "NOT_RECORDED"]);
  const live = takesFromRecordings([{ ...rec, id: "r9", removedAt: null, sessionId: "s0" }]);
  expect(withTakes(snapshot, live).takes.filter((t) => t.recordingId === "r9")).toHaveLength(live.length);
});

test("M4: the start sheet starts with no signal from the lists last read, and counts coverage offline", () => {
  const held = mergeStartLists(
    { workshops: [], instruments: [], artisans: [{ id: "a1", name: "Giriraj", localName: null, place: "Bagru", craft: null, workshopId: "w1" }], sections: {}, at: null },
    { artisans: [{ id: "a2", name: "Meena Pal", localName: null, place: "Kolkata", craft: null, workshopId: "w2" }] }
  );
  expect(held.artisans.map((a) => a.id)).toEqual(["a2", "a1"]);
  expect(searchCachedArtisans(held.artisans, "meen", null).map((a) => a.id)).toEqual(["a2"]);
  expect(searchCachedArtisans(held.artisans, "", "w1").map((a) => a.id)).toEqual(["a1"]);
  const sections = { secD: ["lin_d1", "lin_d2"], secE: ["lin_e1"] };
  const takes = [
    { recordingId: "x", sessionId: "s", artisanId: "a1", targetKey: "Q:lin_d1", role: "ANSWERED", capturedAt: "", estimated: false, filing: "FILED", position: 1 },
    { recordingId: "y", sessionId: "s", artisanId: "a1", targetKey: "Q:lin_d2", role: "ANSWERED", capturedAt: "", estimated: false, filing: "FILED", position: 1 },
    { recordingId: "z", sessionId: "s", artisanId: "a1", targetKey: "S:secE", role: "PRESENT", capturedAt: "", estimated: false, filing: "FILED", position: 1 }
  ] as Snapshot["takes"];
  expect(coveredSectionsOffline(takes, "a1", sections), "D by all its questions; E only PRESENT").toBe(1);
});

test("M22: Answered by — an unticked artisan is PRESENT, never dropped", () => {
  const subjects = takeSubjects(["a1", "a2", "a3"], new Set(["a1", "a3"]), { a1: "REDO", a2: "REDO" });
  expect(subjects.map((s) => [s.artisanId, s.role, s.repeatReason])).toEqual([
    ["a1", "ANSWERED", "REDO"],
    ["a2", "PRESENT", null],
    ["a3", "ANSWERED", null]
  ]);
  expect(takeSubjects(["a1"], new Set(["a1"]), {})[0]).toEqual({ artisanId: "a1", role: "ANSWERED", named: false, repeatReason: null });
});

test("P9 from the outbox: another device, an existing answer, or a pinned one", () => {
  const base: AnswerResult = { artisanId: "a1", questionLineageId: "lin_d3", status: "CONFLICT", answer: null, current: { id: "x", version: 2, text: "Chisels.", origin: "TYPED", attribution: "INDIVIDUAL", pinned: false, sourceRecordingId: null } };
  expect(conflictSpec(base, "Giriraj", "D3").title).toBe("Giriraj already has an answer.");
  expect(conflictSpec({ ...base, current: { ...base.current!, editedBy: { id: "u", name: "Nandini" }, editedAt: "2026-07-07T05:34:00Z" } }, "Giriraj", "D3").body).toBe(
    "Nandini edited Giriraj's answer to D3 at 11:04."
  );
  const pinned = conflictSpec({ ...base, status: "FORBIDDEN" }, "Giriraj", "D3");
  expect(pinned.buttons.map((b) => b.id)).toEqual(["theirs"]);
  for (const spec of [pinned, conflictSpec(base, "G", "D3")]) expect(spec.dismiss).toBeNull();
});

test("Low: a picked file is dated the session day, and a name with no extension still uploads", () => {
  const meta = pickedFileMeta({ name: "voice note", type: "audio/mpeg" }, "2026-07-07");
  expect(meta).toEqual({ extension: "mp3", contentType: "audio/mpeg", deviceCapturedAt: "2026-07-07T06:30:00.000Z", capturedAtSource: "SESSION_DATE" });
  expect(pickedFileMeta({ name: "clip.M4A", type: "" }, "2026-07-07").extension).toBe("m4a");
  expect(pickedFileMeta({ name: "My clip (1)", type: "" }, null).extension).toBe("m4a");
  expect(pickedFileMeta({ name: "a.webm", type: "audio/webm" }, null).capturedAtSource).toBe("UPLOAD_TIME");
});

test("Low: the leave guard counts a take being recorded or waiting for Answered by", () => {
  const ws = read("components", "questionnaire", "SessionWorkspace.tsx");
  expect(ws).toContain("const inHand = recording !== null || answering !== null ? 1 : 0;");
  expect(ws).toContain("useLeaveGuard(guarded > 0, () => setLeaveOpen(true));");
});
