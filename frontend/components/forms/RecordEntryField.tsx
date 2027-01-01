"use client";

import { useMemo } from "react";

import { Field } from "@/components/FormControls";
import { CraftSelect } from "@/components/forms/CraftSelect";
import { FieldBlock } from "@/components/tasks/TaskPrimitives";
import { CappedListNotice } from "@/components/data/CappedListNotice";
import { useRecordOffPage } from "@/components/forms/recordPickers";
import { useServerSearchList } from "@/components/forms/useServerSearchList";
import { ComboBox, Dropdown } from "@/components/ui/Dropdown";
import { toolArtisanNames } from "@/lib/toolArtisans";
import { workshopDisplayTitle } from "@/lib/workshopTitle";

export const LINK_TYPES: Array<{ value: string; label: string }> = [
  { value: "artisan", label: "Artisan" },
  { value: "workshop", label: "Workshop" },
  { value: "craft", label: "Craft" },
  { value: "tool", label: "Tool" },
  { value: "product", label: "Product" },
  { value: "process", label: "Process" },
  { value: "questionnaire", label: "Questionnaire" },
  { value: "media", label: "Miscellaneous Media" }
];

export const LINK_TYPE_LABEL = new Map(LINK_TYPES.map((t) => [t.value, t.label]));

type ProcessListItem = {
  id: string;
  name: string;
  product?: { productName?: string | null } | null;
  createdAt?: string;
};

const LINK_ENDPOINT: Record<string, string> = {
  artisan: "/artisans",
  workshop: "/workshops",
  craft: "/crafts",
  tool: "/tools",
  product: "/products",
  process: "/processes",
  questionnaire: "/questionnaire/interviews",
  media: "/media"
};

type EntryRow = { id: string; createdAt?: string } & Record<string, unknown>;

function entryLabel(type: string, row: EntryRow): string {
  const text = (value: unknown) => (typeof value === "string" ? value.trim() : "");
  switch (type) {
    case "artisan":
      return [text(row.name), text(row.place)].filter(Boolean).join(" · ") || "Artisan";
    case "workshop":
      return workshopDisplayTitle({ title: text(row.title), date: text(row.date) || null, place: text(row.place) || null });
    case "craft":
      return [text(row.name), text(row.place)].filter(Boolean).join(" · ") || "Craft";
    case "tool":
      return [text(row.toolkitName), toolArtisanNames(row as unknown as Parameters<typeof toolArtisanNames>[0]) ?? ""].filter(Boolean).join(" · ") || "Tool";
    case "product":
      return [text(row.productName), text(row.artisanName)].filter(Boolean).join(" · ") || "Product";
    case "process": {
      const product = row.product as ProcessListItem["product"];
      return [text(row.name), text(product?.productName)].filter(Boolean).join(" · ") || "Process";
    }
    case "questionnaire":
      return text(row.title) || "Untitled interview";
    case "media": {
      const linked = text(row.linkedRecordType);
      const tag = linked ? linked.charAt(0).toUpperCase() + linked.slice(1) : null;
      return [text(row.originalFilename) || "Media", text(row.mediaType), tag].filter(Boolean).join(" · ");
    }
    default:
      return row.id;
  }
}

export function useRecordEntries(type: string) {
  return useServerSearchList<EntryRow>(type && type !== "craft" ? (LINK_ENDPOINT[type] ?? null) : null, "entries");
}

export function RecordEntryField({
  type,
  value,
  onChange,
  entries,
  label
}: {
  type: string;
  value: string;
  onChange: (id: string) => void;
  entries: ReturnType<typeof useRecordEntries>;
  label: string;
}) {
  const offPage = useRecordOffPage<EntryRow>(LINK_ENDPOINT[type] ?? "/media", value, entries.items);
  const options = useMemo(() => {
    const rows = offPage && !entries.items.some((row) => row.id === offPage.id) ? [offPage, ...entries.items] : entries.items;
    return rows.map((row) => ({ value: row.id, label: entryLabel(type, row) }));
  }, [entries.items, offPage, type]);
  if (!type) return null;
  if (type === "craft") {
    return (
      <FieldBlock label={label}>
        <CraftSelect name="linkedRecordId" ariaLabel={label} value={value} onChange={(next) => onChange(next)} />
      </FieldBlock>
    );
  }
  return (
    <Field label={label}>
      <ComboBox
        options={options}
        value={value}
        onChange={onChange}
        onSearch={entries.setQuery}
        placeholder={entries.state === "pending" ? "Loading…" : options.length === 0 ? "No entries for this type" : "Select an entry"}
        name="linkedRecordId"
      />
      {entries.searching ? <p className="mt-1 text-xs text-ink-500">Searching…</p> : null}
      <CappedListNotice cuts={[entries.cut]} />
    </Field>
  );
}
