export const RECORD_KINDS = ["artisan", "craft", "process", "product", "tool"] as const;

export type RecordKind = (typeof RECORD_KINDS)[number];

export const EDIT_QUERY_PARAM = "edit";

export function recordEditHref(kind: RecordKind, id: string): string {
  const encoded = encodeURIComponent(id);
  switch (kind) {
    case "craft":
      return `/crafts?${EDIT_QUERY_PARAM}=${encoded}`;
    case "process":
      return `/processes?${EDIT_QUERY_PARAM}=${encoded}`;
    case "artisan":
      return `/artisans/${encoded}/edit`;
    case "product":
      return `/products/${encoded}/edit`;
    case "tool":
      return `/tools/${encoded}/edit`;
  }
}

export function isInlineEditSurface(kind: RecordKind): boolean {
  return kind === "craft" || kind === "process";
}
