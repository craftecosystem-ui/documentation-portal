import { expect, test } from "@playwright/test";
import {
  fileItBody,
  fileItDefaults,
  inboxLabel,
  normaliseInbox,
  reviewRequest
} from "@/lib/questionnaireInbox";
import { prompts } from "@/lib/questionnairePrompts";
import { answersFromTakes } from "@/lib/questionnaireView";

const BACKEND_INBOX = {
  toFile: [{ mediaId: "m1", name: "f-sec-1718.webm", date: "2026-06-23T05:00:00Z", sessionId: "s1", candidate: null }],
  needsDecision: [
    { recordingId: "r1", sessionId: "s1", decisionKind: "BURST", targets: ["S:sec_d"], artisanNames: "Giriraj Prasad", capturedAt: "2026-07-07T05:12:00Z" }
  ],
  legacy: [{ recordingId: "r2", sessionId: "s2", candidates: [{ questionLineageId: "lin_f7", prompt: "Which tools?", score: 0.8 }], capturedAt: "2026-06-20T06:00:00Z" }],
  setDates: [{ workshopId: "w1", workshop: "Bankura", sessionIds: ["s3", "s4"], from: "2026-06-19", to: "2026-06-24", count: 18 }],
  noParticipants: [{ sessionId: "s5", title: "Legacy", date: "2026-09-23" }],
  emptySessions: [{ sessionId: "s6", title: "Empty", approvedAt: "2026-06-25T06:00:00Z" }],
  primaryChanged: [{ eventId: "e1", recordingId: "r3", change: {}, at: "2026-07-08T06:00:00Z" }],
  counts: { total: 7, olderThan24h: 3 }
};

test("@qf:B25 every inbox row the backend sends gets a readable label", () => {
  const inbox = normaliseInbox(BACKEND_INBOX);
  expect(inboxLabel("toFile", inbox.toFile[0])).toBe("f-sec-1718.webm · 23 Jun");
  expect(inboxLabel("needsDecision", inbox.needsDecision[0])).toBe("Takes for Giriraj Prasad, 7 Jul 10:42");
  expect(inboxLabel("legacy", inbox.legacy[0])).toBe("Recorded 20 Jun. The question has changed since.");
  expect(inboxLabel("setDates", inbox.setDates[0])).toBe("18 legacy sessions, 19–24 Jun · Bankura");
  expect(inboxLabel("noParticipants", inbox.noParticipants[0])).toBe("Session of 23 Sep has no artisans");
  expect(inboxLabel("emptySessions", inbox.emptySessions[0])).toBe("Empty session, approved 25 Jun");
  for (const k of ["toFile", "needsDecision", "legacy", "setDates", "noParticipants", "emptySessions", "primaryChanged"] as const) {
    expect(inboxLabel(k, inbox[k][0])).not.toMatch(/undefined|null|\{/);
  }
});

test("Approve and Return post to the questionnaire review route; Return needs words", () => {
  expect(reviewRequest("approve", "s1", "")).toEqual({ path: "/review/questionnaire/s1/approve", body: { notes: null } });
  expect(reviewRequest("revise", "s1", "  ")).toBeNull();
  expect(reviewRequest("revise", "s1", " Add the place ")).toEqual({ path: "/review/questionnaire/s1/revise", body: { notes: "Add the place" } });
});

test("P8 asks only for answers that came from a take and would change", () => {
  const existing = [
    { artisanId: "a1", text: "Chisel", sourceRecordingId: "r9" },
    { artisanId: "a2", text: "Adze", sourceRecordingId: null },
    { artisanId: "a3", text: "Saw", sourceRecordingId: "r8" }
  ];
  expect(answersFromTakes(existing, ["a1", "a2", "a3"], "Saw")).toEqual([{ artisanId: "a1", sourceRecordingId: "r9" }]);
  expect(answersFromTakes(existing, ["a2"], "x")).toEqual([]);
  const p8 = prompts.p8({ name: "Giriraj", code: "D3", researcher: "Nandini", date: "7 Jul" });
  expect(p8.title).toBe("Replace Giriraj's answer to D3?");
  expect(p8.body).toBe("The current answer came from Nandini's take of 7 Jul.");
  expect(p8.buttons.map((b) => b.label)).toEqual(["Keep current", "Replace"]);
});

test("H14: File it starts from the candidate, else the clip's session, and sends the contract's targets", () => {
  const row = { mediaId: "m1", name: "f.webm", date: null, sessionId: "s1", candidate: null };
  expect(fileItDefaults(row)).toEqual({ sessionId: "s1", targetKey: "", subjectArtisanIds: [] });
  expect(fileItDefaults({ ...row, candidate: { sessionId: "s2", questionLineageId: "lin_f7", subjectArtisanIds: ["a1"] } })).toEqual({
    sessionId: "s2",
    targetKey: "Q:lin_f7",
    subjectArtisanIds: ["a1"]
  });
  expect(fileItBody({ sessionId: "s2", targetKey: "S:sec_f", subjectArtisanIds: ["a1"] })).toEqual({
    sessionId: "s2",
    targets: [{ sectionId: "sec_f" }],
    subjects: [{ artisanId: "a1", role: "ANSWERED" }]
  });
  expect(fileItBody({ sessionId: "s2", targetKey: "Q:lin_f7", subjectArtisanIds: [] }).targets).toEqual([{ questionLineageId: "lin_f7" }]);
});
