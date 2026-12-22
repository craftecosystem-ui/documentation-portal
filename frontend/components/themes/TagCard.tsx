import type { ReactNode } from "react";
import Link from "next/link";

import { Badge } from "@/components/ui/Badge";
import { themeColour, type ThemeTag } from "@/lib/themes/api";

import { RecordingAt } from "./RecordingAt";

export function ThemeDot({ colour }: { colour: string | null | undefined }) {
  return <span aria-hidden className="inline-block h-2.5 w-2.5 shrink-0 rounded-full" style={{ backgroundColor: themeColour(colour) }} />;
}

function clock(ms: number | null): string | null {
  if (ms === null || !Number.isFinite(ms)) return null;
  const total = Math.max(0, Math.floor(ms / 1000));
  const minutes = Math.floor(total / 60);
  const seconds = total % 60;
  return `${minutes}:${String(seconds).padStart(2, "0")}`;
}

function source(tag: ThemeTag): { href: string; label: string } | null {
  if (tag.answer) {
    return {
      href: `/questionnaire/interviews/${encodeURIComponent(tag.answer.interviewId)}`,
      label: [tag.answer.interviewTitle, tag.answer.questionCode].filter(Boolean).join(" · ")
    };
  }
  return null;
}

export function TagCard({ tag, actions, showTheme = true }: { tag: ThemeTag; actions?: ReactNode; showTheme?: boolean }) {
  const from = source(tag);
  const changed = tag.transcriptChanged || tag.answerChanged;
  return (
    <article className="grid gap-2 rounded-md border border-line-200 bg-card p-3" data-testid="theme-tag">
      <div className="flex flex-wrap items-center gap-2">
        {showTheme ? (
          <span className="inline-flex items-center gap-2 text-sm font-medium text-ink-900">
            <ThemeDot colour={tag.theme.colour} />
            {tag.theme.name}
          </span>
        ) : null}
        {tag.status === "SUGGESTED" ? <Badge>Suggested</Badge> : null}
        {changed ? <Badge tone="attention">{tag.transcriptChanged ? "Transcript changed since this tag" : "Answer changed since this tag"}</Badge> : null}
        {tag.confidence !== null && tag.status === "SUGGESTED" ? (
          <span className="text-xs text-ink-500">{Math.round(tag.confidence * 100)}% confidence</span>
        ) : null}
      </div>
      {tag.quote ? <blockquote className="border-l-2 border-line-200 pl-3 text-sm leading-6 text-ink-700">{tag.quote}</blockquote> : null}
      {tag.rationale && tag.status === "SUGGESTED" ? <p className="text-sm text-ink-500">{tag.rationale}</p> : null}
      {tag.note ? <p className="text-sm text-ink-700">{tag.note}</p> : null}
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-ink-500">
        {tag.recording ? (
          <RecordingAt
            recording={tag.recording}
            startMs={tag.startMs}
            label={clock(tag.startMs) ? `${tag.recording.title} · ${clock(tag.startMs)}` : tag.recording.title}
          />
        ) : null}
        {from ? (
          <Link href={from.href} className="font-medium text-purple-700 underline-offset-2 hover:underline dark:text-purple-300">
            {from.label}
          </Link>
        ) : null}
        {tag.decidedBy && tag.status !== "SUGGESTED" ? <span>{tag.status === "ACCEPTED" ? "Accepted" : "Rejected"} by {tag.decidedBy.name}</span> : null}
        {!tag.decidedBy && tag.createdBy && tag.origin === "RESEARCHER" ? <span>Tagged by {tag.createdBy.name}</span> : null}
      </div>
      {actions}
    </article>
  );
}
