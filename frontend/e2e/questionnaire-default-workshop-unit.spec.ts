import { expect, test } from "@playwright/test";

import { mostRecentRecordableWorkshop } from "@/components/forms/WorkshopSelect";
import type { Workshop } from "@/lib/types";

const NOW = Date.parse("2026-10-20T06:00:00Z");

function ws(id: string, startDate: string | null, extra: Partial<Workshop> = {}): Workshop {
  return {
    id,
    title: id,
    date: startDate ?? "2026-01-01T00:00:00.000Z",
    startDate,
    endDate: null,
    place: "",
    status: "APPROVED",
    createdAt: "2026-01-01T00:00:00.000Z",
    ...extra
  } as Workshop;
}

test("@qf:B30 picks the most recent workshop by the day it ran, not the order it arrived in", () => {
  const list = [ws("older", "2026-09-14T00:00:00.000Z"), ws("recent", "2026-10-12T00:00:00.000Z"), ws("oldest", "2026-08-01T00:00:00.000Z")];
  expect(mostRecentRecordableWorkshop(list, NOW)?.id).toBe("recent");
});

test("skips workshops the user may not record in", () => {
  const list = [ws("closed", "2026-10-18T00:00:00.000Z", { canRecord: false }), ws("mine", "2026-10-01T00:00:00.000Z", { canRecord: true })];
  expect(mostRecentRecordableWorkshop(list, NOW)?.id).toBe("mine");
});
