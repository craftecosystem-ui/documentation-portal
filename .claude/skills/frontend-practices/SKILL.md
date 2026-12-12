---
name: frontend-practices
description: Practices for the Next.js web client of documentation-portal (FieldRepository) - where components, hooks and lib code go, reuse and promotion, state, data access through the one API client, types against the backend, forms, accessibility, performance, dependencies, parity with Android and with the other portal, and the Vercel deploy. Load whenever creating or changing any file under frontend/ (.tsx, .ts, .css, config), adding a page, component, hook, form, table or chart, or connecting the UI to an API - even for a one-line fix. Read engineering-practices first; then field-repo-frontend for how every screen looks and behaves, animation included.
---

# Frontend practices (Next.js on Vercel)

Read `engineering-practices` first; this skill applies its rules to the web client. It says how
web code is organised and kept healthy. It does not say how a screen looks: that is
`field-repo-frontend`, and nothing here repeats it.

| For | Read |
|---|---|
| The house rules this applies | `engineering-practices` |
| Layout, shared homes, commands, CI jobs | `../engineering-practices/references/project-bindings.md` |
| Tokens, theming, navigation, every UI primitive, form and screen conventions, copy, the trap index | `field-repo-frontend` |
| Animation, the motion vocabulary, reduced motion and the one GSAP timeline | the motion sections of `field-repo-frontend` (designer-portal also has `motion` and `gsap` skills; this repository does not) |
| File, export and download names | `naming` |
| Client-side security questions | `security-audit` |
| Any test | `testing-practices` |
| The Vercel project and its environment | `docs/DEPLOYMENT_VERCEL.md` |

## Structure

```
frontend/app/               routes only: a page composes components and owns no reusable logic
frontend/app/(protected)/   the signed-in app
frontend/app/api/           the few route handlers that proxy sign-in and session calls
frontend/components/ui/     the generic kit: no domain knowledge
frontend/components/<area>/ domain components grouped by area
frontend/components/*.tsx   app-wide shell pieces and providers
frontend/components/hooks/  hooks used by more than one area
frontend/lib/               the API client, session, permissions, offline outbox, formatters, types
frontend/lib/server/        server-only code
frontend/e2e/               Playwright specs
```

Promotion rule: a component starts in the area that needs it. When a second area needs it, move
it up (`components/ui/` if it knows nothing about the domain) and import it from there in both.
Never copy a component into a second area. Areas do not import from each other's internals.

Logic that is not rendering (a rule, a derivation, a payload builder) is a pure function in
`frontend/lib/`, so Android can mirror it and a shared vector can hold both to it.

## Before creating a component

- Look in `components/ui/` and the primitives section of `field-repo-frontend` first. One control
  per job: extend the existing one through props or composition; never write a sibling.
- Look in the other portal. The same component there is brought over unchanged.
- When you replace a component, delete the old one and update every import in the same change.

## Components

- One component, one job, one file. Past the budget, or when it needs "and" to describe, split.
- Separate what is shown from where the data comes from. Presentational components take data and
  callbacks; pages and hooks fetch and decide.
- Keep props few and typed. One `variant` with named values, not several booleans.
- Derive values while rendering; do not store copies of them in state.
- Every view of remote data handles loading, empty, error and success, and says when a list was
  cut short.
- Mount an app-wide provider once. Never nest a second one.

## State

- Keep state as local as possible; lift it only to the nearest common parent.
- Filters, paging and selection live in the URL, so a screen can be reloaded and shared.
- Context holds only what is global: the session, the theme, the admin view, the workshop scope.
- No state library. Do not add one.
- Guard every fetch against a stale answer (a generation counter, a cancel flag or a signal).

## Data access

- `frontend/lib/api.ts` is the one API client. Components and hooks call its functions; nothing
  else calls `fetch` on the API.
- Types in `frontend/lib/types.ts` mirror the backend's models. `Decimal` arrives as a string.
  Change a type with the backend model, the Android model and the other portal's copy.
- `frontend/lib/permissions.ts` mirrors the backend's role ladder and never invents a rule. The
  server still decides; the client only hides what would be refused.
- A save that can happen with no connection goes through `frontend/lib/offline.ts`. A 409 is a
  conflict to show, never "already saved".
- Failures are sorted in one place into what the person can do about them.
- Media bytes go straight to object storage with a presigned URL, never through the API.

## Styling

Tokens, themes, radii, shadows and the z-index ladder are defined in `frontend/tailwind.config.ts`
and `frontend/app/globals.css`, and `field-repo-frontend` is their reference. Use tokens, never a
raw colour or an invented z-index. Layouts work at phone width with no horizontal scroll. Inline
styles are for values computed at run time only.

## Forms and copy

The form shell, the five form primitives, dirty tracking, the leave guard and error treatments
are in `field-repo-frontend`. Use them; do not hand-roll a control. Copy is concise and matches
Android word for word; button rows follow the one row layout that skill names. Validate on the
client to help; the server validates again.

## Accessibility

Part of building the component, not a later pass: real buttons and links, a label for every
input, full keyboard operation, visible focus, sufficient contrast in both themes, text
alternatives, nothing carried by colour or by motion alone. Honour both reduced-motion paths
(`field-repo-frontend`).

## Parity

- A screen, a field or a wording on the web exists on Android, and the reverse. Ministry and
  admin surfaces are the exception: web-only by design.
- The same screen in the other portal uses the same component, the same props and the same
  words. A shared tree is a copy here: change designer-portal and sync (see the bindings).
- A rule both clients compute is held by one file under `shared/` that both read.

## Security

Treat everything from the network or the user as untrusted: never inject it as raw markup, never
build a URL or a query by string concatenation, keep credentials out of client code and out of
storage a script can read. A `NEXT_PUBLIC_*` value is public; never put a secret in one. Add no
third-party script without recording why.

## Performance

Measure before optimising. Split by route, import heavy libraries dynamically (maps, 3D, the
trace engine, GSAP), virtualise or page long lists, and watch what a protected page ships.
Memoise only a measured hot spot.

## Dependencies and versions

- Add a UI library only when it clearly beats writing the piece, and wrap it behind your own
  component.
- Take the latest release and commit `frontend/package-lock.json`. `npm audit` must stay clean
  at every level; fix forward by upgrading, never by pinning back.
- The Node version is the `engines` field of `frontend/package.json`; CI reads it from there.

## Deploy

The web client is built and published by `.github/workflows/deploy-frontend.yml` after the
backend deploy, never by a manual upload. A green run can publish nothing: confirm the commit the
production alias serves before saying a change is live. The client calls the API directly, so the
backend route must be live before the page that reads it.

## Tests

`testing-practices` decides whether a test is written at all. Never assert on a component's
source text, its copy or its classes.

## Before you call it done

- Did I look for an existing component, here and in the other portal, before creating one?
- Is anything used by two areas now in the shared folder, with the old copy deleted?
- Are fetching and rules outside the presentational components, and requests only in `lib/api.ts`?
- Do remote views handle loading, empty, error, success and a cut-short list?
- Are colours, spacing and layers taken from tokens, and controls from the kit?
- Is every control labelled and usable by keyboard, with both reduced-motion paths honoured?
- Does Android have the same feature and the same words, or is this Ministry or admin work?
- Do `npx tsc --noEmit` and `npx eslint . --max-warnings=0` pass, with no comment added?

## How this skill is kept true

| What | Kept true by |
|---|---|
| Types, lint, the lockfile audit and the unit specs | the `Web typecheck, lint and unit specs` job in `.github/workflows/checks.yml` |
| No comments | `scripts/tools/strip_comments.py --check`, the `Comment stripper` job |
| Request bodies against backend models | the `Every client request body validates against its backend model` job |
| Screens against their approved boards | `.github/workflows/design-fidelity.yml` |
| What is live | `.github/workflows/deploy-frontend.yml`, which checks the bundle the alias serves |

Re-read it when the web client gains a folder, a check is automated, or `field-repo-frontend`
changes a rule this skill points at.
