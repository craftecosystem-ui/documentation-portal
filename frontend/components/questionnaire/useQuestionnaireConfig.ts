"use client";

import { useEffect, useState } from "react";

import { ApiError } from "@/lib/api";
import { CONFIG_FALLBACK, questionnaireApi, type QuestionnaireConfig } from "@/lib/questionnaire/api";

let cached: QuestionnaireConfig | null = null;
let inflight: Promise<QuestionnaireConfig> | null = null;
const TRY_AGAIN_MS = [500, 2000];

function refused(error: unknown): boolean {
  return error instanceof ApiError && error.status >= 400 && error.status < 500 && error.status !== 429;
}

async function ask(): Promise<QuestionnaireConfig> {
  for (let attempt = 0; ; attempt += 1) {
    try {
      cached = { ...CONFIG_FALLBACK, ...(await questionnaireApi.config()) };
      return cached;
    } catch (error) {
      if (refused(error)) return CONFIG_FALLBACK;
      if (attempt >= TRY_AGAIN_MS.length || navigator.onLine === false) return { ...CONFIG_FALLBACK, v2Enabled: true };
      await new Promise((done) => setTimeout(done, TRY_AGAIN_MS[attempt]));
    }
  }
}

export function loadQuestionnaireConfig(): Promise<QuestionnaireConfig> {
  if (cached) return Promise.resolve(cached);
  inflight ??= ask().finally(() => {
    inflight = null;
  });
  return inflight;
}

export function useQuestionnaireConfig(): QuestionnaireConfig | null {
  const [config, setConfig] = useState<QuestionnaireConfig | null>(cached);
  useEffect(() => {
    if (cached) {
      const known = cached;
      setConfig((current) => current ?? known);
      return;
    }
    let cancelled = false;
    void loadQuestionnaireConfig().then((value) => {
      if (!cancelled) setConfig(value);
    });
    return () => {
      cancelled = true;
    };
  }, []);
  return config;
}
