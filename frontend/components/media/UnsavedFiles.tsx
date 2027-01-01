"use client";

import { AlertTriangle } from "lucide-react";
import { useEffect, useState } from "react";

import { useAuth } from "@/components/AuthProvider";
import { ConfirmDialog } from "@/components/dialogs/ConfirmDialog";
import { rowAction } from "@/components/RowActions";
import { useLeaveGuard } from "@/components/UnsavedChangesGuard";
import { countNoun } from "@/lib/format";

function read(key: string): string[] {
  try {
    const kept: unknown = JSON.parse(window.localStorage.getItem(key) ?? "[]");
    return Array.isArray(kept) ? kept.filter((name): name is string => typeof name === "string") : [];
  } catch {
    return [];
  }
}

function write(key: string, names: readonly string[]) {
  try {
    if (names.length) window.localStorage.setItem(key, JSON.stringify(names));
    else window.localStorage.removeItem(key);
  } catch {
    return;
  }
}

export function UnsavedFiles({ place, names, sending }: { place: string; names: readonly string[]; sending: boolean }) {
  const { user } = useAuth();
  const key = user ? `unsaved-files:${place}:${user.id}` : null;
  const [before, setBefore] = useState<string[]>([]);
  const [asking, setAsking] = useState(false);
  const unsaved = names.length > 0;
  const list = JSON.stringify(names);

  useEffect(() => {
    if (key) setBefore(read(key));
  }, [key]);

  useEffect(() => {
    if (!key || !unsaved) return;
    write(key, JSON.parse(list) as string[]);
    const ask = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", ask);
    return () => {
      window.removeEventListener("beforeunload", ask);
    };
  }, [key, list, unsaved]);

  const [had, setHad] = useState(false);
  if (unsaved && !had) setHad(true);
  useEffect(() => {
    if (key && had && !unsaved) write(key, []);
  }, [had, key, unsaved]);

  const { completeLeave, abandonLeave } = useLeaveGuard(unsaved, () => setAsking(true), true);

  return (
    <>
      {before.length && !had ? (
        <div className="rounded-md border border-amber-500/40 bg-amber-100 px-3 py-2 text-sm text-amber-800" role="status" data-testid="unsaved-before">
          <p className="font-semibold">{countNoun(before.length, "file")} didn&apos;t get saved last time</p>
          <p className="mt-1 max-h-24 overflow-y-auto [overflow-wrap:anywhere]">{before.join(", ")}</p>
          <button
            type="button"
            className={rowAction("neutral", "mt-2 bg-card")}
            onClick={() => {
              if (key) write(key, []);
              setBefore([]);
            }}
          >
            Dismiss
          </button>
        </div>
      ) : null}
      <ConfirmDialog
        open={asking}
        tone="danger"
        icon={<AlertTriangle className="h-4 w-4" aria-hidden />}
        title={`Leave? ${countNoun(names.length, "file")} ${names.length === 1 ? "isn't" : "aren't"} saved yet`}
        body={sending ? "The upload stops when you leave this page. What is saved stays saved." : "You would have to choose them again."}
        confirmLabel="Leave"
        cancelLabel="Stay"
        onCancel={() => {
          setAsking(false);
          abandonLeave();
        }}
        onConfirm={() => {
          setAsking(false);
          completeLeave();
        }}
      />
    </>
  );
}
