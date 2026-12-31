import { expect, test } from "@playwright/test";

import {
  draftStoreKey,
  dropOffer,
  forgetDraft,
  openWithDrafts,
  takeDraft,
  waitingDrafts,
  type DraftsOnForm,
  type FormDraftRecord,
  DRAFT_LONGEST_UNSAVED_MS,
  DRAFT_PAUSE_MS,
  draftSaveDelay,
  workshopFromDraft
} from "@/lib/formDrafts";

function browser(recordId: string | null) {
  const kept = new Map<string, FormDraftRecord>();
  let clock = 0;
  const reopen = () => openWithDrafts(recordId, null, waitingDrafts([...kept.values()], "u1", "tool", recordId, null));
  const typed = (form: DraftsOnForm, label: string): FormDraftRecord => ({
    key: draftStoreKey("u1", "tool", form.recordKey),
    account: "u1",
    formKind: "tool",
    recordKey: form.recordKey,
    label,
    savedAt: new Date((clock += 1000)).toISOString(),
    fields: { toolkitName: label },
    parentId: null,
    parentLabel: null
  });
  const type = (form: DraftsOnForm, label: string) => {
    const draft = typed(form, label);
    kept.set(draft.key, draft);
    return draft;
  };
  const labels = () => [...kept.values()].map((draft) => draft.label).sort();
  return { kept, reopen, type, labels };
}

const offered = (form: DraftsOnForm) => form.offers.map((offer) => offer.label);

for (const recordId of [null, "tool1"]) {
  const which = recordId ? "an edited record" : "a new record";

  test(`${which}: words typed beside an unanswered draft are offered with it after the tab was closed`, () => {
    const { reopen, type } = browser(recordId);
    type(reopen(), "Old chisel");
    const second = reopen();
    expect(offered(second)).toEqual(["Old chisel"]);
    type(second, "New mallet");
    expect(offered(reopen())).toEqual(["New mallet", "Old chisel"]);
  });

  test(`${which}: continue keeps what was typed and goes on under the chosen draft`, () => {
    const { reopen, type, labels } = browser(recordId);
    type(reopen(), "Old chisel");
    let form = reopen();
    form = takeDraft(form, form.offers[0], type(form, "New mallet"));
    expect(form.inHand?.fields).toEqual({ toolkitName: "Old chisel" });
    expect(offered(form)).toEqual(["New mallet"]);
    type(form, "Old chisel, mended");
    expect(labels()).toEqual(["New mallet", "Old chisel, mended"]);
  });

  test(`${which}: discard and saving remove one draft only`, () => {
    const { kept, reopen, type, labels } = browser(recordId);
    type(reopen(), "Old chisel");
    let form = reopen();
    type(form, "New mallet");
    const unwanted = form.offers[0];
    kept.delete(unwanted.key);
    form = dropOffer(form, unwanted);
    expect(offered(form)).toEqual([]);
    expect(labels()).toEqual(["New mallet"]);
    const waiting = reopen();
    type(waiting, "Third");
    kept.delete(draftStoreKey("u1", "tool", waiting.recordKey));
    type(forgetDraft(waiting, recordId, null), "Fourth");
    expect(labels()).toEqual(["Fourth", "New mallet"]);
  });
}

test("somebody who types without a pause is still saved every five seconds", () => {
  let unsavedSince: number | null = null;
  let due = Infinity;
  const savedAt: number[] = [];
  for (let now = 0; now <= 20_000; now += 200) {
    if (due <= now) {
      savedAt.push(due);
      unsavedSince = null;
    }
    unsavedSince ??= now;
    due = now + draftSaveDelay(unsavedSince, now);
  }
  expect(savedAt.length).toBeGreaterThanOrEqual(3);
  expect(savedAt[0]).toBeLessThanOrEqual(DRAFT_LONGEST_UNSAVED_MS + 200);
  expect(draftSaveDelay(1000, 1000)).toBe(DRAFT_PAUSE_MS);
});

test("an older draft empties the workshop only when somebody had emptied it", () => {
  expect(workshopFromDraft({ workshopId: "w1" })).toBe("w1");
  expect(workshopFromDraft({ workshopId: "", workshopTouched: true })).toBe("");
  expect(workshopFromDraft({ workshopId: "", workshopTouched: false })).toBeNull();
  expect(workshopFromDraft({ workshopId: "" })).toBeNull();
  expect(workshopFromDraft({})).toBeNull();
});
