import type { ConsentPurpose } from "@/lib/shared/enums";

export type ArtisanConsentPurpose = Extract<ConsentPurpose, "EXTERNAL_PROCESSING" | "CROSS_PORTAL_SHARING">;

export type ArtisanConsentAnswer = {
  purpose: ArtisanConsentPurpose;
  state: "GRANTED" | "REFUSED";
  basis: "VERBAL_RECORDED" | "PRETICKED_UNCHANGED";
};

export type ConsentChoice = { on: boolean; touched: boolean };

export const PRETICKED: ConsentChoice = { on: true, touched: false };

const PURPOSES: readonly ArtisanConsentPurpose[] = ["EXTERNAL_PROCESSING", "CROSS_PORTAL_SHARING"];

export function consentField(purpose: ArtisanConsentPurpose): string {
  return `consent.${purpose}`;
}

export const ARTISAN_CONSENT_FIELDS: readonly string[] = PURPOSES.map(consentField);

export function chosen(on: boolean): ConsentChoice {
  return { on, touched: true };
}

export function consentEntry(purpose: ArtisanConsentPurpose, choice: ConsentChoice): ArtisanConsentAnswer {
  return {
    purpose,
    state: choice.on ? "GRANTED" : "REFUSED",
    basis: choice.touched ? "VERBAL_RECORDED" : "PRETICKED_UNCHANGED"
  };
}

export function consentFieldValue(choice: ConsentChoice): string {
  return `${choice.on ? "GRANTED" : "REFUSED"}:${choice.touched ? "VERBAL_RECORDED" : "PRETICKED_UNCHANGED"}`;
}

function parsedChoice(value: unknown): ConsentChoice | null {
  if (typeof value !== "string") return null;
  const [state, basis] = value.split(":");
  if (state !== "GRANTED" && state !== "REFUSED") return null;
  if (basis !== "VERBAL_RECORDED" && basis !== "PRETICKED_UNCHANGED") return null;
  return { on: state === "GRANTED", touched: basis === "VERBAL_RECORDED" || state === "REFUSED" };
}

export function restoredChoice(restored: Record<string, string> | undefined, purpose: ArtisanConsentPurpose): ConsentChoice {
  return parsedChoice(restored?.[consentField(purpose)]) ?? PRETICKED;
}

export function withArtisanConsents<T extends object>(body: T, form: FormData): T & { consents?: ArtisanConsentAnswer[] } {
  const consents = PURPOSES.flatMap((purpose) => {
    const choice = parsedChoice(form.get(consentField(purpose)));
    return choice ? [consentEntry(purpose, choice)] : [];
  });
  return consents.length ? { ...body, consents } : body;
}
