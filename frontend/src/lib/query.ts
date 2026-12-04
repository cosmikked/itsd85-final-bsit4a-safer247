export type QueryValue = string | number | boolean | null | undefined;

/** Build `?a=1&b=2`, skipping empty values. Returns "" when nothing is set. */
export function buildQuery(params: Record<string, QueryValue>): string {
  const qs = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value === null || value === undefined || value === "") continue;
    qs.set(key, String(value));
  }
  const s = qs.toString();
  return s ? `?${s}` : "";
}
