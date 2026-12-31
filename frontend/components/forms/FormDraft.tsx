"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { FilePen } from "lucide-react";

import { useAuth } from "@/components/AuthProvider";
import { ButtonRow } from "@/components/ui/ButtonRow";
import {
  deleteDraft,
  draftOfferSentence,
  draftSaveDelay,
  draftStoreKey,
  dropOffer,
  forgetDraft,
  openWithDrafts,
  readWaitingDrafts,
  takeDraft,
  writeDraft,
  type DraftsOnForm,
  type FormDraftRecord
} from "@/lib/formDrafts";

export function draftFingerprint(fields: Record<string, unknown>): string {
  return JSON.stringify(fields, (_key, value) =>
    typeof File !== "undefined" && value instanceof File ? `file:${value.name}:${value.size}:${value.lastModified}` : value
  );
}

type DraftHead = Pick<FormDraftRecord, "account" | "formKind" | "label" | "parentId" | "parentLabel">;

function draftRecord(head: DraftHead, recordKey: string, fields: Record<string, unknown>): FormDraftRecord {
  return { ...head, recordKey, fields, key: draftStoreKey(head.account, head.formKind, recordKey), savedAt: new Date().toISOString() };
}

export type FormDraftHandle = {
  offers: FormDraftRecord[];
  take: (offer: FormDraftRecord) => void;
  discard: (offer: FormDraftRecord) => void;
  clear: () => void;
};

export function useFormDraft({
  kind,
  recordId,
  parentId = null,
  parentLabel = null,
  dirty,
  fields,
  label,
  collect,
  onRestore
}: {
  kind: string;
  recordId: string | null;
  parentId?: string | null;
  parentLabel?: string | null;
  dirty: boolean;
  fields: Record<string, unknown>;
  label: string;
  collect?: () => Record<string, unknown>;
  onRestore: (fields: Record<string, unknown>) => void;
}): FormDraftHandle {
  const { user } = useAuth();
  const account = user?.id ?? "signed-out";
  const held = useRef<DraftsOnForm | null>(null);
  const generation = useRef(0);
  const [offers, setOffers] = useState<FormDraftRecord[]>([]);
  const [ready, setReady] = useState(false);
  const restoreRef = useRef(onRestore);
  const collectRef = useRef(collect);
  useEffect(() => {
    restoreRef.current = onRestore;
    collectRef.current = collect;
  });

  useEffect(() => {
    let live = true;
    held.current = null;
    setOffers([]);
    setReady(false);
    const arrive = (waiting: FormDraftRecord[] | null) => {
      if (!live) return;
      held.current = openWithDrafts(recordId, parentId, waiting);
      setOffers(held.current.offers);
      setReady(true);
    };
    readWaitingDrafts(account, kind, recordId, parentId)
      .then(arrive)
      .catch(() => arrive(null));
    return () => {
      live = false;
    };
  }, [account, kind, recordId, parentId]);

  const fingerprint = draftFingerprint(fields);
  const fieldsRef = useRef(fields);
  const clearedAt = useRef<string | null>(null);
  const unsavedSince = useRef<number | null>(null);
  const headRef = useRef<DraftHead>({ account, formKind: kind, label, parentId, parentLabel });
  const dirtyRef = useRef(dirty);
  useEffect(() => {
    fieldsRef.current = fields;
    headRef.current = { account, formKind: kind, label, parentId, parentLabel };
    dirtyRef.current = dirty;
  });
  const snapshot = useCallback(
    (recordKey: string) => draftRecord(headRef.current, recordKey, { ...(collectRef.current?.() ?? {}), ...fieldsRef.current }),
    []
  );
  useEffect(() => {
    if (!ready || !dirty || fingerprint === clearedAt.current) {
      unsavedSince.current = null;
      return;
    }
    const mine = generation.current;
    const since = unsavedSince.current ?? Date.now();
    unsavedSince.current = since;
    const timer = window.setTimeout(() => {
      unsavedSince.current = null;
      if (mine !== generation.current || !held.current) return;
      void writeDraft(snapshot(held.current.recordKey)).catch(() => undefined);
    }, draftSaveDelay(since, Date.now()));
    return () => window.clearTimeout(timer);
  }, [ready, dirty, fingerprint, account, kind, label, parentId, parentLabel, snapshot]);

  const take = useCallback((offer: FormDraftRecord) => {
    if (!held.current) return;
    const touched = dirtyRef.current && draftFingerprint(fieldsRef.current) !== clearedAt.current;
    const typed = touched ? snapshot(held.current.recordKey) : null;
    if (typed) void writeDraft(typed).catch(() => undefined);
    generation.current += 1;
    held.current = takeDraft(held.current, offer, typed);
    restoreRef.current(offer.fields);
    setOffers(held.current.offers);
  }, [snapshot]);

  const discard = useCallback(
    (offer: FormDraftRecord) => {
      if (!held.current) return;
      void deleteDraft(account, kind, offer.recordKey).catch(() => undefined);
      held.current = dropOffer(held.current, offer);
      setOffers(held.current.offers);
    },
    [account, kind]
  );

  const clear = useCallback(() => {
    generation.current += 1;
    clearedAt.current = draftFingerprint(fieldsRef.current);
    if (!held.current) return;
    void deleteDraft(account, kind, held.current.recordKey).catch(() => undefined);
    held.current = forgetDraft(held.current, recordId, parentId);
  }, [account, kind, recordId, parentId]);

  return { offers, take, discard, clear };
}

export function DraftOfferCard({ draft }: { draft: FormDraftHandle }) {
  return draft.offers.map((offer) => (
    <DraftOffer key={offer.recordKey} offer={offer} onContinue={() => draft.take(offer)} onDiscard={() => draft.discard(offer)} />
  ));
}

function DraftOffer({ offer, onContinue, onDiscard }: { offer: FormDraftRecord; onContinue: () => void; onDiscard: () => void }) {
  return (
    <div
      role="status"
      data-testid="draft-offer"
      className="grid gap-2 rounded-md border border-purple-200 bg-purple-50 px-3 py-2.5 text-sm text-purple-950"
    >
      <p className="flex items-start gap-2">
        <FilePen className="mt-0.5 h-4 w-4 shrink-0 text-purple-700" aria-hidden />
        <span>{draftOfferSentence(offer)}</span>
      </p>
      <ButtonRow align="start">
        <button type="button" className="field-button" onClick={onContinue}>
          Continue
        </button>
        <button type="button" className="field-button-secondary" onClick={onDiscard}>
          Discard
        </button>
      </ButtonRow>
    </div>
  );
}
