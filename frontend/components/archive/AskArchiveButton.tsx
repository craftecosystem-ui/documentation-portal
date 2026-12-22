"use client";

import { useState } from "react";
import { MessageCircleQuestion } from "lucide-react";

import { AskArchiveSheet } from "@/components/archive/AskArchiveSheet";
import { useArchiveAvailable } from "@/components/archive/useArchiveAvailable";
import { type ArchiveScope } from "@/lib/archive/api";
import { ASK_COPY } from "@/lib/archive/copy";

export function AskArchiveButton({ scope }: { scope: ArchiveScope | null }) {
  const available = useArchiveAvailable();
  const [open, setOpen] = useState(false);

  if (available !== true || !scope) return null;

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
