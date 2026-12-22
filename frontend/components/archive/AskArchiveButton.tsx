"use client";

import { useEffect, useState } from "react";
import { MessageCircleQuestion } from "lucide-react";

import { AskArchiveSheet } from "@/components/archive/AskArchiveSheet";
import { archiveAvailable, type ArchiveScope } from "@/lib/archive/api";
import { ASK_COPY } from "@/lib/archive/copy";

export function AskArchiveButton({ scope }: { scope: ArchiveScope | null }) {
  const [available, setAvailable] = useState(false);
  const [open, setOpen] = useState(false);

  useEffect(() => {
    let cancelled = false;
    void archiveAvailable().then((yes) => {
      if (!cancelled) setAvailable(yes);
    });
    return () => {
      cancelled = true;
    };
  }, []);

  if (!available || !scope) return null;

  return (
    <>
      <button type="button" className="field-button-secondary" onClick={() => setOpen(true)}>
        <MessageCircleQuestion className="h-4 w-4" aria-hidden />
        {ASK_COPY.ask}
      </button>
      {open ? <AskArchiveSheet open={open} scope={scope} onClose={() => setOpen(false)} /> : null}
    </>
  );
}
