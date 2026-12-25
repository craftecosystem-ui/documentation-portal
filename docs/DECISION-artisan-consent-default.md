# Artisan and workshop consent: ticked by default

> ## OWNER DECISION, 2026-12-22
>
> In both portals, every consent box starts ticked: the users' consent to usage analytics, and the
> artisans' consent too. Everyone's consent is taken by default.
>
> This extends the 2026-10-19 rule (consent is assumed by default and can be revoked) from sending
> recordings to every artisan and workshop consent control in both portals, on the web and on
> Android, and to sharing an artisan with the other portal. The users' usage-analytics half is in
> `DECISION-usage-consent-default.md` (designer portal). This page is identical in both portals but
> for the tests its last paragraph names.

## The rule

- Every artisan and workshop consent control starts ticked: "Recordings may be transcribed", the
  questionnaire consent notice, the workshop dictation switch, "Share with the Designer Portal"
  (Field Repository) and the cross-portal agreement checkbox (designer portal).
- Anything nobody answered counts as agreed until somebody records a refusal or withdraws it.
- Refusing stays one tap, and a refusal stops every send and every share at once.
- Who may be sent does not change. `ledger.decide`, `ledger.state_for` and `consent.verdict_for`
  are untouched: an artisan with no row was already sent, and is still sent.

## How an answer is recorded

The one `Consent` ledger (`backend/app/transcription/ledger.py`, shared) gains two bases:

| Basis | Meaning | Written? |
|---|---|---|
| `PRETICKED_UNCHANGED` | A box the person left ticked was saved | Yes, and only as `GRANTED`, never for a `RECORDING`, and only when nothing is on file for that subject and purpose |
| `UNASKED_DEFAULT` | Nobody was asked | Never. `ledger.basis_of(None)` reports it for a subject with no row |

`ledger.append` refuses `UNASKED_DEFAULT`, refuses a pre-ticked refusal, refuses a pre-ticked
recording (a recording's own grant outranks its artisans' refusals), and returns `None` without
writing when an answer is already on file. Its moment is taken before that check, so a refusal saved
in the same instant is still the newer row. A pre-ticked grant never re-queues held recordings.

`VERBAL_RECORDED`, `VERBAL_WITNESSED`, `SIGNED_FORM` and `OWNER_ATTESTATION` stay the active bases.
Flipping a switch is an active answer and is sent as `VERBAL_RECORDED`.

## Where each answer is written

| Moment | Request | Ledger row |
|---|---|---|
| A new artisan saved with the switches untouched | `POST /artisans` with `consents: [{purpose, state, basis}]`, at most one per purpose | `ARTISAN`, `PRETICKED_UNCHANGED` (or `VERBAL_RECORDED` and the state chosen when a switch was touched), in the same transaction as the artisan |
| OK on the questionnaire consent notice | `POST /artisans/{id}/consent`, `basis: PRETICKED_UNCHANGED` | Written only when nothing is on file |
| A switch flipped on an artisan | `POST /artisans/{id}/consent` | `VERBAL_RECORDED` |
| Field Repository sharing switch | `PUT /cross-portal/artisans/{id}/consent`, optional `basis` | `ArtisanSharingConsent` upsert and an `ARTISAN` / `CROSS_PORTAL_SHARING` row; a refusal also removes the links |
| Designer portal link to a Field Repository record | `POST /cross-portal/artisans/{id}/link`, optional `basis` | `ARTISAN` / `CROSS_PORTAL_SHARING`, `GRANTED` |
| Workshop dictation switch | the stage save, unchanged | `WORKSHOP` / `EXTERNAL_PROCESSING`, `VERBAL_RECORDED` |

The designer portal's `POST /artisans/{id}/consent` now takes the shared `ConsentPost` body, as the
Field Repository's does, so it honours `purpose` and `basis`; `GET` takes `?purpose=`. Both answer
`basis`, which is `UNASKED_DEFAULT` when nobody answered. `state` keeps its stored value
(`NOT_RECORDED` when nobody answered), so installed builds keep reading "On by default" and the
questionnaire keeps showing its consent notice. The cross-portal lookup and link take `consent`
true by default; an explicit `false` still refuses.

The workshop has no untouched save: its switch is on until somebody switches it off, and its
stored `NOT_RECORDED` reads as the default.

## Sharing with the other portal (Field Repository)

Every reader of `ArtisanSharingConsent` now refuses only on `granted = false`
(`services/sharing_consent.py`): the peer lookup, match, refresh, link and card resolve, the
search index and the peer search scope, unified search, and the merge plan. An artisan with no row
is shareable. The Aadhaar lookup now finds the artisan by its fingerprint column instead of reading
every consenting artisan. `GET /cross-portal/artisans/{id}/consent` answers `granted: true` and
`basis: UNASKED_DEFAULT` for nobody answered.

A refusal outranks a pre-ticked box. In the Design Prototype Workshop, linking an artisan whose
recorded sharing answer is a refusal needs an explicit tick: a pre-ticked link answers 409 before
anything reaches the Field Repository, and the link box starts unticked. Recording a sharing refusal
removes the link on both sides, a refresh of a refused artisan removes it too, and the peer duplicate
scan leaves refused artisans out. In the Field Repository the answer, its ledger row and the link
removal are written in one transaction.

## After a processing refusal

When an artisan refuses (or withdraws) external processing, a recording's own consent is refused, or
a design workshop's dictation consent is refused, `services/consent_refusal_effects.py` takes back
what machines made from the recordings that may no longer be sent: Ask-the-archive answers that drew
on them are deleted, machine theme suggestions on them are deleted whether pending or rejected (tags a
person accepted or wrote stay), and field-visit reports that cited them lose
their sections and go back in the queue, so they are made again from what may still be sent before
anyone can open them. It runs on every refusal, so repeating one repairs a partial run.

## Exports

The data report's "Consent" rows say `Granted · Default (not asked)` for a purpose nobody answered,
and `Pre-ticked, unchanged` for a box left ticked. The Consent ledger sheet labels both bases the same
way. A figure can tell default grants from active ones by basis.

## What a release does on production

1. Field Repository, after the deploy: `python -m scripts.search_reindex` on the box, so artisans
   and their records with no sharing answer become shareable in search.
2. Field Repository, on the box, from the backend directory:
   `python -m scripts.copy_sharing_consent_to_ledger --allow-host <db host>` (dry run and report),
   then `--apply` with the approved report. It copies every
   `ArtisanSharingConsent` answer into the ledger, so exports show earlier sharing answers instead of
   the default.

## How this document is kept true

The rule is enforced in `ledger.py` and `sharing_consent.py` and held by
`backend/tests/test_consent_ledger.py`; the refusal effects module is shared with the Design
Prototype Workshop and held by one database test there. Change this page in both portals together.
