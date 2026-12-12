---
name: backend-practices
description: Practices for the FastAPI backend of documentation-portal (FieldRepository) - routes, services, Pydantic schemas, the Prisma client and migrations, Postgres access and connection budgets, the queue worker, settings, permissions on the server, object storage, the blue/green deploy to EC2, and operator scripts. Load whenever writing, fixing, refactoring or reviewing any .py file, backend/prisma/schema.prisma, a migration, backend/pyproject.toml, backend/requirements.lock or backend/deploy - adding a route or a field, touching a query, a job, a setting or a script - including small bug fixes. Read engineering-practices first; this skill adds the backend specifics.
---

# Backend practices (FastAPI, Prisma, Postgres)

Read `engineering-practices` first; this skill applies its rules to the backend. Paths, commands
and CI jobs are in `../engineering-practices/references/project-bindings.md`.

| For | Read |
|---|---|
| The house rules this applies | `engineering-practices` |
| Layout, shared homes, commands, CI jobs | `../engineering-practices/references/project-bindings.md` |
| The request path, authentication, the queue, the code shared with designer-portal | `docs/ARCHITECTURE.md` |
| Where latency and connections go | `docs/SCALABILITY.md` |
| Who may do what | `docs/PERMISSIONS.md` |
| Any generated name | `naming` |
| A security question or review | `security-audit` |
| Any test | `testing-practices` |

## Layers and the direction of imports

```
api/routes  ->  services, schemas, core  ->  the Prisma client
```

- A route parses and validates input, checks the caller through `core/deps.py`, calls a service,
  and shapes the response. Queries, rules and loops over rows belong in a service.
- `services/` never imports `api/`. `core/` and `schemas/` import neither.
- One module per resource in `api/routes/`, one topic per module in `services/`. Name a service
  for what it holds, not for the route that calls it.
- The shared trees (`app/questionnaire`, `app/transcription`) are copies from designer-portal and
  reach this portal through their ports. Never edit a copy here; portal-only behaviour lives
  beside it.
- When an import would point the wrong way, something is in the wrong place. Move it; do not
  defer the import.

## Schemas

- Every request and response body extends `APIModel` (`extra="forbid"`). An unknown key is a 422,
  never a 500 from the database.
- `Decimal` columns leave the API as JSON strings. Type them as strings on every client.
- A field added to a body is added to both clients and to the other portal's model in the same
  batch. The `Every client request body validates against its backend model` job reads the
  samples in `shared/request-contract-samples.json`.
- Never break a body a published Android build sends or reads. Add; do not rename or remove.
- Validation messages go through `core/validation_errors.py`, so a person reads a sentence.

## Authorisation

- The database row decides, never the token's claims. Resolve the caller through
  `get_current_user` (`core/deps.py`) and compare ranks with `has_rank` (`core/roles.py`).
- `ROLE_RANK` values are stored comparisons. A new tier goes in a gap; never renumber.
- `is_admin` is set membership (`ADMIN`, `MASTER_ADMIN`), not a rank floor. `MINISTRY_ADMIN` is
  not an admin.
- The server decides what a caller may see. Never send a field a client must then hide.
- A scope rule (which workshop a record belongs to, who may read it) is written once in a
  service and read by every surface: lists, search, exports, reports, datasets.
- Guards fail closed. A missing grant, a missing consent or an unknown role is a refusal.

## Database access

- Independent reads in one request go through `gather_reads`, which is bounded by the pool. A
  bare `asyncio.gather` over queries lets one request hold every connection.
- The cost of a page tracks its round trips, not its rows. Batch writes; never issue a statement
  per row in a loop.
- The database code knows PostgreSQL and nothing about its host. Decide on shape or on an
  explicit setting, never on a provider's hostname.
- Every list is paged, and says on the wire when it stopped short.
- A read that could be large is capped, and the cap comes from the box's available memory.
- A filter or a sort on a new column comes with its index in the same migration.

## Prisma and migrations

- Generate the client with `python -m prisma generate` and run every other Prisma command through
  `python -m app.prisma_cli`, which installs the lazy types (`app/prisma_lazy_types.py`). Without
  them the client takes minutes to import on this Python.
- Migrations run while the previous release is still serving. A migration adds; a later release
  drops. Never rename or drop a column the previous release reads.
- Never edit an applied migration: its checksum is recorded in the database.
- A model both portals hold is changed in both schemas in the same batch. The questionnaire and
  field-voices models are pinned by `shared/questionnaire.prisma` and `shared/field-voices.prisma`.
- A data step a release needs on production is written as a script under `backend/scripts/` and
  recorded in `docs/RELEASE.md`.

## Processes

- The API is one uvicorn process per port, with one worker. Never raise the worker count.
- The queue is its own process (`python -m app.worker`) under its own unit, and only one drain
  runs per host. Heavy or slow work (transcription, media, reports) is a queue job, never a
  request.
- Blocking work inside a request goes to a thread or the queue; never block the event loop.
- Unit names on the box are literal strings in the deploy. A rename is a coordinated migration,
  not an edit.
- Temporary files for queue work live in the sized, swept work directory
  (`app/transcription/workdir.py`), never in the system temp directory.

## Settings and secrets

- Settings are read once, in `core/config.py`: the process environment, then `backend/.env` by
  absolute path, then defaults. Nothing else reads the environment.
- A new variable is added to `backend/.env.example` and `docs/ENVIRONMENT.md`, to the repository's
  Actions secrets, and to the box. Names only, everywhere.
- Provider keys resolve through `services/managed_secrets.py`. Never read a key directly.
- A feature that waits on an outside approval ships behind a flag that defaults off.

## External services

- One adapter per service: object storage in `services/s3.py`, speech and language providers in
  `services/ai.py` and `app/ai_features/`. The rest of the code talks to the adapter.
- Media bytes never pass through the API. Clients upload and download with presigned URLs.
- A provider failure is sorted into what it means: a rejected key, a throttle, a broken request.
  A throttle requeues without spending an attempt; a rejected key names the key to fix.
- An adapter never logs a credential or a signed URL.

## Module and function design

- Options are keyword-only. A boolean that changes what a function does is two functions.
- Records that cross a boundary are typed models, not loose dictionaries.
- No module-level mutable state that a call can change behind another caller. A cache has an
  owner, a bound and an invalidation.
- Catch the narrowest exception. A broad `except Exception` needs a reason recorded in
  `docs/ARCHITECTURE.md`, and never hides a failure from the caller.
- Library code logs through `logging`; only scripts print.
- Idempotent writes use `core/idempotency.py`. A retried request never creates a second record.

## Types and style

- Type hints on every public function.
- `ruff check .` passes. Fix what it reports; a `noqa` names its rule and is the last resort.
- No comments and no docstrings.

## Scripts

A script under `backend/scripts/` or `backend/app/scripts/` is thin: parse arguments, call a
service, report. It is safe to run twice, prints what it will change before changing it, and
never prints a secret.

## Tests

`testing-practices` decides whether a test is written at all. A database-backed test skips
without a local Postgres and runs in `Backend database tests` on CI; never run the suite on a
development machine.

## Before you call it done

- Do imports point only downward, with rules in services and routes thin?
- Does every body extend `APIModel`, and did both clients and the other portal get the field?
- Does the row, not the token, decide every permission, and does the guard fail closed?
- Are gathered reads bounded, writes batched and lists paged?
- Does the migration only add, and does the previous release still work against it?
- Is every new setting in `core/config.py`, the example file, the document, the secrets and the box?
- Does `ruff check .` pass, with no comment added?

## How this skill is kept true

| What | Kept true by |
|---|---|
| Lint | `ruff check .` in the `Backend tests` job of `.github/workflows/checks.yml` |
| No comments | `scripts/tools/strip_comments.py --check`, the `Comment stripper` job |
| The Prisma client | the schema hash `backend/deploy/blue_green.sh` compares before it switches a release |
| Request bodies | the `Every client request body validates against its backend model` job |
| The shared trees and shared models | the `Shared-file manifests` and `Questionnaire parity (both portals)` jobs |
| The deploy script | `backend/deploy/test_blue_green.sh`, the `Deploy scripts` job |

Re-read it when the backend gains a package, a process, a tool or a rule from the owner.
