import { expect, test } from "@playwright/test";

import { REAUTH_STATE_PREFIX, callbackTarget, type PendingSignIn } from "@/lib/oidcSignIn";
import { PROOF_LIFETIME_MS, carriedProof, googleProof, oidcProof, proofIsFresh } from "@/lib/providerReauth";

test("a confirmation is used for under five minutes, then asked for again", () => {
  const proof = googleProof("id-token", 1_000);
  expect(proof.fields).toEqual({ googleIdToken: "id-token" });
  expect(proofIsFresh(proof, 1_000 + PROOF_LIFETIME_MS - 1)).toBe(true);
  expect(proofIsFresh(proof, 1_000 + PROOF_LIFETIME_MS)).toBe(false);
  expect(proofIsFresh(null, 1_000)).toBe(false);
  expect(PROOF_LIFETIME_MS).toBeLessThan(5 * 60 * 1000);
});

test("a Microsoft or Yahoo confirmation is the sign-in body, unredeemed", () => {
  const pending: PendingSignIn = {
    provider: "YAHOO",
    state: `${REAUTH_STATE_PREFIX}abc`,
    codeVerifier: "v".repeat(64),
    rawNonce: "n".repeat(43),
    redirectUri: "https://portal.example.org/login/callback",
    agreedAt: null,
    startedAt: 0
  };
  const proof = oidcProof(pending, "the-code", 5);
  expect(proof.provider).toBe("YAHOO");
  expect(proof.fields).toEqual({
    oidcProvider: "YAHOO",
    oidcCode: "the-code",
    oidcCodeVerifier: "v".repeat(64),
    oidcRedirectUri: "https://portal.example.org/login/callback",
    oidcNonce: "n".repeat(43)
  });
});

test("a re-run sign-in comes back to Settings in the fragment, never to the sign-in page", () => {
  const target = callbackTarget(new URLSearchParams(`code=abc&state=${REAUTH_STATE_PREFIX}s1&session_state=z`));
  expect(target.startsWith("/settings#oidc=")).toBe(true);
  expect(decodeURIComponent(target.split("#oidc=")[1])).toBe(`code=abc&state=${REAUTH_STATE_PREFIX}s1`);
  expect(callbackTarget(new URLSearchParams("code=abc&state=web.s1")).startsWith("/login#oidc=")).toBe(true);
});

test("a wrong code keeps the confirmation: what the server handed back replaces the spent answer", () => {
  const pending = { provider: "MICROSOFT", state: "reauth.x", codeVerifier: "v".repeat(64), nonce: "n".repeat(20), redirectUri: "https://x.test/login/callback" } as unknown as PendingSignIn;
  const first = oidcProof(pending, "the-code", 1_000);
  const next = carriedProof(first, "stand-in");
  expect(next.fields).toEqual({ providerProof: "stand-in" });
  expect(next.provider).toBe("MICROSOFT");
  expect(next.obtainedAt).toBe(1_000);
  expect(proofIsFresh(next, 1_000 + PROOF_LIFETIME_MS)).toBe(false);
});
