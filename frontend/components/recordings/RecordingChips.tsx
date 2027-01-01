import { Link2, Lock } from "lucide-react";

import { LINK_TYPE_LABEL } from "@/components/forms/RecordEntryField";
import { Badge } from "@/components/ui/Badge";
import type { Recording } from "@/lib/recordings/api";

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
