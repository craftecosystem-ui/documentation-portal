import { Link2, Lock } from "lucide-react";

import { LINK_TYPE_LABEL } from "@/components/forms/RecordEntryField";
import { Badge } from "@/components/ui/Badge";
import type { Recording } from "@/lib/recordings/api";

export const TICK = "h-[18px] w-[18px] accent-purple-700";

export function Problem({ children }: { children: string | null }) {
  if (!children) return null;
  return (
    <p role="alert" className="whitespace-pre-line rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700 [overflow-wrap:anywhere] dark:border-red-900 dark:bg-red-950/40 dark:text-red-200">
      {children}
    </p>
  );
}

const ICON = "mr-1 inline h-3 w-3 align-[-2px]";

export function RecordingChips({ recording }: { recording: Recording }) {
  const { link } = recording;
  return (
    <>
      {recording.private ? (
        <Badge tone="attention">
          <Lock className={ICON} aria-hidden />
          Private
        </Badge>
      ) : null}
      {link ? (
        <Badge>
          <Link2 className={ICON} aria-hidden />
          {LINK_TYPE_LABEL.get(link.type) ?? "Record"}: {link.name}
        </Badge>
      ) : null}
    </>
  );
}
