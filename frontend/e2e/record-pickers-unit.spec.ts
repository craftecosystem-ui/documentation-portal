import { expect, test } from "@playwright/test";

import { mergeById } from "@/components/data/cappedList";
import { craftChangeClearsArtisan, craftsChangeClearsArtisans, craftWithArtisan } from "@/components/forms/recordPickers";
import type { Artisan } from "@/lib/types";

function artisan(id: string, craftId: string | null): Artisan {
  return { id, name: `Artisan ${id}`, place: "Place", status: "APPROVED", craftId } as unknown as Artisan;
}

test.describe("craftChangeClearsArtisan", () => {
  test("an artisan known to practise another craft is unlinked", () => {
    const artisans = [artisan("a1", "weaving")];
    expect(craftChangeClearsArtisan({ nextCraftId: "pottery", artisanId: "a1", artisans })).toBe(true);
  });

  test("an artisan the picker cannot see keeps their link", () => {
    const pageOne = [artisan("someone-else", "pottery")];
    expect(craftChangeClearsArtisan({ nextCraftId: "pottery", artisanId: "off-page", artisans: pageOne })).toBe(false);
    expect(craftChangeClearsArtisan({ nextCraftId: "blockprinting", artisanId: "off-page", artisans: pageOne })).toBe(false);
  });
});

test.describe("craftWithArtisan", () => {
  const held = { craftId: "weaving", craftName: "Weaving" };
  const none = { craftId: "", craftName: "" };

  test("an artisan without a craft does not take over the craft of the one before", () => {
    expect(craftWithArtisan(artisan("a2", null), { id: "a1", artisan: artisan("a1", "weaving") }, held)).toEqual(none);
    expect(craftWithArtisan(artisan("a2", null), { id: "a1", artisan: null }, held)).toEqual(none);
  });

  test("a craft chosen by hand stays, and an artisan's own craft always comes", () => {
    expect(craftWithArtisan(artisan("a2", null), { id: "a1", artisan: artisan("a1", null) }, held)).toEqual(held);
    expect(craftWithArtisan(artisan("a2", null), { id: "", artisan: null }, held)).toEqual(held);
    expect(craftWithArtisan(artisan("a2", "pottery"), { id: "a1", artisan: artisan("a1", "weaving") }, held)).toEqual({ craftId: "pottery", craftName: "" });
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
