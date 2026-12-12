import { expect, test } from "@playwright/test";
import { overflowActions } from "@/components/questionnaire/QuestionOverflow";
import { profileFillItems } from "@/components/questionnaire/SessionWorkspace";
import { qs } from "@/lib/questionnaire/qs";

test("@qf:Q3 Fill from profile asks the server per artisan and never writes over a typed answer", () => {
  const detail = {
    id: "s-1",
    participants: [{ artisanId: "a1" }, { artisanId: "a2" }, { artisanId: "a3" }],
    answers: [
      { artisanId: "a2", questionLineageId: "q1", text: "Typed by hand", origin: "TYPED", version: 3 },
      { artisanId: "a3", questionLineageId: "q1", text: "Old", origin: "PREFILL", version: 2 }
    ]
  } as never;
  const items = profileFillItems(detail, "q1");
  expect(items.map((i) => [i.artisanId, i.origin, i.text, i.baseVersion])).toEqual([
    ["a1", "PREFILL", "", undefined],
    ["a3", "PREFILL", "", 2]
  ]);
  expect(overflowActions("SECTION")).toEqual(["record", "upload", "type"]);
  expect(qs("fillFromProfile")).toBe("Fill from profile");
});
