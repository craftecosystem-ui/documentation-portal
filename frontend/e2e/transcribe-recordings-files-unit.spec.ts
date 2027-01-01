import { expect, test } from "@playwright/test";

import { candidatesOf, fileOf } from "../lib/recordings/candidates";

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

test("what an archive hands out as plain bytes is sent as the sound or video its name says", async () => {
  const row = (await candidatesOf([new File(["sound"], "MSG-0144.opus", { type: "application/octet-stream" })], () => undefined))[0];
  expect((await fileOf(row)).type).toBe("audio/ogg");
  const video = { ...row, name: "clip.mp4", open: async () => new File(["x"], "clip.mp4", { type: "application/octet-stream" }) };
  expect((await fileOf(video)).type).toBe("video/mp4");
  const typed = new File(["x"], "talk.mp4", { type: "audio/mp4" });
  expect(await fileOf({ ...row, name: "talk.mp4", open: async () => typed })).toBe(typed);
});
