import { useCallback, useMemo } from "react";
import { useSearchParams } from "react-router-dom";

/**
 * Filter/sort/page state kept in the URL (`?q=fire&page=2`) so views survive refresh and can be shared.
 * Empty values are removed; any change other than `page` returns to page 1.
 */
export function useUrlParams<K extends string>(keys: readonly K[], defaults: Partial<Record<K, string>> = {}) {
  const [searchParams, setSearchParams] = useSearchParams();

  const values = useMemo(() => {
    const out = {} as Record<K, string>;
    for (const k of keys) out[k] = searchParams.get(k) ?? defaults[k] ?? "";
    return out;
    // eslint-disable-next-line react-hooks/exhaustive-deps -- keys/defaults are static per call site
  }, [searchParams]);

  const update = useCallback(
    (patch: Partial<Record<K, string>>) => {
      setSearchParams(
        (prev) => {
          const next = new URLSearchParams(prev);
          for (const [k, v] of Object.entries(patch) as [K, string | undefined][]) {
            if (!v || v === defaults[k] || (k === "page" && v === "1")) next.delete(k);
            else next.set(k, v);
          }
          if (!("page" in patch)) next.delete("page");
          return next;
        },
        { replace: true },
      );
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [setSearchParams],
  );

  const clear = useCallback(
    (clearKeys: readonly K[]) => {
      setSearchParams((prev) => {
        const next = new URLSearchParams(prev);
        for (const k of clearKeys) next.delete(k);
        next.delete("page");
        return next;
      });
    },
    [setSearchParams],
  );

  return { values, update, clear };
}
