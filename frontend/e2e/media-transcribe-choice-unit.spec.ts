import { expect, test } from "@playwright/test";

import { transcribeFlagsFor, withTranscribeFlags, type OutboxMediaBatch } from "@/lib/offline";
import {
  TRANSCRIPTION_REQUEST,
  lockedByPolicy,
  processingFor,
  resetUploadChoicesForTests,
  setTranscribeChoice,
  setTranscribeChoices,
  transcribableKind,
  transcribeChoice,
  transcribeFlags,
  wantsTranscription
} from "@/lib/transcript/uploadChoice";

const file = (name: string, type: string, size = 10, lastModified = 1_700_000_000_000) =>
  new File([new Uint8Array(size)], name, { type, lastModified });

test.beforeEach(() => resetUploadChoicesForTests());

test("@qf:F2 only audio and video get a box, it starts off, and only a ticked file asks for transcription", () => {
  const audio = file("talk.m4a", "audio/mp4");
  const video = file("demo.mp4", "video/mp4", 20);
  const photo = file("pot.jpg", "image/jpeg", 30);
  expect(transcribableKind(audio)).toBe("AUDIO");
  expect(transcribableKind(video)).toBe("VIDEO");
  expect(transcribableKind(photo)).toBeNull();
  expect(transcribeChoice(audio)).toBe(false);
  expect(processingFor(audio, undefined)).toEqual([]);
  expect(processingFor(video, ["MEASUREMENT"])).toEqual(["MEASUREMENT"]);
  setTranscribeChoice(video, true);
  expect(processingFor(video, undefined)).toEqual([TRANSCRIPTION_REQUEST]);
  expect(processingFor(audio, undefined)).toEqual([]);
  setTranscribeChoice(photo, true);
  expect(processingFor(photo, undefined)).toEqual([]);
});

test("@qf:F2 a renamed copy of a ticked file keeps its choice", () => {
  const original = file("VID_0001.mp4", "video/mp4", 44);
  setTranscribeChoice(original, true);
  const renamed = new File([original], "Workshop_Video_1.mp4", { type: original.type, lastModified: original.lastModified });
  expect(wantsTranscription(renamed, null)).toBe(true);
});

test("@qf:F3 Transcribe and translate all ticks every file, and a box can be changed after it", () => {
  const files = [file("a.m4a", "audio/mp4", 1), file("b.mp4", "video/mp4", 2), file("c.pdf", "application/pdf", 3)];
  setTranscribeChoices(files, true);
  expect(transcribeFlags(files)).toEqual([true, true, false]);
  setTranscribeChoice(files[0], false);
  expect(transcribeFlags(files)).toEqual([false, true, false]);
});

test("@qf:F4 an admin's auto switch ticks and locks the kind it names, whatever the box says", () => {
  const audio = file("a.m4a", "audio/mp4", 5);
  const video = file("b.mp4", "video/mp4", 6);
  const policy = { autoTranscribeVideo: true, autoTranscribeAudio: false };
  expect(lockedByPolicy("VIDEO", policy)).toBe(true);
  expect(lockedByPolicy("AUDIO", policy)).toBe(false);
  expect(wantsTranscription(video, policy)).toBe(true);
  expect(wantsTranscription(audio, policy)).toBe(false);
});

test("@qf:F6 a queued upload carries each file's choice and replays it, even after the batch is narrowed", () => {
  const audio = file("a.m4a", "audio/mp4", 7);
  const video = file("b.mp4", "video/mp4", 8);
  const photo = file("c.jpg", "image/jpeg", 9);
  setTranscribeChoice(video, true);
  const queued = withTranscribeFlags({ files: [audio, video, photo], linkedRecordType: "product" } as OutboxMediaBatch);
  expect(queued.transcribe).toEqual([false, true, false]);
  resetUploadChoicesForTests();
  expect(transcribeFlagsFor(queued, [video, photo])).toEqual([true, false]);
  expect(processingFor(video, undefined, { flag: transcribeFlagsFor(queued, [video])[0] })).toEqual([TRANSCRIPTION_REQUEST]);
  expect(processingFor(audio, undefined, { flag: transcribeFlagsFor(queued, [audio])[0] })).toEqual([]);
  const kept = withTranscribeFlags({ files: [audio], linkedRecordType: "product", transcribe: [true] } as OutboxMediaBatch);
  expect(kept.transcribe).toEqual([true]);
});

test("@qf:F7 a questionnaire take shows no box and is queued for transcription", () => {
  const take = file("take.webm", "audio/webm", 11);
  expect(transcribeChoice(take)).toBe(false);
  expect(processingFor(take, undefined, { always: true })).toEqual([TRANSCRIPTION_REQUEST]);
});
