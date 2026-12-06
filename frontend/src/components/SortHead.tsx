import { ArrowDown, ArrowUp, ArrowUpDown } from "lucide-react";
import { TableHead } from "@/components/ui/table";

interface Props {
  /** API field name sent as `?sort=` (a leading `-` means descending). */
  field: string;
  label: string;
  /** Current `sort` value, e.g. `username` or `-created_at`. */
  sort: string;
  onSort: (field: string) => void;
  className?: string;
}

/** Table header cell that toggles sorting on one column and announces it via `aria-sort`. */
export function SortHead({ field, label, sort, onSort, className }: Props) {
  const active = sort === field || sort === `-${field}`;
  const desc = sort === `-${field}`;
  const Icon = !active ? ArrowUpDown : desc ? ArrowDown : ArrowUp;
  return (
    <TableHead className={className} aria-sort={!active ? "none" : desc ? "descending" : "ascending"}>
      <button
        type="button"
        onClick={() => onSort(field)}
        className="-ml-2 inline-flex items-center gap-1 rounded-md px-2 py-1 font-medium hover:bg-muted"
      >
        {label}
        <Icon aria-hidden className="size-3.5 text-muted-foreground" />
      </button>
    </TableHead>
  );
}
