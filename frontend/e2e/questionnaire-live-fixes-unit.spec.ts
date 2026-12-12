import { expect, test } from "@playwright/test";

import { filesStillToSend, settleBatch, unsentMessage } from "@/lib/questionnaireUploads";

function file(name: string): File {
  return new File(["x"], name, { type: "audio/webm" });
}

test("H21: only the files that failed are kept, matched by name as a multiset", () => {
  const files = [file("a.webm"), file("b.webm"), file("a.webm")];
  expect(filesStillToSend(files, [{ name: "a.webm" }]).length).toBe(1);
  expect(filesStillToSend(files, [{ name: "a.webm" }, { name: "a.webm" }]).map((f) => f.name)).toEqual(["a.webm", "a.webm"]);
  expect(filesStillToSend(files, [])).toEqual([]);
});

test("H21: a batch that failed whole keeps every file; a partial one keeps the failures", async () => {
  const files = [file("a.webm"), file("b.webm")];
  const whole = await settleBatch(files, async () => {
    throw new Error("No files uploaded");
  });
  expect(whole.left).toHaveLength(2);
  const partial = await settleBatch(files, async () => ({ uploaded: ["ok"], failed: [{ name: "b.webm", error: "timeout" }] }));
  expect(partial.left.map((f) => f.name)).toEqual(["b.webm"]);
  expect(partial.uploaded).toEqual(["ok"]);
  const none = await settleBatch([], async () => {
    throw new Error("never called");
  });
  expect(none.left).toEqual([]);
});

test("H21: the message counts and names what is left", () => {
  expect(unsentMessage(["a.webm"])).toBe("Saved, but 1 recording didn't upload (a.webm). Save again to send it.");
  expect(unsentMessage(["a", "b", "c", "d"])).toContain("4 recordings didn't upload (a, b, c and 1 more)");
});
