"use client";

import { useCallback } from "react";

import { useAuth } from "@/components/AuthProvider";
import { useBadges } from "@/components/hooks/useBadges";
import { refreshBadges } from "@/lib/badges";
import { canManageAccessRoster } from "@/lib/permissions";

export type PendingAccessCount = {
  pending: number | null;
  refresh: () => void;
};

export function usePendingAccessCount(): PendingAccessCount {
  const { user } = useAuth();
  const permitted = canManageAccessRoster(user);
  const pending = useBadges(permitted)?.pendingAccess?.pending;

  const refresh = useCallback(() => {
    if (permitted) void refreshBadges({ fresh: true });
  }, [permitted]);

  return { pending: typeof pending === "number" ? pending : null, refresh };
}
