"use client";

import { useEffect, useMemo, useState } from "react";

import { OPTIONS_MAX, scopeOptions, type ScopeOption } from "@/lib/themes/api";

import type { ThemeOption, ThemeSearch } from "./ThemeSelects";

const SEARCH_DELAY_MS = 250;

export function useThemeOptions(kind: string | null, chosen: string): { options: ThemeOption[]; failed: boolean; search: ThemeSearch } {
  const [term, setTerm] = useState("");
  const [items, setItems] = useState<ScopeOption[]>([]);
  const [known, setKnown] = useState<Record<string, ScopeOption>>({});
  const [pending, setPending] = useState(false);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (!kind) {
      setItems([]);
      return;
    }
    let cancelled = false;
    setPending(true);
    const timer = window.setTimeout(() => {
      scopeOptions(kind, term)
        .then((page) => {
          if (cancelled) return;
          setItems(page.items);
          setKnown((current) => ({ ...current, ...Object.fromEntries(page.items.map((item) => [item.id, item])) }));
          setFailed(false);
        })
        .catch(() => {
          if (cancelled) return;
          setItems([]);
          setFailed(true);
        })
        .finally(() => {
          if (!cancelled) setPending(false);
        });
    }, term ? SEARCH_DELAY_MS : 0);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [kind, term]);

  const options = useMemo<ThemeOption[]>(() => {
    const pinned = chosen && !items.some((item) => item.id === chosen) && known[chosen] ? [known[chosen]] : [];
    return [...pinned, ...items].map((item) => ({ value: item.id, label: item.label, hint: item.sub ?? undefined }));
  }, [items, known, chosen]);

  return { options, failed, search: { term, onSearch: setTerm, pending, truncated: items.length >= OPTIONS_MAX } };
}
