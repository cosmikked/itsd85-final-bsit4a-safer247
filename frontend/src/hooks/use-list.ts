import { useApi, type ApiState } from "@/hooks/use-api";
import { buildQuery, type QueryValue } from "@/lib/query";
import type { ListEnvelope } from "@/types/api";

/**
 * GET a paginated list endpoint (`{ data, meta }`).
 * `params` carries `page`, `limit`, `sort`, `q` plus resource filters (PRD §7.1).
 */
export function useList<T>(path: string, params: Record<string, QueryValue>): ApiState<ListEnvelope<T>> {
  return useApi<ListEnvelope<T>>(`${path}${buildQuery(params)}`);
}
