import type { QueryValue } from "@/lib/query";

/** Filter/sort/page state; mirrored in the URL (`?status=open&page=2`) so views are shareable. */
export interface IncidentFilters {
  q: string;
  status: string; // "" = all
  type: string; // incident_type_id, "unlisted", or ""
  barangay: string;
  source: string;
  from: string; // YYYY-MM-DD (Asia/Manila)
  to: string;
  sort: string; // "-reported_at" etc.
  page: number;
}

export const PAGE_SIZE = 20;
export const DEFAULT_SORT = "-reported_at";

export const FILTER_KEYS = ["q", "status", "type", "barangay", "source", "from", "to", "sort", "page"] as const;

export function readFilters(sp: URLSearchParams): IncidentFilters {
  const page = Number.parseInt(sp.get("page") ?? "1", 10);
  return {
    q: sp.get("q") ?? "",
    status: sp.get("status") ?? "",
    type: sp.get("type") ?? "",
    barangay: sp.get("barangay") ?? "",
    source: sp.get("source") ?? "",
    from: sp.get("from") ?? "",
    to: sp.get("to") ?? "",
    sort: sp.get("sort") ?? DEFAULT_SORT,
    page: Number.isFinite(page) && page > 0 ? page : 1,
  };
}

/** Map UI filters to API query params (without page/limit). */
export function filtersToApi(f: IncidentFilters): Record<string, QueryValue> {
  return {
    q: f.q.trim(),
    status: f.status,
    incident_type_id: f.type && f.type !== "unlisted" ? f.type : undefined,
    unlisted_only: f.type === "unlisted" ? true : undefined,
    barangay_id: f.barangay,
    source: f.source,
    // Whole local days in Philippine time, sent as offset-aware ISO 8601.
    date_from: f.from ? `${f.from}T00:00:00+08:00` : undefined,
    date_to: f.to ? `${f.to}T23:59:59+08:00` : undefined,
    sort: f.sort,
  };
}

export function hasActiveFilters(f: IncidentFilters): boolean {
  return Boolean(f.q || f.status || f.type || f.barangay || f.source || f.from || f.to);
}
