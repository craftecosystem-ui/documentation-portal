import { expect, test } from "@playwright/test";
import { resetUploadChoicesForTests, setSpokenLanguages, spokenLanguageFor, spokenLanguagesOf, withSpokenLanguage } from "@/lib/transcript/uploadChoice";

const file = (name: string, type: string) => ({ name, type, size: 1000, lastModified: 1 });

test.describe("spoken language choice", () => {

  test("an upload carries the chosen language in its metadata, and only for audio or video", () => {
    resetUploadChoicesForTests();
    const audio = file("take.m4a", "audio/mp4");
    const photo = file("loom.jpg", "image/jpeg");
    setSpokenLanguages([audio, photo], "or");
    expect(spokenLanguageFor(audio)).toBe("or");
    expect(spokenLanguageFor(photo)).toBeNull();
    expect(spokenLanguagesOf([audio, photo])).toEqual(["or", null]);
    expect(withSpokenLanguage(audio, { questionId: "q1" })).toEqual({ questionId: "q1", spokenLanguage: "or" });
    expect(withSpokenLanguage(photo, { questionId: "q1" })).toEqual({ questionId: "q1" });
    setSpokenLanguages([audio], null);
    expect(withSpokenLanguage(audio, undefined)).toBeUndefined();
  });
});
