import { expect, test } from "@playwright/test";

import { mergeById } from "@/components/data/cappedList";
import {
  craftChangeClearsArtisan,
  craftHandedOn,
  craftsAfterArtisans,
  craftsByHandInOlderDraft,
  craftsChangeClearsArtisans,
  craftsChosenByHand,
  craftWithArtisan, leftArtisanSentence, nameLeavesArtisan } from "@/components/forms/recordPickers";
import { answersAfterArtisan, artisanLeft, givesDefaultBack, placeAfterArtisan } from "@/lib/questionArtisanFields";
import type { Artisan } from "@/lib/types";

function artisan(id: string, craftId: string | null): Artisan {
  return { id, name: `Artisan ${id}`, place: "Place", status: "APPROVED", craftId } as unknown as Artisan;
}

test.describe("craftChangeClearsArtisan", () => {
  test("an artisan known to practise another craft is unlinked", () => {
    const artisans = [artisan("a1", "weaving")];
    expect(craftChangeClearsArtisan({ nextCraftId: "pottery", artisanId: "a1", artisans })).toBe(true);
    expect(craftChangeClearsArtisan({ nextCraftId: "pottery", artisanId: "a2", artisans: [artisan("a2", null)] })).toBe(false);
  });

  test("an artisan the picker cannot see keeps their link", () => {
    const pageOne = [artisan("someone-else", "pottery")];
    expect(craftChangeClearsArtisan({ nextCraftId: "pottery", artisanId: "off-page", artisans: pageOne })).toBe(false);
    expect(craftChangeClearsArtisan({ nextCraftId: "blockprinting", artisanId: "off-page", artisans: pageOne })).toBe(false);
  });
});

test.describe("craftWithArtisan", () => {
  const held = { craftId: "weaving", craftName: "Weaving", byHand: null };
  const none = { craftId: "", craftName: "", byHand: null };

  test("an artisan without a craft does not take over the craft of the one before", () => {
    expect(craftWithArtisan(artisan("a2", null), { id: "a1", artisan: artisan("a1", "weaving") }, held)).toEqual(none);
    expect(craftWithArtisan(artisan("a2", null), { id: "a1", artisan: null }, held)).toEqual(none);
  });

  test("a craft chosen by hand stays, and an artisan's own craft always comes", () => {
    expect(craftWithArtisan(artisan("a2", null), { id: "a1", artisan: artisan("a1", null) }, held)).toEqual(held);
    expect(craftWithArtisan(artisan("a2", null), { id: "", artisan: null }, held)).toEqual(held);
    expect(craftWithArtisan(artisan("a2", "pottery"), { id: "a1", artisan: artisan("a1", "weaving") }, held)).toEqual({ craftId: "pottery", craftName: "", byHand: false });
  });

  test("whether the craft was picked by hand is remembered, not guessed", () => {
    const carried = { ...held, byHand: false };
    expect(craftWithArtisan(artisan("a2", null), { id: "a1", artisan: artisan("a1", null) }, carried)).toEqual(none);
    const picked = { ...held, byHand: true };
    expect(craftWithArtisan(artisan("a2", null), { id: "a1", artisan: artisan("a1", "weaving") }, picked)).toEqual(picked);
    expect(craftWithArtisan(artisan("a2", null), { id: "off-page", artisan: null }, picked)).toEqual(picked);
    expect(craftWithArtisan(artisan("a2", "weaving"), { id: "a1", artisan: artisan("a1", null) }, picked).byHand).toBe(true);
  });
});

test.describe("craftsAfterArtisans", () => {
  const artisans = [artisan("asha", "embroidery"), artisan("bina", null), artisan("ravi", "embroidery")];
  const after = (craftIds: string[], byHand: string[], previous: string[], next: string[]) =>
    craftsAfterArtisans({ craftIds, byHand, previous, next, artisans });

  test("the craft of an unticked artisan goes with them", () => {
    expect(after(["embroidery"], [], ["asha"], [])).toEqual([]);
    expect(after(["embroidery"], [], ["asha", "bina"], ["bina"])).toEqual([]);
    expect(after(["embroidery"], [], ["asha", "ravi"], ["ravi"])).toEqual(["embroidery"]);
    expect(after(["weaving"], [], ["off-page"], [])).toEqual([]);
    expect(after(["embroidery", "weaving"], [], ["asha", "off-page"], ["off-page"])).toEqual(["weaving"]);
  });

  test("a craft chosen by hand stays", () => {
    expect(after(["embroidery"], ["embroidery"], ["asha"], ["bina"])).toEqual(["embroidery"]);
    expect(after(["embroidery", "weaving"], ["weaving"], ["asha"], [])).toEqual(["weaving"]);
    expect(craftsChosenByHand(["embroidery", "weaving"], ["asha"], artisans)).toEqual(["weaving"]);
  });

  test("a draft from before the flag keeps a craft no artisan of it has", () => {
    expect(craftsByHandInOlderDraft(["embroidery", "weaving"], ["asha"], artisans)).toEqual(["weaving"]);
    expect(craftsByHandInOlderDraft(["weaving"], ["off-page"], artisans)).toEqual([]);
  });

  test("the next form gets the artisan's own craft or none", () => {
    expect(craftHandedOn(["weaving", "embroidery"], ["asha"], artisans)).toBe("embroidery");
    expect(craftHandedOn(["weaving"], ["bina"], artisans)).toBe("");
    expect(craftHandedOn(["weaving"], [], artisans)).toBe("weaving");
  });
});

test.describe("what the first artisan fills in an interview", () => {
  test("nothing of the artisan before stays, and typed words do", () => {
    const answers = { phone: "98250", name: "Asha", village: "typed" };
    expect(answersAfterArtisan(answers, { phone: "98250", name: "Asha", village: "Bhuj" }, { name: "Bina" })).toEqual({ phone: "", name: "Bina", village: "typed" });
    expect(placeAfterArtisan("Bhuj", "Bhuj", "")).toBe("");
    expect(placeAfterArtisan("Ajrakhpur", "Bhuj", "Patan")).toBe("Ajrakhpur");
  });
});

test.describe("craftsChangeClearsArtisans", () => {
  test("deselecting one craft drops only that craft's people", () => {
    const artisans = [artisan("weaver", "weaving"), artisan("potter", "pottery")];
    expect(
      craftsChangeClearsArtisans({
        nextCraftIds: ["pottery"],
        removedCraftIds: ["weaving"],
        artisanIds: ["weaver", "potter"],
        artisans
      })
    ).toEqual(["weaver"]);
  });

  test("an artisan the picker cannot see keeps their link", () => {
    const pageOne = [artisan("someone-else", "pottery")];
    expect(
      craftsChangeClearsArtisans({
        nextCraftIds: ["pottery"],
        removedCraftIds: ["weaving"],
        artisanIds: ["off-page"],
        artisans: pageOne
      })
    ).toEqual([]);
    expect(
      craftsChangeClearsArtisans({
        nextCraftIds: ["blockprinting"],
        removedCraftIds: ["pottery"],
        artisanIds: ["off-page"],
        artisans: pageOne
      })
    ).toEqual([]);
  });
});

test.describe("mergeById", () => {
  test("a narrower answer never shortens the options", () => {
    const page = [artisan("editing-this-one", "weaving")];
    expect(mergeById(page, [])).toBe(page);
    expect(mergeById(page, [artisan("other", "pottery")]).some((row) => row.id === "editing-this-one")).toBe(true);
  });
});

test("the interview lets go of the artisan before while the next one is still being fetched", () => {
  expect(artisanLeft("a1", "a2")).toBe(true);
  expect(artisanLeft("a1", null)).toBe(true);
  expect(artisanLeft("a1", "a1")).toBe(false);
  expect(artisanLeft(null, "a1")).toBe(false);
});

test("a workshop left without a questionnaire of its own gives the default back", () => {
  expect(givesDefaultBack("bound", "bound", true)).toBe(true);
  expect(givesDefaultBack("chosen", "bound", true)).toBe(false);
  expect(givesDefaultBack("bound", null, true)).toBe(false);
  expect(givesDefaultBack("bound", "bound", false)).toBe(false);
});

test("a name typed over a linked artisan undoes the link, the same name does not", () => {
  expect(nameLeavesArtisan("Asha Devi", "Asha", "Asha")).toBe(true);
  expect(nameLeavesArtisan("", "Asha", "Asha")).toBe(true);
  expect(nameLeavesArtisan(" asha ", "Asha", "Asha")).toBe(false);
  expect(nameLeavesArtisan("Bina", "Asha", undefined)).toBe(true);
  expect(nameLeavesArtisan("Bina", "", undefined)).toBe(false);
  expect(leftArtisanSentence(["Asha"])).toBe("No longer linked to Asha.");
  expect(leftArtisanSentence(["Asha", "Bina", "Chandni"])).toBe("No longer linked to Asha, Bina and Chandni.");
});
