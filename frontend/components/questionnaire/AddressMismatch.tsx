"use client";

import { useEffect, useState } from "react";

import { qs } from "@/lib/questionnaire/qs";
import type { PortalWorkshop } from "@/lib/questionnairePortal";

export type StateAndDistrict = { state: string; district: string };
export type AddressHere = StateAndDistrict & { village: string; pincode: string };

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

export function standsAlone(here: AddressHere, workshop: PortalWorkshop | null): boolean {
  if (!workshop?.state && !workshop?.district) return false;
  return !here.state.trim() && !here.district.trim() && Boolean(here.village.trim() || here.pincode.trim());
}

export function workshopTown(workshop: Pick<PortalWorkshop, "locality" | "district"> | null | undefined): string {
  return (workshop?.locality ?? "").trim() || (workshop?.district ?? "").trim();
}

export function placeAfterEdit(saved: string, before: StateAndDistrict, now: StateAndDistrict | null, workshop: PortalWorkshop | null): string {
  const town = workshopTown(workshop);
  if (!town || saved.trim() !== town || !now) return saved;
  if (now.state.trim() === before.state.trim() && now.district.trim() === before.district.trim()) return saved;
  return addressMismatch(now, workshop) ? "" : saved;
}

export function AddressWatch({ here, onAddress }: { here: AddressHere; onAddress: (here: AddressHere) => void }) {
  const { state, district, village, pincode } = here;
  useEffect(() => {
    onAddress({ state, district, village, pincode });
  }, [state, district, village, pincode, onAddress]);
  return null;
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
