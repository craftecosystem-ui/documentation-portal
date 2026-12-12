import { expect, test } from "@playwright/test";

import { localMediaFileName } from "@/lib/localMediaDownload";

const NOW = new Date(2026, 2, 7, 9, 5, 2);

test.describe("localMediaFileName", () => {

  const dated = (what: string, ext: string) => new RegExp(`^FieldRepository_\\d{4}-\\d{2}-\\d{2}_\\d{4}_${what}\\.${ext}$`);
  test("an unnamed file gets the conventional dated name", () => {
    expect(localMediaFileName("", "audio/webm;codecs=opus", NOW)).toMatch(dated("Recording", "webm"));
    expect(localMediaFileName(null, "audio/mp4", NOW)).toMatch(dated("Recording", "m4a"));
    expect(localMediaFileName("   ", "image/jpeg", NOW)).toMatch(dated("Photo", "jpg"));
    expect(localMediaFileName(undefined, undefined, NOW)).toMatch(dated("File", "bin"));
    expect(localMediaFileName("", "audio/webm", new Date(Date.UTC(2026, 2, 7, 3, 35)))).toBe("FieldRepository_2026-03-07_0905_Recording.webm");
  });
});
