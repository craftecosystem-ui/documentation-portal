"use client";

import { SearchableMultiSelect, SearchableSelect } from "@/components/ui/SearchableSelect";

export type ThemeOption = { value: string; label: string; hint?: string };

export type ThemeSearch = { term: string; onSearch: (term: string) => void; pending: boolean; truncated: boolean };

type Common = {
  options: ThemeOption[];
  search: ThemeSearch;
  placeholder: string;
  emptyLabel: string;
  ariaLabel: string;
  truncatedNote: string;
};

function flat(options: ThemeOption[]) {
  return options.map((option) => ({ value: option.value, label: option.hint ? `${option.label} · ${option.hint}` : option.label }));
}

function Note({ search, text }: { search: ThemeSearch; text: string }) {
  if (!search.truncated) return null;
  return <span className="text-xs text-ink-500">{text}</span>;
}

export function ThemeSearchSelect({
  value,
  onChange,
  clearable = false,
  options,
  search,
  placeholder,
  emptyLabel,
  ariaLabel,
  truncatedNote
}: Common & { value: string; onChange: (value: string) => void; clearable?: boolean }) {
  return (
    <>
      <SearchableSelect
        value={value}
        onChange={onChange}
        options={flat(options)}
        onSearch={search.onSearch}
        searchable
        clearable={clearable}
        placeholder={placeholder}
        emptyLabel={search.pending ? "Searching…" : emptyLabel}
        ariaLabel={ariaLabel}
      />
      <Note search={search} text={truncatedNote} />
    </>
  );
}

export function ThemeSearchMultiSelect({
  values,
  onChange,
  options,
  search,
  placeholder,
  emptyLabel,
  ariaLabel,
  truncatedNote
}: Common & { values: string[]; onChange: (values: string[]) => void }) {
  return (
    <>
      <SearchableMultiSelect
        values={values}
        onChange={onChange}
        options={flat(options)}
        onSearch={search.onSearch}
        searchable
        placeholder={placeholder}
        emptyLabel={search.pending ? "Searching…" : emptyLabel}
        ariaLabel={ariaLabel}
      />
      <Note search={search} text={truncatedNote} />
    </>
  );
}
