import { expect, test } from "@playwright/test";

import { toolOwnArtisans, withOwnArtisans } from "@/lib/toolArtisans";
import type { Artisan, ToolDocumentation } from "@/lib/types";

const person = (id: string, name: string) => ({ id, name, place: "Moradabad" }) as unknown as Artisan;
const GRINDER = {
  id: "cmwekvo2d03omcbtag53r4g2x",
  toolkitName: "Grinder",
  craftName: "Metal craft",
  place: "Moradabad",
  artisanId: "a-fahim",
  artisanName: "Fahim",
  artisan: person("a-fahim", "Fahim"),
  artisanLinks: [
    { id: "l1", toolId: "cmwekvo2d03omcbtag53r4g2x", artisanId: "a-moin", artisan: person("a-moin", "Moin Khan") },
    { id: "l2", toolId: "cmwekvo2d03omcbtag53r4g2x", artisanId: "a-fahim", artisan: person("a-fahim", "Fahim") }
  ],
  status: "APPROVED"
} as unknown as ToolDocumentation;

test("the edit form keeps every artisan of the tool on offer, even ones outside the loaded list", () => {
  const own = toolOwnArtisans<Artisan>(GRINDER as unknown as Parameters<typeof toolOwnArtisans<Artisan>>[0]);
  expect(own.map((a) => a.id)).toEqual(["a-fahim", "a-moin"]);
  const offered = withOwnArtisans([person("a-fahim", "Fahim"), person("a-other", "Other")], own);
  expect(offered.map((a) => a.id)).toEqual(["a-fahim", "a-other", "a-moin"]);
});
