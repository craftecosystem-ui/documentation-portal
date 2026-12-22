"use client";

import { useEffect, useMemo, useState } from "react";

import { SearchableMultiSelect, type SelectOption } from "@/components/ui/SearchableSelect";
import { ARCHIVE_IDS_MAX } from "@/lib/archive/api";
import { ASK_COPY } from "@/lib/archive/copy";
import { formatDate } from "@/lib/format";
import { questionnaireApi, type Session } from "@/lib/questionnaire/api";

const OPTION_PAGE = 40;
const TRUNCATED_NOTE = `Showing the latest ${OPTION_PAGE}. Type to find older ones.`;

function optionOf(session: Session): SelectOption {
  const when = session.sessionDate ?? session.startedAt;
  const detail = [session.workshop?.name, when ? formatDate(when) : null].filter(Boolean).join(" · ");
  const title = session.title || session.questionnaire.title;
  return { value: session.id, label: detail ? `${title} · ${detail}` : title };
}

export function InterviewPicker({ values, onChange }: { values: string[]; onChange: (ids: string[]) => void }) {
  const [term, setTerm] = useState("");
  const [found, setFound] = useState<SelectOption[]>([]);
  const [pending, setPending] = useState(true);
  const [truncated, setTruncated] = useState(false);
  const [known, setKnown] = useState<Record<string, SelectOption>>({});

  useEffect(() => {
    let cancelled = false;
    const timer = window.setTimeout(() => {
      questionnaireApi
        .sessions(term.trim() ? { q: term.trim() } : {}, { limit: OPTION_PAGE })
        .then((page) => {
          if (cancelled) return;
          const options = page.items.map(optionOf);
          setKnown((current) => ({ ...current, ...Object.fromEntries(options.map((option) => [option.value, option])) }));
          setFound(options);
          setTruncated(Boolean(page.nextCursor) || page.capped);
        })
        .catch(() => {
          if (cancelled) return;
          setFound([]);
          setTruncated(false);
        })
        .finally(() => {
          if (!cancelled) setPending(false);
        });
    }, 250);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [term]);

  const options = useMemo(() => {
    const ids = new Set(found.map((option) => option.value));
    const chosen = values.filter((id) => !ids.has(id) && known[id]).map((id) => known[id]);
    return [...chosen, ...found];
  }, [found, values, known]);

  function search(next: string) {
    if (next.trim() !== term.trim()) setPending(true);
    setTerm(next);
  }

  return (
    <div className="grid gap-1">
      <SearchableMultiSelect
        ariaLabel={ASK_COPY.pickInterviews}
        placeholder={ASK_COPY.pickInterviews}
        emptyLabel={pending ? "Searching…" : "No interviews found."}
        options={options}
        values={values}
        onChange={(next) => onChange(next.slice(0, ARCHIVE_IDS_MAX))}
        searchable
        onSearch={search}
        bulk={false}
      />
      {truncated ? <span className="text-xs text-ink-500">{TRUNCATED_NOTE}</span> : null}
    </div>
  );
}
