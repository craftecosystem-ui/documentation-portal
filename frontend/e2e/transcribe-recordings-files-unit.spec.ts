import { expect, test } from "@playwright/test";

import { candidatesOf } from "../lib/recordings/candidates";

test("a refused archive is named, and everything chosen with it stays", async () => {
  const refused: string[] = [];
  const found = await candidatesOf(
    [
      new File(["not an archive"], "broken.zip"),
      new File(["sound"], "interview.m4a", { type: "audio/mp4" }),
      new File([new Uint8Array(1024)], "empty.tar"),
      new File(["sound"], "second.mp3", { type: "audio/mpeg" })
    ],
    (name) => refused.push(name)
  );
  expect(found.map((row) => row.name)).toEqual(["interview.m4a", "second.mp3"]);
  expect(refused).toEqual(["broken.zip", "empty.tar"]);
});
