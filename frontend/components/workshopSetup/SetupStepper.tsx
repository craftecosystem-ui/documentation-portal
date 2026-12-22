"use client";

import { Check } from "lucide-react";

import { ProgressBar } from "@/components/ui/ProgressBar";

export function SetupStepper({
  labels,
  current,
  reached,
  onPick
}: {
  labels: readonly string[];
  current: number;
  reached: number;
  onPick: (index: number) => void;
}) {
  const total = labels.length;
  return (
    <nav aria-label="Setup steps" className="mb-5">
      <div className="mb-2 flex items-baseline justify-between gap-3 lg:hidden">
        <span className="text-sm font-semibold text-ink-900">{labels[current]}</span>
        <span className="text-xs text-ink-500">
          Step {current + 1} of {total}
        </span>
      </div>
      <ProgressBar
        percent={((current + 1) / total) * 100}
        className="lg:hidden"
        role="progressbar"
        aria-label="Setup progress"
        aria-valuemin={1}
        aria-valuemax={total}
        aria-valuenow={current + 1}
      />
      <ol className="hidden gap-2 lg:flex">
        {labels.map((label, index) => {
          const done = index < current;
          const active = index === current;
          const open = index <= reached && !active;
          return (
            <li key={label} className="min-w-0 flex-1">
              <button
                type="button"
                disabled={!open}
                aria-current={active ? "step" : undefined}
                onClick={() => onPick(index)}
                className={`flex w-full min-w-0 items-center gap-2 rounded-full border px-3 py-2 text-left text-sm transition ${
                  active
                    ? "border-purple-700 bg-purple-50 font-semibold text-purple-800 dark:bg-purple-950/40 dark:text-purple-200"
                    : open
                      ? "border-line-200 bg-card text-ink-700 hover:border-purple-300 hover:bg-purple-50"
                      : "border-line-200 bg-card text-ink-500 disabled:cursor-default"
                }`}
              >
                <span
                  aria-hidden
                  className={`grid h-6 w-6 shrink-0 place-items-center rounded-full text-xs font-semibold ${
                    done || active ? "bg-purple-700 text-white" : "bg-field-200 text-ink-700"
                  }`}
                >
                  {done ? <Check className="h-3.5 w-3.5" /> : index + 1}
                </span>
                <span className="truncate">{label}</span>
              </button>
            </li>
          );
        })}
      </ol>
    </nav>
  );
}
