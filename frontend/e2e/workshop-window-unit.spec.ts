import { expect, test } from "@playwright/test";

import {
  formatWorkshopDay,
  workshopWindowNotice,
  workshopWindowState
} from "@/components/forms/WorkshopSelect";
import type { Workshop, WorkshopSubmissionCheck } from "@/lib/types";

const THIRD_TOOLKIT = {
  id: "wsp_3",
  title: "Shristi O Anusandhan 3rd Toolkit Workshop for Mud Craft Tradition",
  startDate: "2026-09-14T00:00:00+00:00",
  endDate: "2026-09-23T23:59:59.999000+00:00",
  date: "2026-09-14T00:00:00+00:00"
} as unknown as Workshop;

function ist(day: number, hour = 12, minute = 0, month = 9): number {
  const stamp = `2026-${String(month).padStart(2, "0")}-${String(day).padStart(2, "0")}`;
  return Date.parse(`${stamp}T${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}:00+05:30`);
}

function answer(fields: Partial<WorkshopSubmissionCheck>): WorkshopSubmissionCheck {
  return {
    workshopId: THIRD_TOOLKIT.id,
    title: THIRD_TOOLKIT.title,
    endDate: THIRD_TOOLKIT.endDate,
    isOver: false,
    outOfWindow: false,
    needsAdminApproval: false,
    assigned: true,
    canSubmit: true,
    ...fields
  };
}

test.describe("the regression", () => {
  test("a workshop opening this morning is in window at five past midnight IST", () => {
    const moment = ist(14, 0, 55);
    expect(new Date(moment).toISOString()).toBe("2026-09-13T19:25:00.000Z");

    expect(workshopWindowState(null, THIRD_TOOLKIT, moment)).toBe("IN_WINDOW");
    expect(
      workshopWindowNotice({
        state: workshopWindowState(null, THIRD_TOOLKIT, moment),
        startLabel: formatWorkshopDay(THIRD_TOOLKIT.startDate),
        endLabel: formatWorkshopDay(THIRD_TOOLKIT.endDate),
        needsAdminApproval: true
      })
    ).toBeNull();
  });
});

test.describe("three states, from the two booleans already on the wire", () => {
  test("not started, in window and ended are told apart with no new field", () => {
    const now = ist(18);
    expect(workshopWindowState(answer({ outOfWindow: true, isOver: false }), THIRD_TOOLKIT, now)).toBe("NOT_STARTED");
    expect(workshopWindowState(answer({ outOfWindow: false, isOver: false }), THIRD_TOOLKIT, now)).toBe("IN_WINDOW");
    expect(workshopWindowState(answer({ outOfWindow: true, isOver: true }), THIRD_TOOLKIT, now)).toBe("ENDED");
  });
});
