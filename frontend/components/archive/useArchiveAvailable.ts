"use client";

import { useEffect, useState } from "react";

import { archiveAvailable, archiveKnownAvailable } from "@/lib/archive/api";

export function useArchiveAvailable(enabled = true): boolean | null {
  const [available, setAvailable] = useState<boolean | null>(archiveKnownAvailable);

  useEffect(() => {
    if (!enabled) return;
    let cancelled = false;
    void archiveAvailable().then((yes) => {
      if (!cancelled) setAvailable(yes);
    });
    return () => {
      cancelled = true;
    };
  }, [enabled]);

  return available;
}
