# How platform use is measured, and what those measurements can and cannot support

> ## STATUS, 2026-12-22: THE FIELD REPOSITORY RUNS DESIGNER-PORTAL'S USAGE SERVICE.
>
> * **One service in both portals.** `backend/app/services/usage.py`, `usage_reports.py`,
>   `usage_middleware.py` and `backend/app/api/routes/usage.py` are byte-identical with
>   designer-portal, edited there and copied here with `scripts/sync_usage.py --to` under
>   `shared/usage.sha256`. What differs
>   between the portals lives in `backend/app/services/usage_portal.py`.
> * **The old request logger is gone.** `usage_log.py` kept anonymous timings for 30 days, with no
>   read routes. Its rows stay in `UsageEvent`, unnamed and marked unanswered, until the one-year
>   purge of §7 removes them.
> * **Consent is asked at sign-in, on the web and on Android.** The box starts ticked; unticking it
>   declines and the person still signs in. An account that has not answered counts as agreeing
>   (owner decision, 2026-12-22). Withdrawal is one tap in Settings, costs nothing and deletes what
>   was recorded.

This note is written to be quoted next to a figure: what is collected, what is not, who may read
it, how long it is kept, and what conclusions the numbers cannot support. designer-portal's
`docs/METHODOLOGY-usage-instrumentation.md` carries the full argument for each choice; this page
states the rules as they run here.

`GET /api/usage/collection` reports the policy in force on the running deployment and the rows it
has lost. Prefer it to this page where the two disagree.

## 1. What is collected

One row per API request, written after the response finished:

| Column | What it holds | Note |
|---|---|---|
| `routeTemplate` | `/artisans/{artisan_id}` | the matched route's **template**, never the path |
| `method` | `GET`, `POST`, `PATCH`, `DELETE` | |
| `statusCode` | what the client received | 500 when the handler crashed; 499 when the client hung up |
| `durationMs` | whole milliseconds, server side only | see §6.1 |
| `clientApp` | `web`, `android` or `api` | from the `X-Client-App` header, which the web and Android builds from 0.0.9 send since 2026-12-22; `api` means the request did not say, as every earlier row and every older handset does |
| `userId` | the account | NULL when nobody was signed in, and on every row from before December 2026 |
| `consentState` | the answer the row was recorded under | `"GRANTED"`, or NULL when no account was asked |
| `consentBasis` | how that grant was given | see §3 |
| `createdAt` | when the request finished | |

## 2. What is not collected

* **The path.** Record ids travel in the path, so a table of paths would be a reading list of other
  people's fieldwork. Only templates from the mounted route table are stored; anything else is
  recorded as `<unsafe>`, and a request that matched no route as `<unmatched>`.
* **Query strings, bodies, headers other than the client label, IP addresses and user agents.**
* **The health probes and the `/usage` routes themselves** (`usage.UNRECORDED_TEMPLATES`), so a
  dashboard left open does not count itself. `GET /api/usage/collection` publishes the list.

## 3. Consent

`usage.collection_plan` is the whole rule:

| Situation | What is recorded |
|---|---|
| Agreed (`GRANTED`) | the request and the account id; `consentBasis` is the account's stored basis |
| Not answered yet (`NOT_RECORDED`) | the request and the account id, `consentState = "GRANTED"`, `consentBasis = "UNANSWERED_DEFAULT"` |
| Declined or withdrew (`REFUSED`) | **nothing**, not even an unnamed row |
| No session | the request without an identity |
| Stored answer unreadable | nothing: the guard fails closed |

The basis says how each grant was given, on the account (`User.usageConsentBasis`), on every row of
the decision log (`UsageConsentDecision`) and on every attributed `UsageEvent`:

| Basis | Meaning |
|---|---|
| `PRETICKED_UNCHANGED` | the box was ticked for them and they signed in without touching it |
| `CHOSEN_AT_SIGN_IN` | the person touched the box at sign-in: ticked to agree, unticked to decline |
| `OFFERED_IN_SETTINGS` | chosen in Settings; every withdrawal is one |
| `UNANSWERED_DEFAULT` | the account had not answered and counted as agreeing |
| `REQUIRED_AT_SIGN_IN` | never written here; designer-portal's answers from when agreeing was required |

Declining costs nothing at sign-in or later. A grant from a box left ticked, or from never answering,
is weaker evidence of a choice than one the person made; the basis keeps them apart. **Anybody
reporting these figures says which grants they include.**

`usage.NOTICE_VERSION` names the text that was on screen. When it moves, every account is asked
again at its next sign-in, and the earlier answer stands until it does.

## 4. Who may read what

| Route | Who |
|---|---|
| `GET /api/usage/consent/notice` | anybody, without signing in |
| `GET`/`POST /api/usage/consent`, `POST /api/usage/consent/withdraw` | the account itself, about itself |
| `GET /api/usage/me`, `GET /api/usage/me/trail` | the account itself, and nobody else at any rank |
| `GET /api/usage/routes`, `/timeline`, `/latency`, `/clients`, `/screens`, `/collection` | ADMIN and MASTER_ADMIN (`roles.can_read_usage`): totals, never a name |
| `GET /api/usage/accounts/{user_id}/trail` | MASTER_ADMIN alone (`roles.can_read_person_usage`), and only while that person counts as agreeing (`usage.effective_consent`) |

A figure with fewer than five named people behind it is withheld (`withheld: true`, every metric
`null`), never shown as a zero. Each read of one person's trail writes a server log line naming the
reader, the person and the period.

On the web, `/settings/usage` shows each person their own use and answers and lets them withdraw;
for admins it also shows the totals. Android has the same in Settings, with the totals under the
admin hub's Usage entry.

## 5. How it is measured

* **A pure-ASGI middleware** (`usage_middleware.UsageEventMiddleware`) reads the matched template
  after the router has run. `get_current_user` stamps the account and its consent through
  `usage.stamp_request`.
* **Buffered writes:** 200 rows a statement, at least every 5 seconds, a 5,000-row ceiling. Losses are
  counted and published by `GET /api/usage/collection` (`abandonedAfterFailedWrites`,
  `droppedAtCeiling`).
* **Read caps, stated in every response:** a date range is required; at most 366 days; at most 50
  templates per request; at most 750 timeline buckets; at most 200 trail rows. A request over a cap
  is refused with a sentence, never narrowed.

## 6. What the numbers cannot support

1. **Server time is not what a person waited.** No network, no rendering, no handset. Say "the
   server answered in X ms".
2. **A route template is not a feature.** One screen calls several routes, and one route serves
   several screens.
3. **A count of people is a floor.** It leaves out unauthenticated requests, everyone who withdrew,
   and every row from before December 2026. Since 2026-12-22 it includes people who never answered;
   a count of people who agreed must leave out `UNANSWERED_DEFAULT`.
4. **There are no sessions.** Visits and drop-off cannot be reconstructed from timestamps.
5. **Only requests that reached the server are here.** Offline work on Android appears when it
   syncs, or not at all.
6. **Withdrawals delete rows,** so a figure that included someone can change after they withdraw.
7. **A window spanning December 2026 mixes two regimes:** unnamed timings before, named rows after.

## 7. Retention

Request rows and screen events are kept for one year (`usage.RETENTION`, 366 days, the same as
`MAX_RANGE_DAYS`). `usage.purge_expired()` deletes `UsageEvent` rows whose `createdAt` and
`ScreenEvent` rows whose `occurredAt` is older than that. It runs at most once a day per process and
is called from the worker's drain pass. It is the only thing that removes rows recorded with nobody
signed in.

Rows go sooner when an account is deleted (`onDelete: Cascade`) or when its owner withdraws
(`usage.withdraw`, which also runs every hook registered with `usage.register_withdrawal_hook`).
`usage.retention_note()` says the same in the notice. Changing `RETENTION` means changing that
sentence and `usage.NOTICE_VERSION`, because retention is part of what people agreed to.

## 8. Where to look

| | |
|---|---|
| The recorder | `backend/app/services/usage_middleware.py`, added in `backend/app/main.py` |
| Consent rules, the writer, the notice | `backend/app/services/usage.py` |
| Aggregates and trails | `backend/app/services/usage_reports.py` |
| The read API | `backend/app/api/routes/usage.py` |
| Who may read | `backend/app/core/roles.py` (`can_read_usage`, `can_read_person_usage`) and `backend/app/core/deps.py` |
| The gate at sign-in | `serialize_user` in `backend/app/api/routes/auth.py` (`usageConsentGate`) |
| What differs from designer-portal | `backend/app/services/usage_portal.py` |
| The tables | `UsageEvent`, `UsageConsentDecision` and `User.usageConsent*` in `backend/prisma/schema.prisma` |
| The shared model, both portals | the cross-portal note USAGE_ANALYTICS_2026-12-22, in the convergence folder beside both repositories |

## How this document is kept true

The running rule is `usage.collection_plan`, and `GET /api/usage/collection` reports it from the
same constants on the live deployment. The shared files cannot drift from designer-portal's, because
`python scripts/sync_usage.py --check` fails when they do. Re-read this page when `usage.DEFAULT_UNASKED_COLLECTION`,
`usage.NOTICE_VERSION`, a read route, a `UsageEvent` column or `usage_portal.py` changes.
