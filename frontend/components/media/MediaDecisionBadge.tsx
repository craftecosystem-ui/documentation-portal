import { StatusBadge } from "@/components/StatusBadge";

export function MediaDecisionBadge({ status }: { status?: string | null }) {
  if (!status) return null;
  return (
    <span className="mt-1 inline-flex" data-row-ignore>
      <StatusBadge status={status} />
    </span>
  );
}
