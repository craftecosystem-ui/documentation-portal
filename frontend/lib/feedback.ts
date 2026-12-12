import { apiFetchWithHeaders, buildQuery } from "@/lib/api";

export const FEEDBACK_PAGE_SIZE = 50;

export type FeedbackListPage<T> = { items: T[]; total: number | null };

export async function fetchFeedbackPage<T>(page: number): Promise<FeedbackListPage<T>> {
  const { body, headers } = await apiFetchWithHeaders<T[]>(
    `/feedback${buildQuery({ page, pageSize: FEEDBACK_PAGE_SIZE })}`
  );
  const total = Number.parseInt(headers.get("X-Total-Count") ?? "", 10);
  return { items: Array.isArray(body) ? body : [], total: Number.isFinite(total) && total >= 0 ? total : null };
}

export function feedbackHasMore(loaded: number, lastPageSize: number, total: number | null): boolean {
  return total !== null ? loaded < total : lastPageSize >= FEEDBACK_PAGE_SIZE;
}
