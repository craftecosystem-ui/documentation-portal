export function isPlaceholderRecord(record: object | null | undefined): boolean {
  return Boolean(record) && (record as { isPlaceholder?: unknown }).isPlaceholder === true;
}
