"use client";

import { useState } from "react";

import { qs } from "@/lib/questionnaire/qs";
import type { PortalWorkshop } from "@/lib/questionnairePortal";

export type StateAndDistrict = { state: string; district: string };

function unlike(mine: string, theirs: string): boolean {
  return mine !== "" && theirs !== "" && mine.toLowerCase() !== theirs.toLowerCase();
}

function line({ state, district }: StateAndDistrict): string {
  return [district, state].filter(Boolean).join(", ");
}

export function addressMismatch(here: StateAndDistrict, workshop: PortalWorkshop | null): { key: string; sentence: string; theirs: StateAndDistrict } | null {
  if (!workshop) return null;
  const mine = { state: here.state.trim(), district: here.district.trim() };
  const theirs = { state: (workshop.state ?? "").trim(), district: (workshop.district ?? "").trim() };
  if (!unlike(mine.state, theirs.state) && !unlike(mine.district, theirs.district)) return null;
  return {
    key: JSON.stringify([workshop.id, mine, theirs]),
    sentence: qs("addressDiffers", { here: line(mine), workshop: workshop.title.trim(), there: line(theirs) }),
    theirs
  };
}

export function AddressMismatch({
  here,
  workshop,
  onTake
}: {
  here: StateAndDistrict;
  workshop: PortalWorkshop | null;
  onTake: (theirs: StateAndDistrict) => void;
}) {
  const [kept, setKept] = useState<string | null>(null);
  const found = addressMismatch(here, workshop);
  const shown = found && found.key !== kept ? found : null;
  return (
    <div role="status" data-address-watch>
      {shown ? (
        <div className="grid gap-2 rounded-md bg-amber-100 px-3 py-2 text-sm text-amber-800 dark:bg-amber-900/40 dark:text-amber-100" data-address-differs>
          <p>{shown.sentence}</p>
          <div className="flex flex-wrap gap-2">
            <button type="button" className="field-button-secondary" onClick={() => onTake(shown.theirs)}>
              {qs("addressTake")}
            </button>
            <button type="button" className="field-button-secondary" onClick={() => setKept(shown.key)}>
              {qs("addressKeep")}
            </button>
          </div>
        </div>
      ) : null}
    </div>
  );
}
