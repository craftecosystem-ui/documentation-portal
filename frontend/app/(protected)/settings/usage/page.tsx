"use client";

import { Activity } from "lucide-react";

import { adminChromeVisible, useAdminView } from "@/components/AdminViewProvider";
import { useAuth } from "@/components/AuthProvider";
import { PageHeader } from "@/components/PageHeader";
import { UsageConsentCard } from "@/components/usage/UsageConsentCard";
import { UsageDashboard } from "@/components/usage/UsageDashboard";
import { isAdmin, isMasterAdmin } from "@/lib/permissions";

export default function UsagePage() {
  const { user, loading } = useAuth();
  const { adminMode } = useAdminView();
  const admin = isAdmin(user) && adminChromeVisible(user, adminMode);

  return (
    <>
      <PageHeader
        title="Usage"
        description={admin ? "Your recording answer, and screen usage, speed and errors." : "Your recording answer and record."}
        icon={<Activity className="h-5 w-5" aria-hidden />}
      />
      {loading ? (
        <section className="panel p-6 text-sm text-ink-500">Loading…</section>
      ) : (
        <div className="grid min-w-0 grid-cols-[minmax(0,1fr)] gap-6">
          <UsageConsentCard />
          {admin ? (
            <section className="grid min-w-0 grid-cols-[minmax(0,1fr)] gap-4" aria-labelledby="usage-everyone">
              <div>
                <h2 id="usage-everyone" className="font-display text-lg font-bold text-ink-900">
                  Everyone&apos;s usage
                </h2>
                <p className="text-sm text-ink-500">Anonymous totals. Admins only.</p>
              </div>
              <UsageDashboard canReadOneAccount={isMasterAdmin(user)} />
            </section>
          ) : null}
        </div>
      )}
    </>
  );
}
