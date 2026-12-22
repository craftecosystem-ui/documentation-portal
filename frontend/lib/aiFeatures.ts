"use client";

import { useEffect, useState } from "react";

import { apiFetch } from "@/lib/api";

export type AiFeatures = { refine: boolean; transcription: boolean };

const AI_FEATURES_TTL_MS = 60_000;

let known: { value: AiFeatures; at: number } | null = null;
let inFlight: Promise<AiFeatures> | null = null;

function readFeatures(raw: unknown): AiFeatures {
  const body = raw && typeof raw === "object" ? (raw as Record<string, unknown>) : {};
  return { refine: body.refine !== false, transcription: body.transcription !== false };
}

function fresh(): AiFeatures | null {
  return known && Date.now() - known.at < AI_FEATURES_TTL_MS ? known.value : null;
}

export function loadAiFeatures(): Promise<AiFeatures> {
  const cached = fresh();
  if (cached) return Promise.resolve(cached);
  if (inFlight) return inFlight;
  const asking: Promise<AiFeatures> = apiFetch<unknown>("/me/ai-features")
    .then((raw) => {
      const value = readFeatures(raw);
      known = { value, at: Date.now() };
      return value;
    })
    .catch(() => readFeatures(null))
    .finally(() => {
      if (inFlight === asking) inFlight = null;
    });
  inFlight = asking;
  return asking;
}

export function useAiFeatures(): AiFeatures | null {
  const [features, setFeatures] = useState<AiFeatures | null>(fresh);
  useEffect(() => {
    let live = true;
    void loadAiFeatures().then((value) => {
      if (live) setFeatures(value);
    });
    return () => {
      live = false;
    };
  }, []);
  return features;
}
