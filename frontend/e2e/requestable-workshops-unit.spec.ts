import { expect, test } from "@playwright/test";

import { readEveryRequestable } from "@/lib/requestableWorkshops";

type Row = { id: string; title: string; accessStatus: string | null; restricted: boolean };

const row = (id: string): Row => ({ id, title: `Workshop ${id}`, accessStatus: null, restricted: false });

test("every page is walked, so the oldest workshop can be asked about", async () => {
  const all = Array.from({ length: 31 }, (_, index) => row(`w${index + 1}`));
  const asked: number[] = [];
  const answer = await readEveryRequestable<Row>(async (offset) => {
    asked.push(offset);
    const items = all.slice(offset, offset + 10);
    const more = offset + items.length < all.length;
    return { items, truncated: more, nextOffset: more ? offset + items.length : null };
  });
  expect(asked).toEqual([0, 10, 20, 30]);
  expect(answer.items.map((r) => r.id).at(-1)).toBe("w31");
  expect(answer.items).toHaveLength(31);
  expect(answer.truncated).toBe(false);
});
