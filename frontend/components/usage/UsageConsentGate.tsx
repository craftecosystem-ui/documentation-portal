"use client";

import Link from "next/link";
import { useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import { ShieldCheck } from "lucide-react";

import { useAuth } from "@/components/AuthProvider";
import { FieldDialog } from "@/components/dialogs/FieldDialog";
import { Button } from "@/components/ui/button";
import { useToast } from "@/components/ui/Toast";
import { UsageConsentDisclosure } from "@/components/usage/UsageConsentNotice";
import {
  loadUsageConsentNotice,
  recordUsageConsent,
  signInAnswer,
  usageConsentGateOf,
  type UsageConsentGate,
  type UsageConsentNotice
} from "@/lib/usage";

export const USAGE_AGREE_BOX_ID = "usage-consent-agree";
const AGREE_HINT_ID = "usage-consent-agree-hint";
const HANDOFF_KEY = "usage.consent.handoff";

const noSubscription = () => () => {};

const HINTS = {
  "sign-in": "The box starts ticked. Untick it to decline; you can sign in either way. Withdraw any time in Settings.",
  app: "The box starts ticked. Untick it to decline; you continue either way. Withdraw any time in Settings."
} as const;

export function UsageConsentGateField({
  agreed,
  noticeError,
  onChange,
  place = "sign-in"
}: {
  agreed: boolean;
  noticeError: string | null;
  onChange: (agreed: boolean) => void;
  place?: keyof typeof HINTS;
}) {
  const live = useSyncExternalStore(noSubscription, () => true, () => false);

  return (
    <div className="grid gap-1">
      <div className="flex items-center gap-2.5">
        <input
          id={USAGE_AGREE_BOX_ID}
          type="checkbox"
          checked={agreed}
          disabled={!live}
          onChange={(event) => onChange(event.target.checked)}
          aria-describedby={AGREE_HINT_ID}
          className="h-4 w-4 shrink-0 rounded border-line-200 [accent-color:oklch(0.47_0.198_305)]"
        />
        <label htmlFor={USAGE_AGREE_BOX_ID} className="min-w-0 text-sm leading-6 text-ink-900">
          I agree to usage recording
        </label>
      </div>

      <Link
        href="/terms"
        target="_blank"
        rel="noopener noreferrer"
        className="w-fit text-sm font-medium leading-6 text-purple-700 dark:text-purple-300 underline underline-offset-2 hover:text-purple-800 dark:hover:text-purple-200"
      >
        Terms and conditions
      </Link>

      <p id={AGREE_HINT_ID} role="status" aria-live="polite" className="text-xs leading-5 text-ink-500">
        {noticeError ? "Your answer can't be saved right now. You'll be asked again." : HINTS[place]}
      </p>
    </div>
  );
}

export function UsageStandingRefusal({ gate, onContinue }: { gate: UsageConsentGate; onContinue: () => void }) {
  return (
    <div role="status" className="grid gap-2 rounded-md border border-line-200 bg-surface-50 p-4 text-sm leading-6">
      <p className="font-display text-base font-bold text-ink-900">Your earlier answer stands</p>
      <p className="text-ink-700">{gate.reason}</p>
      <p className="text-ink-700">You can change it in Settings.</p>
      <Button type="button" size="auth" onClick={onContinue} className="mt-1 w-full font-display text-base font-bold">
        Continue
      </Button>
    </div>
  );
}

type Choice = { agreed: boolean; touchedAt: string | null };

function readHandOff(): Choice | null {
  try {
    const raw = window.sessionStorage.getItem(HANDOFF_KEY);
    window.sessionStorage.removeItem(HANDOFF_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<Choice>;
    if (typeof parsed.agreed !== "boolean") return null;
    return { agreed: parsed.agreed, touchedAt: typeof parsed.touchedAt === "string" ? parsed.touchedAt : null };
  } catch {
    return null;
  }
}

function writeHandOff(choice: Choice) {
  try {
    window.sessionStorage.setItem(HANDOFF_KEY, JSON.stringify(choice));
  } catch {
    return;
  }
}

export type UsageSignInConsent = {
  notice: UsageConsentNotice | null;
  noticeError: string | null;
  noticeSettled: boolean;
  agreed: boolean;
  choose: (agreed: boolean) => void;
  handOff: () => string | null;
  resume: (pendingTouchedAt: string | null) => void;
  settle: (account: unknown) => Promise<UsageConsentGate | null>;
};

export function useUsageSignInConsent(): UsageSignInConsent {
  const { refreshMe } = useAuth();
  const { toast } = useToast();
  const [notice, setNotice] = useState<UsageConsentNotice | null>(null);
  const [noticeError, setNoticeError] = useState<string | null>(null);
  const [agreed, setAgreed] = useState(true);
  const choice = useRef<Choice>({ agreed: true, touchedAt: null });
  const noticeLoad = useRef<Promise<UsageConsentNotice | null> | null>(null);

  useEffect(() => {
    let cancelled = false;
    const load = loadUsageConsentNotice();
    noticeLoad.current = load.catch(() => null);
    load
      .then((result) => {
        if (!cancelled) setNotice(result);
      })
      .catch((err) => {
        if (cancelled) return;
        setNoticeError(err instanceof Error ? err.message : "The recording notice could not be loaded.");
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const choose = useCallback((next: boolean) => {
    choice.current = { agreed: next, touchedAt: new Date().toISOString() };
    setAgreed(next);
  }, []);

  const handOff = useCallback(() => {
    writeHandOff(choice.current);
    return choice.current.agreed ? choice.current.touchedAt : null;
  }, []);

  const resume = useCallback((pendingTouchedAt: string | null) => {
    const handed = readHandOff();
    choice.current = handed ?? { agreed: true, touchedAt: pendingTouchedAt };
    setAgreed(choice.current.agreed);
  }, []);

  const settle = useCallback(
    async (account: unknown): Promise<UsageConsentGate | null> => {
      const gate = usageConsentGateOf(account);
      if (!gate) return null;
      const answer = signInAnswer(choice.current.agreed, choice.current.touchedAt);
      if (answer.basis === "PRETICKED_UNCHANGED" && !gate.required) return gate.state === "REFUSED" ? gate : null;
      const shown = notice ?? (await noticeLoad.current) ?? (await loadUsageConsentNotice().catch(() => null));
      const saved =
        shown !== null &&
        (await recordUsageConsent({ ...answer, noticeVersion: shown.version }).then(
          () => true,
          () => false
        ));
      if (!saved) {
        toast({
          title: "Your answer could not be saved",
          description: gate.required
            ? "You are signed in. You'll be asked again, and Settings can answer it at any time."
            : "You are signed in. Settings can answer it at any time.",
          tone: "error"
        });
        return null;
      }
      await refreshMe().catch(() => undefined);
      return null;
    },
    [notice, refreshMe, toast]
  );

  return useMemo(
    () => ({
      notice,
      noticeError,
      noticeSettled: notice !== null || noticeError !== null,
      agreed,
      choose,
      handOff,
      resume,
      settle
    }),
    [agreed, choose, handOff, notice, noticeError, resume, settle]
  );
}

function UsageConsentDialog({ gate }: { gate: UsageConsentGate }) {
  const { user } = useAuth();
  const consent = useUsageSignInConsent();
  const [busy, setBusy] = useState(false);
  const [skipped, setSkipped] = useState(false);

  if (skipped || consent.noticeError || !consent.notice) return null;

  async function answer() {
    setBusy(true);
    try {
      await consent.settle(user);
    } finally {
      setBusy(false);
      setSkipped(true);
    }
  }

  return (
    <FieldDialog
      open
      onClose={() => undefined}
      dismissible={false}
      busy={busy}
      icon={<ShieldCheck className="h-5 w-5" aria-hidden />}
      title={consent.notice.title}
      description={gate.reason}
      footer={
        <button type="button" className="field-button" onClick={() => void answer()} disabled={busy}>
          {busy ? "Saving…" : consent.agreed ? "Agree and continue" : "Decline and continue"}
        </button>
      }
    >
      <div className="grid gap-4">
        <UsageConsentDisclosure notice={consent.notice} />
        <UsageConsentGateField agreed={consent.agreed} noticeError={null} onChange={consent.choose} place="app" />
      </div>
    </FieldDialog>
  );
}

export function UsageConsentPrompt() {
  const { user } = useAuth();
  const gate = usageConsentGateOf(user);
  if (!gate?.required) return null;
  return <UsageConsentDialog gate={gate} />;
}
