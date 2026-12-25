# Screen analytics

Every web page and every Android screen records how often it is opened, how long it stays in
front of the person, and the primary actions taken on it. This note says what is recorded, how a
new screen joins, and what CI holds.

## What is recorded

One `ScreenEvent` row per event, written only through the collection plan of request usage
(`services/usage.plan_for_user`):

| Event | `action` | Fields |
|---|---|---|
| A visit | `view` | screen name, time in front of the person (at most 30 minutes), when it started |
| The same visit after the app or tab comes back | `resume` | as `view` |
| A primary action | one of the other actions in `shared/screens.json` | screen name, when |

Each row also carries the app (`web` or `android`), the app version, and the consent state and
basis of the plan; the person only when the plan attributes. A person who refused records nothing,
and neither client queues or sends anything while the signed-in account's usage consent is
`REFUSED`: the web empties its queue, Android deletes that account's stored events when it refuses or
withdraws and skips recording until it agrees again;
withdrawing deletes their rows (`register_withdrawal_hook`), and deleting an account deletes them
with it. Signed-out events are accepted only for screens marked `"public": true`. Every row,
signed in or not, is deleted a year after it happened by `usage.purge_expired()`, which the worker
runs daily.

**Never recorded:** a record id, a route parameter value, a query string, typed text, a file name.
The screen name is a fixed word from the registry; the server refuses any other.

A visit shorter than 250 ms is not sent: redirects and containers that hand over at once would
otherwise count as visits. Time stops when the tab is hidden or the app goes to the background,
and the visit continues as `resume` when it returns. Views count `view` rows; time adds both.

## Screen names

`shared/screens.json` holds the action vocabulary and one entry per screen:

```json
{"name": "questionnaire.session", "label": "Interview session", "web": ["/questionnaire/sessions/[id]"], "android": true}
```

- `name` is dotted lower-snake, at most 64 characters, and the same word on both clients and in
  both portals where the screen exists in both.
- `label` is what the dashboards show.
- `web` lists the routes as the folder path under `frontend/app`, without route groups, `[param]`
  kept.
- `android` says whether the Android app has the screen. Android names a screen through
  `analytics/ScreenNames.kt`: exhaustive `when`s over `Screen`, `EntryMode` per place,
  `AdminHubEntry`, the questionnaire `QRoute` and the sign-in `Door`s, each returning a generated
  `ScreenId`. A new destination does not compile until it has a branch. An overlay that is a
  place of its own (scan, search, terms, the walkthrough, a sub-screen such as form detail) calls
  `TrackScreen(ScreenId.X)` directly. A picker, player, camera or editor dialog that serves one
  field or one step stays part of the screen that opened it.
- `"public": true` marks a screen reachable signed out.

## Actions

`view`, `resume`, `save`, `submit`, `upload`, `approve`, `reject`, `send_back`, `record`,
`export`, `download`, `share`, `delete`.

Most actions need no code. `shared/analytics-actions.json` maps API requests to actions: a request
the server accepted becomes an action through the first rule whose method and route match
(`requestRules`, literal routes first; `{id}` matches one segment or part of one), unless it is in
`ignoredRequests`. The web client matches in `apiFetch` and in the download helpers, the Android
client in an OkHttp interceptor, against the screen in front when the request started.

A save that waits in an outbox is counted once, when it is queued, against the screen in front,
and not again when it is sent. The web counts it with `noteRequestSucceeded` beside `queueOffline`,
and the replay passes `{ replay: true }`; a queued file's upload is counted when the web sends it.
On Android every outbox calls `trackAction(...)` where it queues: the record outbox, the
questionnaire session and consent queues, transcript edits, form authoring and inspection notes.
Android also counts each queued file as one upload when it is queued, because its outbox often
sends from the background, where no screen is in front. Each outbox sends its queue inside
`sendQueued { }`. `CountedCalls`, the API client's call factory, tags the requests made
there, and the interceptor skips tagged requests. A new outbox does the same. Design-workshop
stages are drafts, not an outbox: a stage push is counted when it is sent.

Otherwise call `trackAction(...)` only for an action no request carries: `record` when a recorder starts,
`share` when the share sheet completes on the web or opens on Android, and `export` or `download`
for a file built or saved on the device. `GET /data/report` and `GET /report-share/{id}` are in
`ignoredRequests`, because the first also serves table previews and searches and the second opens a
shared report to read. A data report's xlsx or csv counts as `export` when the file has finished
downloading: `useDownloads` on the web, `ExplorerWorker` and `downloadReport` on Android. A request already matched by a rule is counted; calling
`trackAction` for it as well counts it twice.

## Delivery

| | Web | Android |
|---|---|---|
| Held in | memory | `filesDir/analytics/screen-events.json`, at most 1,000 events |
| Sent | every 30 s or once 40 events wait, and with `sendBeacon` when the tab is hidden | every 60 s while open, and when the app goes to the background |
| A failed send | stays queued for the next round | offline, 5xx, 408 and 429 wait for a connection in the `screen-events` WorkManager job |

`POST /usage/screen-events` takes `{"client", "appVersion", "events": [{"id", "screen", "action",
"durationMs", "at"}]}`, at most 100 events signed in and 10 signed out, `at` from 60 days back to
15 minutes ahead, and answers `{"recorded", "accepted", "duplicates", "refused"}`. The event `id`
is a client UUID, so a re-sent batch stores nothing twice. A client keeps a batch on no network,
5xx and 429 (Android also on 408, and on 401 until the session is settled) and drops it on any
other answer. Every event belongs to the account signed in when it happened;
events of another account are dropped, never sent under the one now signed in. `client` must match
the `X-Client-App` header.

## Adding a screen

1. Add the page or the Android destination.
2. Append its entry to `shared/screens.json`.
3. Run `python scripts/tools/screen_registry.py --write`, then `git add`.
4. Android: append the branch to the `when` in `analytics/ScreenNames.kt`.
5. Call `trackAction(...)` only for actions no request rule counts.

## What CI holds

`scripts/tools/screen_registry.py --check` runs in the Docs check job and fails when:

- a `page.tsx` has no registry route, or a registry route has no page;
- a name, label, flag or action is malformed or repeated, or two names give one `ScreenId`;
- a screen marked `android` is named by no Android code, or Android code names a `ScreenId`
  whose screen is not marked `android`;
- a request rule is malformed, repeated, out of order or names an unknown action;
- a generated copy is stale: `backend/app/data/screens.json`,
  `frontend/lib/screens/registry.generated.ts`, and `analytics/ScreenId.kt` and
  `analytics/RequestActions.kt` in the Android app.

The Android build holds the rest: `ScreenNames.kt` does not compile while a destination has no
branch. `shared/screen-analytics.sha256` pins the files both portals hold byte for byte, checked in
the Shared-file manifests job.

## Reading it

`/settings/usage/screens` (admins) shows visits over time, every action with the screens it
happened on, and every registered screen busiest first, split by app. Android shows the actions and
every screen at the end of Usage. A figure with one to four named people behind it is hidden, and
when one app's share of a screen is hidden the other app's is hidden too, so it cannot be worked
out by subtraction.

| Route | Who |
|---|---|
| `POST /api/usage/screen-events` | anyone, 30 batches a minute per person or address |
| `GET /api/usage/screen-events/screens` | `require_usage_reader`; `client` filter, paged by `cursor` |
| `GET /api/usage/screen-events/actions` | `require_usage_reader`; `client` and `screen` filters |
| `GET /api/usage/screen-events/timeline` | `require_usage_reader`; `bucket`, `client` and `screen` |

## How this document is kept true

The constants it quotes live in `backend/app/services/screen_events.py` (batch sizes, the 30-minute
and 60-day bounds), `frontend/lib/screens/tracker.ts` (the 250 ms floor, the 30-second and 40-event flush) and
`analytics/ScreenTracker.kt` (the queue and the 60-second flush); the rules it describes are
enforced by `scripts/tools/screen_registry.py`, which CI runs on every push. Where this file and
those disagree, the code is right and this file is the defect.
