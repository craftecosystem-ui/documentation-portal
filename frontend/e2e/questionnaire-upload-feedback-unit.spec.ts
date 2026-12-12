import { expect, test } from "@playwright/test";
import { qs } from "@/lib/questionnaire/qs";
import { attachDefaults } from "@/components/questionnaire/UploadSheet";
import { questionProgress } from "@/lib/questionnaire/coverageCache";
import { coverCodes, coverHelper, coverLabel, coverOptions, coverTargets, mayChangeTake, sectionTargetIds } from "@/lib/questionnaire/sectionCover";

test("a whole-session take can cover sections: one section target each, named for what it counts", () => {
  const sections = [
    { id: "s-a", code: "A", title: "Origin" },
    { id: "s-b", code: "B", title: "Family" },
    { id: "s-c", code: "C", title: "Craft" }
  ];
  expect(coverHelper([])).toBe("Marks no section");
  expect(coverHelper(coverCodes(sections, ["s-c", "s-a"]))).toBe("Counts for all questions in A, C");
  expect(coverTargets(sections, ["s-c", "s-a", "gone"]), "in the questionnaire's order, unknown ids dropped").toEqual([{ sectionId: "s-a" }, { sectionId: "s-c" }]);
  expect(coverLabel([])).toBe("Whole session");
  expect(coverLabel(["E"])).toBe("Section E");
  expect(coverLabel(["A", "C"])).toBe("Sections A, C");
  expect(coverOptions(sections)[0]).toEqual({ value: "s-a", label: "Section A · Origin" });
  expect(sectionTargetIds([{ sectionId: "s-a" }, { questionLineageId: "q1" }, { sectionId: "s-c", questionLineageId: null }])).toEqual(["s-a", "s-c"]);
  const progress = questionProgress({
    sections: [
      { id: "s-a", questions: [{ lineageId: "a1" }, { lineageId: "a2" }] },
      { id: "s-b", questions: [{ lineageId: "b1" }] },
      { id: "s-c", questions: [{ lineageId: "c1" }, { lineageId: "c2" }] }
    ],
    recordings: [{ id: "r1", targets: [{ sectionId: "s-a" }, { sectionId: "s-c" }], subjects: [{ role: "ANSWERED" }], durationMs: 60_000, removedAt: null, filing: "FILED" }],
    answers: []
  });
  expect(progress.sections["s-a"]).toMatchObject({ answered: 2, total: 2, inSectionTake: true });
  expect(progress.sections["s-c"]).toMatchObject({ answered: 2, total: 2, inSectionTake: true });
  expect(progress.sections["s-b"]).toMatchObject({ answered: 0, inSectionTake: false });
  expect(progress.answered).toBe(4);
  expect(attachDefaults({ kind: "SECTION", sectionId: "s-e" }, null), "opened from a section: Sections, that one chosen").toEqual({ mode: "SECTIONS", sectionIds: ["s-e"] });
  expect(attachDefaults({ kind: "QUESTION", lineageId: "q-e2" }, "s-e"), "opened from a question: A question, its section ready").toEqual({ mode: "QUESTION", sectionIds: ["s-e"] });
  expect(attachDefaults({ kind: "SESSION" }, "s-b"), "opened from the whole session: whole session, the open section ready").toEqual({ mode: "SESSION", sectionIds: ["s-b"] });
  expect(attachDefaults({ kind: "SESSION" }, null)).toEqual({ mode: "SESSION", sectionIds: [] });
  expect(qs("attachSections")).toBe("Sections");
});

test("Change sections is offered on whole-session and section takes to whoever the server lets change them, PATCHes the targets and reloads on a stale version", () => {
  expect(mayChangeTake({ recordedBy: { id: "u1" } }, "u1", {}), "the uploader").toBe(true);
  expect(mayChangeTake({ recordedBy: { id: "u1" } }, "u2", { mayChangeTakes: true }), "anyone the session lets work in it").toBe(true);
  expect(mayChangeTake({ recordedBy: { id: "u1" } }, "u2", { mayChangeTakes: false })).toBe(false);
  expect(mayChangeTake({ recordedBy: { id: "u1" } }, null, {})).toBe(false);
  expect(qs("changeSections")).toBe("Change sections");
  expect(qs("marksNoSection")).toBe("Marks no section");
  expect(qs("takeChangedReloaded")).toBe("This take changed on another device and has been reloaded. Choose again.");
});
