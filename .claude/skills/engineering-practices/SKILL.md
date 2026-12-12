---
name: engineering-practices
description: House rules for writing, changing, reviewing or refactoring ANY code or project file in designer-portal (DesignWorkshop) and documentation-portal (FieldRepository) - reuse before writing, where shared code lives, keeping both portals consistent, web and Android parity, size budgets, interfaces that last, error handling, scripts, configs, generated files, docs, versions, commits, and finishing one thing before starting the next. Load before touching code of any kind (new modules, bug fixes, refactors, scripts, configs, workflows, migrations) and whenever asked to clean up, consolidate, de-duplicate, review or fix something, even if the request never mentions standards. Backend Python also needs backend-practices; web UI also needs frontend-practices; Kotlin also needs android-practices; any test needs testing-practices.
---

# Engineering practices

Rules for keeping two portals that will merge readable, reusable and consistent. Nothing in this
file depends on the present state of the code. Everything specific to this repository (folders,
commands, CI jobs, living documents) is in `references/project-bindings.md`. Read both. When the
project changes, update the bindings, not the rules.

| For | Read |
|---|---|
| This repository's layout, shared trees, commands, CI jobs and documents | `references/project-bindings.md` |
| Backend Python | `backend-practices` |
| Web UI code | `frontend-practices`, then `field-repo-frontend` for every screen |
| Kotlin and Compose | `android-practices` |
| Any test, in any runner | `testing-practices` |
| Any generated name: file, object key, export, title | `naming` |
| Security questions and reviews | `security-audit` |

## Owner rules

These override everything below and every habit you bring.

1. **No code comments, ever.** No comment and no docstring in any language. Only functional
   directives stay (`noqa`, `type: ignore`, `eslint-disable`, `@Suppress`). A reason, an invariant
   or a trap goes in `docs/` or in the skill that owns the topic, in the same change. Names carry
   the meaning a comment used to.
2. **Both portals stay consistent.** They will merge. A model, a route shape, a component, a
   rule or a name that exists in both is the same in both. Change one, change the other in the
   same batch. Shared trees are edited in one portal and synced (see the bindings).
3. **Web and Android stay at parity.** A feature, a field, a permission or a wording lands on
   both clients. The one exception is Ministry and admin work, which is web-only by design.
4. **Latest versions, always.** Every dependency, runtime, action and tool is on its latest stable
   release. When two sides disagree, upgrade the lagging side. Never downgrade to match.
5. **Regenerate `docs/REPO_FACTS.md` after `git add`.** It counts tracked files. Regenerating
   before staging passes on your machine and fails in CI.
6. **Test on GitHub CI, not on the laptop.** No Docker, no local database, no emulator, no full
   suite locally. Static tools and one quick targeted check are fine.
7. **Commits come from `ankits1802 <ankits1802@gmail.com>` only**, as author and committer, with no
   trailers of any kind.
8. **Never mention AI as an author or a tool** in code, commits, documents or pull requests: no
   assistant, no model, no generated-by line. The product's own AI features are named as usual.
9. **Secrets are names, never values.** Never print, log, commit or paste a secret, a token or a
   prefix of one.

## The rules, in priority order

1. **Understand before writing.** Read the code you will change, its callers, and the document
   that owns the topic.
2. **Reuse before writing.** Use what exists, extend what is close, write new code last.
3. **One home for every thing.** Each constant, name, formula, schema, threshold and helper is
   defined once and imported everywhere else.
4. **Small, readable units.** Code is read far more often than it is written.
5. **Finish before moving on.** A change is done when it is integrated, the old path is gone, and
   the documents are true.
6. **Leave a trail.** Record decisions, debt and exceptions where the next person will look.

## Reuse before writing

Before adding a function, class, component, constant or script:

- Search by what it does, not by the name you would give it: the verb, the formula, a distinctive
  literal. `codegraph explore "<what it does>"` first, then the shared homes in the bindings.
- If the idea already exists twice, do not add a third. Consolidate the two, switch both callers,
  then continue.
- Never copy a block and adapt it. Extract the common part and call it from both places.
- Never keep two definitions equal by hand. One imports the other, or both read one shared file.
- Before writing it in this portal, look in the other portal. If it exists there, bring that
  implementation over unchanged.

A private helper with a vague name (`_plain`, `_get`, `_val`, `_check`, `_fix`) is usually a
shared function reinvented.

## Where things live

Place code at the lowest level every user of it can import from.

| Used by | Home |
|---|---|
| one module | private in that module |
| several modules of one package | that package's shared module, named for what it holds |
| more than one package | the shared layer named in the bindings |
| backend and a client, or both clients | one file under `shared/`, read by each side and held by a parity check |
| both portals | a shared tree: edited in its owning portal, synced to the other, pinned by a manifest |

- Dependencies point one way: entry points, then features, then the shared layer. A sideways
  import means something shared is in the wrong place. Move it down.
- Promote on real use: a second caller exists. Speculative generality is debt.
- Shared code knows no feature. A parameter named after one feature means it was moved, not
  generalised.
- No dumping grounds: no new `utils`, `helpers`, `misc` or `common` module. A shared module is
  named for the one topic it covers.

## Small, readable units

The bindings give the size budgets. They are triggers to split, not walls: when a unit exceeds
one, divide it along its responsibilities and name the parts. Do not grow a file that is already
over budget; put new work in a new file beside it.

- Name things for what they mean in the domain, using the words the product already uses. Do not
  invent a synonym for an existing term.
- Functions are verbs, values are nouns, booleans read as questions.
- Prefer guard clauses and early returns to nesting.
- A flag argument that switches a function between two behaviours means two functions.
- Delete unused and commented-out code. History belongs to version control.

## Interfaces that last

- Keep public interfaces narrow and typed. Everything else is private and free to change.
- Change a shared interface with every caller in one change, in both portals and on both
  clients. If that is impossible, keep the old form working for one release and remove it in the
  next. Two permanent ways to do one thing is the outcome to avoid.
- A published Android build keeps calling the API it was built against. Never break a request or
  a response an installed build depends on.
- Stored data carries a version. A format change comes with a migration and never reinterprets
  old data silently.
- Wrap each replaceable external service behind one small adapter.
- A new dependency is a decision: justify it, take the latest release, lock it. Prefer what the
  standard library or an existing dependency already does.

## Errors and guards

- Fail early and loudly, with a specific error that names the offending id or value. Never
  swallow an error or catch broadly to keep going.
- No silent fallbacks: no quiet default, imputation or skipped row when input is missing or
  malformed. Refuse, or return an explicit "not available" with the reason.
- A cap, a truncation or skipped work is stated on screen and in the response. A list that
  quietly stops reads as a place with no records.
- A guard that protects integrity (permissions, consent, withheld fields, review state) fails
  closed: when the information needed to decide is missing, the answer is no. Never weaken a
  guard to make a check or a demo pass.
- Validate at boundaries; trust the validated value inside.
- Never ship an admission of a gap to a user ("not built yet", "no endpoint"). Build the missing
  piece.

## Tests

The default is no new test. `testing-practices` is the policy: read it before writing, changing
or asking for one.

## Changing existing code

- Change code in place. No parallel `_v2` beside the old path: replace it and delete what you
  replaced.
- Rename with every caller in the same change.
- Fix the cause, not the symptom.
- Leave the files you touch cleaner than you found them, within the scope of your task.
- Keep pure restructuring separate from behaviour changes where you can.

## Scripts, configuration, data and documents

- Scripts are thin: parse arguments, call a function, report.
- Configuration values live in one place per concern, read by one loader. Code holds no magic
  numbers; a threshold is a named constant defined once.
- Generated files are regenerated by their command, never edited by hand. The bindings list them.
- Paths resolve from a known root, never from the current working directory.
- Text files are UTF-8 without a byte-order mark, with LF line endings.
- A document that disagrees with the code is a defect. Update the living documents named in the
  bindings in the same change that makes them untrue.
- A document about one repository lives in that repository's `docs/`.

## Decisions, debt and exceptions

- **Decisions.** When you choose between real alternatives, record the context, the choice and
  what follows from it where the bindings say decisions go.
- **Debt.** When you knowingly leave something below standard, add it to the register named in the
  bindings with what is wrong, why it was left, and what would clear it.
- **Deferred for launch.** A "for now, switch later" choice by the owner is recorded when it is
  made, not remembered.
- **Exceptions.** A rule may be broken when breaking it is clearly better. Do it openly: record
  the rule, the file and the reason in the register.

## Automate what can be checked

A rule a tool can check is checked by a tool, on every run. People are for judgement. When the
same kind of mistake is made twice, extend the script or the lint rule that should have caught
it. One script per rule; never a spec per file (`testing-practices`).

## Working method

- Work in small steps. Run the static checks in the bindings after each one.
- Push and let CI run the suites. A silent suite is not a hung suite; a red check is never noise.
- Agree an interface before two pieces of code are written against it, and build the shared piece
  first.
- Do not start the next task on top of a red check, an unintegrated module or a known duplicate.
- Batch fixes and release once. One deployment per platform, both portals together.
- Spend effort where it changes the outcome. Effort is proportional to stakes.

## Keeping this skill alive

These files are part of the codebase. When a rule turns out to be wrong, missing or unclear,
change the skill in the same change that taught you, in both portals. If the code and a rule
disagree, one of them is wrong: fix it, do not work around it. Keep rules general and put project
facts in the bindings.

## Before you call it done

- Did I search both portals for an existing implementation before writing each new piece?
- Is every shared piece in the right home, and does every definition have exactly one home?
- Is the same change made in the other portal and on the other client, or is it Ministry or
  admin work?
- Are the units I touched within budget and named for what they do?
- Do errors fail loudly and guards fail closed?
- Is the old path deleted and every caller updated?
- Did I add no comment, no docstring and no mention of AI as an author?
- Is every version I touched the latest, with nothing downgraded?
- Did I add a test only where `testing-practices` allows one?
- Are the living documents still true, and `docs/REPO_FACTS.md` regenerated after `git add`?
- Do the static checks in the bindings pass?

## How this skill is kept true

| What | Kept true by |
|---|---|
| No comments | `scripts/tools/strip_comments.py --check`, the Comment stripper job in Checks |
| Shared trees and shared files | the manifests under `shared/` and the parity jobs in Checks |
| Documents, paths and generated counts | `docs/tools/check-docs.mjs`, the Docs check job in Checks |
| The project facts it leaves to the bindings | `references/project-bindings.md` and its own closing section |

Re-read it when the owner adds a rule or a rule here proves wrong.
