"use client";

import { useEffect, useState } from "react";
import { MonitorSmartphone } from "lucide-react";

import { useAuth } from "@/components/AuthProvider";
import { PageHeader } from "@/components/PageHeader";
import { readableError } from "@/components/review/reviewErrors";
import { RestrictedPanel } from "@/components/settings/RestrictedPanel";
import { ChartFrame, UsageBarRows, UsageLineChart, type BarRow, type LinePoint } from "@/components/usage/usageCharts";
import { ActionGroup } from "@/components/ui/ActionGroup";
import { CalendarField } from "@/components/ui/CalendarField";
import { Dropdown } from "@/components/ui/Dropdown";
import {
  actionLabel,
  loadActionUsage,
  loadScreenTimeline,
  loadScreenUsage,
  timeOnScreenText,
  type ActionUsage,
  type ScreenClientFilter,
  type ScreenFigures,
  type ScreenTimeline,
  type ScreenUsagePage
} from "@/lib/screens/usage";
import { isAdmin } from "@/lib/permissions";
import { bucketTickText, daysAgoIso, nowIso } from "@/lib/usage";

const CLIENT_OPTIONS: Array<{ value: ScreenClientFilter; label: string }> = [
  { value: "all", label: "Web and Android" },
  { value: "web", label: "Web" },
  { value: "android", label: "Android" }
];

function count(value: number | null | undefined): string {
  return value === null || value === undefined ? "—" : value.toLocaleString("en-IN");
}

function SectionError({ message }: { message: string }) {
  return <div className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">{message}</div>;
}

function Loading({ what }: { what: string }) {
  return <section className="panel p-4 text-sm text-ink-500">Loading {what}…</section>;
}

function topActions(row: ScreenFigures): string {
  if (!row.actions) return "—";
  const used = Object.entries(row.actions)
    .filter(([, value]) => value > 0)
    .sort((a, b) => b[1] - a[1])
    .slice(0, 3)
    .map(([action, value]) => `${actionLabel(action)} ${value.toLocaleString("en-IN")}`);
  return used.length ? used.join(" · ") : "None";
}

function ScreensTable({ rows }: { rows: ScreenFigures[] }) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[760px] text-left text-sm">
        <thead className="border-b border-line-200 text-xs uppercase tracking-wide text-ink-500">
          <tr>
            <th scope="col" className="py-2 pr-3 font-medium">Screen</th>
            <th scope="col" className="py-2 pr-3 text-right font-medium">Views</th>
            <th scope="col" className="py-2 pr-3 text-right font-medium">People</th>
            <th scope="col" className="py-2 pr-3 text-right font-medium">Average</th>
            <th scope="col" className="py-2 pr-3 text-right font-medium">Median</th>
            <th scope="col" className="py-2 pr-3 text-right font-medium">Web</th>
            <th scope="col" className="py-2 pr-3 text-right font-medium">Android</th>
            <th scope="col" className="py-2 font-medium">Actions</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr
              key={row.screen}
              className="border-b border-line-200 last:border-0"
              title={row.withheld ? row.withheldBecause ?? undefined : undefined}
            >
              <th scope="row" className="py-2 pr-3 font-medium text-ink-900">
                <span className="block">{row.label}</span>
                <span className="block font-mono text-xs font-normal text-ink-500">{row.screen}</span>
              </th>
              <td className="py-2 pr-3 text-right tabular-nums text-ink-900">{count(row.views)}</td>
              <td className="py-2 pr-3 text-right tabular-nums text-ink-700">{count(row.identifiedUsers)}</td>
              <td className="py-2 pr-3 text-right tabular-nums text-ink-700">{timeOnScreenText(row.avgDurationMs)}</td>
              <td className="py-2 pr-3 text-right tabular-nums text-ink-700">{timeOnScreenText(row.p50DurationMs)}</td>
              <td className="py-2 pr-3 text-right tabular-nums text-ink-700" title={row.byClient.web.withheldBecause ?? undefined}>
                {count(row.byClient.web.views)}
              </td>
              <td className="py-2 pr-3 text-right tabular-nums text-ink-700" title={row.byClient.android.withheldBecause ?? undefined}>
                {count(row.byClient.android.views)}
              </td>
              <td className="py-2 text-ink-700">{topActions(row)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export default function ScreenUsagePage() {
  const { user, loading: authLoading } = useAuth();
  const permitted = isAdmin(user);

  const [from, setFrom] = useState(() => daysAgoIso(30));
  const [to, setTo] = useState(() => nowIso());
  const [client, setClient] = useState<ScreenClientFilter>("all");
  const [bucket, setBucket] = useState<"day" | "hour">("day");

  const [screens, setScreens] = useState<ScreenUsagePage | null>(null);
  const [screensError, setScreensError] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [actions, setActions] = useState<ActionUsage | null>(null);
  const [actionsError, setActionsError] = useState<string | null>(null);
  const [timeline, setTimeline] = useState<ScreenTimeline | null>(null);
  const [timelineError, setTimelineError] = useState<string | null>(null);

  useEffect(() => {
    if (authLoading || !permitted) return;
    let cancelled = false;
    setScreens(null);
    setScreensError(null);
    setActions(null);
    setActionsError(null);
    loadScreenUsage({ from, to, client })
      .then((result) => !cancelled && setScreens(result))
      .catch((err) => !cancelled && setScreensError(readableError(err, "Couldn't load screens. Try again.")));
    loadActionUsage({ from, to, client })
      .then((result) => !cancelled && setActions(result))
      .catch((err) => !cancelled && setActionsError(readableError(err, "Couldn't load actions. Try again.")));
    return () => {
      cancelled = true;
    };
  }, [authLoading, permitted, from, to, client]);

  useEffect(() => {
    if (authLoading || !permitted) return;
    let cancelled = false;
    setTimeline(null);
    setTimelineError(null);
    loadScreenTimeline({ from, to, client, bucket })
      .then((result) => !cancelled && setTimeline(result))
      .catch((err) => !cancelled && setTimelineError(readableError(err, "Couldn't load visits over time. Try again.")));
    return () => {
      cancelled = true;
    };
  }, [authLoading, permitted, from, to, client, bucket]);

  async function showMore() {
    if (!screens?.nextCursor) return;
    const asked = screens;
    setLoadingMore(true);
    try {
      const next = await loadScreenUsage({ from, to, client, cursor: asked.nextCursor });
      setScreens((current) =>
        current === asked ? { ...next, screens: [...current.screens, ...next.screens] } : current
      );
    } catch (err) {
      setScreensError(readableError(err, "Couldn't load more screens. Try again."));
    } finally {
      setLoadingMore(false);
    }
  }

  const header = (
    <PageHeader
      title="Screens"
      description="Views, time on screen and actions, on web and Android."
      icon={<MonitorSmartphone className="h-5 w-5" aria-hidden />}
    />
  );

  if (authLoading) {
    return (
      <>
        {header}
        <section className="panel p-6 text-sm text-ink-500">Checking access…</section>
      </>
    );
  }

  if (!permitted) {
    return (
      <>
        {header}
        <RestrictedPanel title="Admin access required" body="Admins only." />
      </>
    );
  }

  const notes = screens?.notes ?? actions?.notes ?? timeline?.notes ?? [];

  return (
    <>
      {header}
      <div className="grid min-w-0 grid-cols-[minmax(0,1fr)] gap-4">
        <section className="panel p-4">
          <div className="flex flex-wrap items-end gap-4">
            <CalendarField
              label="From"
              className="w-44"
              value={from.slice(0, 10)}
              max={to.slice(0, 10)}
              clearable={false}
              onChange={(value) => {
                if (value) setFrom(new Date(`${value}T00:00:00.000Z`).toISOString());
              }}
            />
            <CalendarField
              label="To"
              className="w-44"
              value={to.slice(0, 10)}
              min={from.slice(0, 10)}
              clearable={false}
              onChange={(value) => {
                if (value) setTo(new Date(`${value}T23:59:59.999Z`).toISOString());
              }}
            />
            <div className="grid w-52 gap-1 text-sm">
              <span className="field-label" aria-hidden>
                App
              </span>
              <Dropdown
                value={client}
                onChange={(next) => setClient(next === "web" || next === "android" ? next : "all")}
                options={CLIENT_OPTIONS}
                ariaLabel="App"
                advanceOnSelect={false}
              />
            </div>
            <div className="grid w-44 gap-1 text-sm">
              <span className="field-label" aria-hidden>
                Chart detail
              </span>
              <Dropdown
                value={bucket}
                onChange={(next) => setBucket(next === "hour" ? "hour" : "day")}
                options={[
                  { value: "day", label: "One per day" },
                  { value: "hour", label: "One per hour" }
                ]}
                ariaLabel="Chart detail"
                advanceOnSelect={false}
              />
            </div>
          </div>
        </section>

        {timelineError ? (
          <SectionError message={timelineError} />
        ) : !timeline ? (
          <Loading what="visits over time" />
        ) : (
          <ChartFrame
            title="Visits over time"
            description={`Screen views per ${timeline.bucket} (UTC). Hatched gaps are hidden periods.`}
            caps={`${timeline.series.length} point${timeline.series.length === 1 ? "" : "s"} over ${timeline.window.days} days.`}
          >
            <UsageLineChart
              unit="count"
              ariaLabel={`Screen views per ${timeline.bucket} over ${timeline.window.days} days.`}
              points={timeline.series.map<LinePoint>((row) => ({
                label: bucketTickText(row.bucket, timeline.bucket),
                title: `${row.bucket} — ${count(row.views)} views, ${count(row.actions)} actions`,
                value: row.views,
                withheld: row.withheld,
                withheldBecause: row.withheldBecause ?? undefined
              }))}
            />
          </ChartFrame>
        )}

        {actionsError ? (
          <SectionError message={actionsError} />
        ) : !actions ? (
          <Loading what="actions" />
        ) : (
          <ChartFrame
            title="Actions"
            description="Saves, uploads, approvals and the rest, wherever they happened."
            caps={`All ${actions.actions.length} kinds of action. Hidden bars have fewer than ${actions.minimumIdentifiedUsers} people behind them.`}
            table={
              <ul className="mt-3 grid gap-1 text-xs leading-5 text-ink-500">
                {actions.actions
                  .filter((row) => row.topScreens && row.topScreens.length)
                  .map((row) => (
                    <li key={row.action}>
                      <span className="font-medium text-ink-700">{actionLabel(row.action)}:</span>{" "}
                      {(row.topScreens ?? []).map((top) => `${top.label} ${top.count.toLocaleString("en-IN")}`).join(" · ")}
                    </li>
                  ))}
              </ul>
            }
          >
            <UsageBarRows
              unit="count"
              ariaLabel="How many times each action was taken."
              rows={actions.actions.map<BarRow>((row) => ({
                label: actionLabel(row.action),
                value: row.count,
                withheld: row.withheld,
                withheldBecause: row.withheldBecause ?? undefined,
                title: row.byClient
                  ? `${actionLabel(row.action)}: web ${row.byClient.web.toLocaleString("en-IN")}, Android ${row.byClient.android.toLocaleString("en-IN")}`
                  : actionLabel(row.action)
              }))}
            />
          </ChartFrame>
        )}

        {screensError ? (
          <SectionError message={screensError} />
        ) : !screens ? (
          <Loading what="screens" />
        ) : (
          <section className="panel min-w-0 p-4">
            <h2 className="font-display font-bold text-ink-900">Every screen</h2>
            <p className="mt-0.5 text-sm leading-6 text-ink-500">Busiest first. A dash is a hidden figure.</p>
            <div className="mt-3">
              <ScreensTable rows={screens.screens} />
            </div>
            <p className="mt-3 text-xs leading-5 text-ink-500">
              Showing {screens.screens.length} of {screens.total} screens.
            </p>
            {screens.nextCursor ? (
              <ActionGroup className="mt-3">
                <button type="button" className="field-button-secondary" disabled={loadingMore} onClick={() => void showMore()}>
                  {loadingMore ? "Loading…" : "Show more"}
                </button>
              </ActionGroup>
            ) : null}
          </section>
        )}

        {notes.length ? (
          <ul className="grid gap-1 px-1 text-xs leading-5 text-ink-500">
            {notes.map((note) => (
              <li key={note}>{note}</li>
            ))}
          </ul>
        ) : null}
      </div>
    </>
  );
}
