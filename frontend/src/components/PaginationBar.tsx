import { Button } from "@/components/ui/button";
import type { ListMeta } from "@/types/api";

interface Props {
  meta: ListMeta;
  onPage: (page: number) => void;
}

/** "1–20 of 42" range plus Previous / Next, driven by the list envelope's `meta`. */
export function PaginationBar({ meta, onPage }: Props) {
  if (meta.total === 0) return null;
  return (
    <nav aria-label="Pagination" className="flex flex-wrap items-center justify-between gap-2">
      <p className="tabular text-xs text-muted-foreground" aria-live="polite">
        {(meta.page - 1) * meta.limit + 1}–{Math.min(meta.page * meta.limit, meta.total)} of {meta.total}
      </p>
      <div className="flex items-center gap-2">
        <Button variant="outline" size="sm" disabled={meta.page <= 1} onClick={() => onPage(meta.page - 1)}>
          Previous
        </Button>
        <span className="tabular text-xs">
          Page {meta.page} of {meta.total_pages}
        </span>
        <Button variant="outline" size="sm" disabled={meta.page >= meta.total_pages} onClick={() => onPage(meta.page + 1)}>
          Next
        </Button>
      </div>
    </nav>
  );
}
