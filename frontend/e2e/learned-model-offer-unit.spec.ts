import { expect, test } from "@playwright/test";

import {
  learnedDenoiseProvenance,
  learnedDenoiseRecord,
  learnedEdgeProvenance
} from "@/components/trace/learnedModels";
import { defaultTraceParams } from "@/lib/trace/engine/params";
import { LEARNED } from "@/lib/trace/engine/spec.generated";
const DEFAULT_PARAMS = defaultTraceParams();

test("the provenance names the learned model and its digest, and only when it ran", () => {
  const report = {
    learnedDenoise: {
      method: LEARNED.denoise.method,
      modelId: LEARNED.denoise.modelId,
      fileName: LEARNED.denoise.fileName,
      sha256: LEARNED.denoise.sha256,
      backend: "webgpu"
    }
  };
  expect(learnedDenoiseRecord(report)).toEqual({
    method: "NAFNET_SIDD_WIDTH32",
    modelId: "nafnet-sidd-width32-opset17",
    sha256: LEARNED.denoise.sha256,
    backend: "webgpu"
  });
  expect(learnedDenoiseProvenance(report)).toBe(
    `Learned denoise: NAFNET_SIDD_WIDTH32, nafnet-sidd-width32-opset17, SHA-256 ${LEARNED.denoise.sha256}.`
  );
  expect(learnedDenoiseRecord({ learnedDenoise: null })).toBeNull();
  expect(learnedDenoiseProvenance({})).toBe("");

  const learned = { ...DEFAULT_PARAMS, edge: { ...DEFAULT_PARAMS.edge, engine: "MODEL", modelId: LEARNED.edge.modelId } } as typeof DEFAULT_PARAMS;
  expect(learnedEdgeProvenance({ appliedParams: learned, notes: [] })).toBe(
    ` Edges: Learned edges, teed-biped-5-opset17, SHA-256 ${LEARNED.edge.sha256}.`
  );
  const fellBack = `The edge model "${LEARNED.edge.modelId}" is not installed on this device, so the flow-based FDoG engine ran instead.`;
  expect(learnedEdgeProvenance({ appliedParams: learned, notes: [fellBack] })).toBe("");
  expect(learnedEdgeProvenance({ appliedParams: DEFAULT_PARAMS, notes: [] })).toBe("");
});
