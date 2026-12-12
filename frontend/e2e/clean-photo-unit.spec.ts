import { expect, test } from "@playwright/test";

import {
  cleanDerivation,
  cleanedCopyOutboxBatch,
  cleanedCopyUpload
} from "@/lib/cleanPhoto";
import { type CleanPhotoEngineReport } from "@/lib/cleanPhotoEngine";

const REPORT: CleanPhotoEngineReport = {
  method: "CLEAN_PHOTO",
  engineVersion: "1.1.0",
  params: { mode: "AUTO", strength: 1, deblock: true, evenLighting: false, appliedMode: "BILATERAL", effectiveSigma: 6.5 },
  sigmaY_before: 6.5,
  sigmaY_after: 1.25,
  sigmaCb: 2,
  sigmaCr: 1.5,
  blockiness: 1.1,
  deblocked: false,
  flattened: false,
  width: 4032,
  height: 3024
};

test("Save sends the original's id and the engine's report as the provenance, online or through the outbox", () => {
  const derivation = cleanDerivation(REPORT);
  expect(derivation).toEqual(REPORT);
  expect(derivation).not.toBe(REPORT);
  expect(derivation.params).not.toBe(REPORT.params);
  expect(JSON.parse(JSON.stringify(derivation))).toEqual(REPORT);

  const file = new File([new Uint8Array([1])], "copy.jpg", { type: "image/jpeg" });
  const upload = cleanedCopyUpload(
    { id: "orig-1", linkedRecordType: "artisan", linkedRecordId: "art-9", caption: "  Block  " },
    file,
    derivation
  );
  expect(upload).toEqual({
    file,
    linkedRecordType: "artisan",
    linkedRecordId: "art-9",
    caption: "Block",
    derivedFromId: "orig-1",
    derivation
  });
  expect(cleanedCopyOutboxBatch(upload)).toEqual({
    files: [file],
    linkedRecordType: "artisan",
    linkedRecordId: "art-9",
    caption: "Block",
    derivedFromId: "orig-1",
    derivation
  });

  const bare = cleanedCopyUpload({ id: "orig-2" }, file, derivation);
  expect(bare.linkedRecordType).toBe("media");
  expect(bare.linkedRecordId).toBeNull();
  expect("caption" in bare).toBe(false);
});

test("a learned clean keeps its model record in the copy's provenance settings", () => {
  const base = { method: "CLEAN_PHOTO" as const, engineVersion: "1.7.1", params: { mode: "AUTO" } };
  const record = { method: "NAFNET_SIDD_WIDTH32", modelId: "nafnet-sidd-width32-opset17" };
  const learned = cleanDerivation({ ...base, learnedDenoise: record } as unknown as Parameters<typeof cleanDerivation>[0]);
  expect((learned.params as Record<string, unknown>).learnedDenoise).toEqual(record);
  expect(learned).not.toHaveProperty("learnedDenoise");
  expect((cleanDerivation(base as unknown as Parameters<typeof cleanDerivation>[0]).params as Record<string, unknown>).learnedDenoise).toBeUndefined();
});
