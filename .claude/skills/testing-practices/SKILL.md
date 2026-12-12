---
name: testing-practices
description: The test policy for designer-portal (DesignWorkshop) and documentation-portal (FieldRepository) - the default is NO new test. Load BEFORE writing, adding, changing, moving, reviewing or deleting any test or test helper in either portal, in any runner - pytest, Playwright specs (unit, browser, e2e, fidelity), JUnit on the JVM, Robolectric, instrumented and emulator tests, parity vectors, golden files, fixtures and factories - and before answering "should this have a test", "add a test for this fix", "raise coverage" or "pin this with a spec". Also load it when a plan, checklist or review comment asks for a test.
---

# Testing practices

Owner rule, 2026-12-12: no test is written unless it is absolutely necessary. This skill is the
whole policy. The other practice skills point here and do not repeat it.

| For | Read |
|---|---|
| The house rules | `engineering-practices` |
| Which CI job runs which suite | `../engineering-practices/references/project-bindings.md` |
| Android test types and tasks | `android-practices` |

## The default is no new test

A change ships without a new test unless every answer below is yes.

1. Would this test's failure mean a real user-visible bug, lost or corrupted data, or a security or
   privacy hole?
2. Does no existing test, at any layer, already fail for that bug?
3. Can it not be covered by adding a case to a test that already exists?

One no, and you write nothing. Say so in the change description in one line: what covers the
behaviour, or why it needs no cover.

## What a test costs

Every test runs on every pull request and every push, in both portals, for as long as it lives.
It costs runner minutes on each run, a wait on each release, and an edit on each refactor that
touches what it reads. A test that cannot fail for a real bug pays all of that and returns
nothing. A suite full of them hides the few tests that matter and trains people to ignore red.

## What may be tested

Only these, and only when nothing covers the case yet:

1. **Security and privacy.** Sign-in, sessions, roles and permissions, two-step verification,
   withheld fields, and the Aadhaar flags staying off by default.
2. **Data integrity.** Migrations, writes, updates and deletes, sync and the offline outbox,
   imports and exports, backups, uploads and media keys.
3. **Contracts.** Request and response bodies between a client and the backend, and the shared
   files both portals hold in parity (the vectors and manifests under `shared/`).
4. **The trace engine.** One conformance set and one parity check (web equals Android). No second
   copy of the same expectations.
5. **Critical journeys.** One happy path and the one failure path that matters, for: sign-in,
   create and edit a record, record and upload media, submit a questionnaire, search, export a
   report, approve as an admin, deploy and health.
6. **A bug that shipped to production.** Exactly one regression test, and only if no existing test
   fails for it.

Design-fidelity board screenshots and the production end-to-end run are owner-mandated. Keep
their coverage of the approved boards and widths; add nothing that repeats a board or a width.

## Never write

- **Source-text assertions.** A test that reads a source file as a string and looks for a
  substring, a regex, an import or a call.
- **Copy and appearance.** Wording, labels, CSS classes, colours, spacing, layout constants,
  animation timings, icon names.
- **Framework and library behaviour.** That React renders, that Compose recomposes, that Pydantic
  validates a type, that Retrofit serialises a field.
- **Trivial code.** Getters, data classes, enum maps, constants, formatters with no branch.
- **Mock-only tests.** A test whose only assertion is that a mock was called.
- **Snapshot tests.**
- **Exhaustive variants.** A parametrised fan-out over every role, every field or every viewport.
  One to three representative cases, chosen at the boundary.
- **The same behaviour at several layers.** Keep the one cheapest test that still catches the real
  bug. A rule the backend enforces is tested in the backend, not again in each client.
- **Internal helpers** already exercised through a public path.
- **Dead, deprecated or about-to-be-deleted code.**
- **A duplicate across the portals.** Shared code is tested once, by its strongest copy, and held
  in parity by its manifest.

## Owner rules are one script, not many specs

No comments, generated names, banned APIs, retired classes and the like are static rules. Each is
enforced by one lint rule or one script that scans the tree (`scripts/tools/strip_comments.py
--check` is the model). Never add a spec per file, per screen or per rule that greps for a
violation. If the script does not cover a new rule, extend the script.

## Before adding a test

1. Search for existing coverage by behaviour, not by file name:
   `codegraph explore "<the behaviour, the route or the function>"`, then the test tree of the
   layer that owns the rule.
2. If a test for the same behaviour exists, extend it: one more case, one more assertion, one more
   row in its vector file. Do not add a file.
3. Pick the cheapest layer that can fail for the bug. In order: a pure function test on the JVM
   or in pytest without a database, a backend test against a database, a browser spec, an
   emulator test. Go up a layer only when the lower one cannot see the bug.
4. Derive the expected value independently: by hand, from the specification, or from the other
   implementation. Never by running the code under test.
5. Make it fail for the bug before you make it pass.

## Writing the one test you do need

- It names the user-visible outcome it protects, in the test name.
- It drives a public path: a route, a screen action, a repository call. Not a private helper.
- It asserts on the outcome a user or a stored row would show, not on how the code got there.
- It is deterministic: no network, no wall clock, no order dependence, no sleep.
- It reuses the suite's existing fixtures and fakes. A new fixture needs the same three yes
  answers as a new test.
- A regression test names the release or the incident it comes from in its name, never in a
  comment.

## Changing and deleting tests

- When a refactor breaks a test that asserts on structure rather than behaviour, delete the test.
  Do not rewrite it to match the new structure.
- When you delete a test, delete the fixtures, helpers and data files that only it used, and fix
  every non-workflow file that lists tests (manifests, shard and duration files, inventories).
- Never weaken a test that stays, and never change production code to make a test pass.
- A workflow that names a deleted test is the coordinator's to change. Report it; do not edit
  `.github/workflows`.

## Good and bad

**A label on a form.**
Bad: a spec reads the form's source file and asserts it contains "`Replace ${label}`" and
"`Attach ${label}`". It fails on a rename, a reformat or a move, and passes while the upload is
broken.
Good: no test. Copy is not tested. If the upload behind the button can lose a file, that is data
integrity: one case on the existing upload test that attaches a file and reads the stored record
back.

**A permission rule.**
Bad: a parametrised test over all eleven tiers and every route in the module, plus a web spec and
a Kotlin test that repeat the same table.
Good: one backend case at the boundary, the highest tier refused and the lowest tier allowed,
added to the route's existing permission test. The clients mirror the rule and are held by the
shared contract, not by their own copy of the matrix.

**A save.**
Bad: a test that mocks the repository and asserts `save` was called once with the right
arguments.
Good: one test that sends the request, then reads the row back and checks the fields that would
be lost or wrong if the bug returned. If the suite already has that test, add the missing field
to it.

## Before you call it done

- Did I write no test where an existing one already fails for the bug?
- Is every new test in one of the six allowed groups?
- Is it the cheapest layer, one to three cases, extending an existing file where one existed?
- Does it read no source text, no copy, no styling and no mock call count?
- Did I delete tests and fixtures my change made pointless?

## How this skill is kept true

| What | Kept true by |
|---|---|
| The policy | review of every change that touches a test tree |
| Static owner rules | `scripts/tools/strip_comments.py --check` in Checks, and one script per further rule |
| Parity across the portals | the manifests and vectors under `shared/`, checked by the parity jobs in Checks |

Re-read it when the owner changes what may be tested.
