import type { ReactNode } from "react";

import { Skeleton } from "@/components/ui/Skeleton";

export function ToggleRowSkeleton({ label, description, className = "" }: { label: string; description?: ReactNode; className?: string }) {
  return (
    <div aria-hidden className={`flex min-h-12 w-full items-center justify-between gap-4 rounded-md px-1 py-2 pointer-coarse:min-h-14 ${className}`}>
      <span className="min-w-0">
        <span className="block text-sm font-medium text-ink-900">{label}</span>
        {description ? <span className="mt-0.5 block text-xs leading-5 text-ink-500">{description}</span> : null}
      </span>
      <Skeleton className="h-7 w-12 shrink-0" />
    </div>
  );
}
