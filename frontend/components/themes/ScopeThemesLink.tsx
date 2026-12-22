"use client";

import Link from "next/link";
import { Tags } from "lucide-react";

import { useAuth } from "@/components/AuthProvider";
import { canCreateRecords } from "@/lib/permissions";
import { buildQuery } from "@/lib/api";
import type { ThemeScopeKind } from "@/lib/themes/api";

export function ScopeThemesLink({ scope, scopeId, label }: { scope: ThemeScopeKind; scopeId: string; label?: string }) {
  const { user } = useAuth();
  if (!canCreateRecords(user)) return null;
  return (
    <div className="flex justify-center">
      <Link href={`/themes${buildQuery({ scope, scopeId, label })}`} className="field-button-secondary" data-testid="scope-themes">
        <Tags className="h-4 w-4" aria-hidden />
        Themes
      </Link>
    </div>
  );
}
