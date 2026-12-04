import { Search, X } from "lucide-react";
import { useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { useDebouncedValue } from "@/hooks/use-debounced-value";
import { hasActiveFilters, type IncidentFilters } from "@/features/incidents/filters";
import type { Barangay, IncidentType } from "@/types/api";

const ALL = "all";

interface Option {
  value: string;
  label: string;
}

function FilterSelect({
  id,
  label,
  value,
  options,
  onChange,
}: {
  id: string;
  label: string;
  value: string;
  options: Option[];
  onChange: (v: string) => void;
}) {
  const items = [{ value: ALL, label: `All ${label}` }, ...options];
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <Label htmlFor={id}>{label}</Label>
      <Select items={items} value={value || ALL} onValueChange={(v) => onChange(!v || v === ALL ? "" : String(v))}>
        <SelectTrigger id={id} className="w-full">
          <SelectValue />
        </SelectTrigger>
        <SelectContent>
          {items.map((o) => (
            <SelectItem key={o.value} value={o.value}>
              {o.label}
            </SelectItem>
          ))}
        </SelectContent>
      </Select>
    </div>
  );
}

const STATUS_OPTIONS: Option[] = [
  { value: "open", label: "Open" },
  { value: "dispatched", label: "Dispatched" },
  { value: "resolved", label: "Resolved" },
  { value: "dismissed", label: "Dismissed" },
];

const SOURCE_OPTIONS: Option[] = [
  { value: "rf_aprs", label: "RF (APRS)" },
  { value: "manual", label: "Manual (HQ)" },
];

interface Props {
  filters: IncidentFilters;
  types: IncidentType[];
  barangays: Barangay[];
  onChange: (patch: Partial<IncidentFilters>) => void;
  onClear: () => void;
}

export function FilterBar({ filters, types, barangays, onChange, onClear }: Props) {
  // Typing is local; the URL (and the request) only update after a short pause.
  const [search, setSearch] = useState(filters.q);
  const debounced = useDebouncedValue(search, 300);
  useEffect(() => {
    if (debounced !== filters.q) onChange({ q: debounced });
    // eslint-disable-next-line react-hooks/exhaustive-deps -- only react to the debounced text
  }, [debounced]);
  useEffect(() => setSearch(filters.q), [filters.q]);

  const typeOptions: Option[] = [
    ...types.map((t) => ({ value: String(t.id), label: t.name })),
    { value: "unlisted", label: "Unlisted (RF)" },
  ];

  return (
    <form
      role="search"
      aria-label="Filter incidents"
      className="flex flex-col gap-3 rounded-lg border bg-card p-4"
      onSubmit={(e) => e.preventDefault()}
    >
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <div className="flex min-w-0 flex-col gap-1.5 sm:col-span-2 lg:col-span-1">
          <Label htmlFor="inc-search">Search</Label>
          <div className="relative">
            <Search aria-hidden className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
            <Input
              id="inc-search"
              type="search"
              className="pl-8"
              placeholder="Code, details, location"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
          </div>
        </div>
        <FilterSelect
          id="inc-status"
          label="Status"
          value={filters.status}
          options={STATUS_OPTIONS}
          onChange={(status) => onChange({ status })}
        />
        <FilterSelect
          id="inc-type"
          label="Type"
          value={filters.type}
          options={typeOptions}
          onChange={(type) => onChange({ type })}
        />
        <FilterSelect
          id="inc-barangay"
          label="Barangay"
          value={filters.barangay}
          options={barangays.map((b) => ({ value: String(b.id), label: b.name }))}
          onChange={(barangay) => onChange({ barangay })}
        />
      </div>
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <FilterSelect
          id="inc-source"
          label="Source"
          value={filters.source}
          options={SOURCE_OPTIONS}
          onChange={(source) => onChange({ source })}
        />
        <div className="flex flex-col gap-1.5">
          <Label htmlFor="inc-from">From</Label>
          <Input
            id="inc-from"
            type="date"
            value={filters.from}
            max={filters.to || undefined}
            onChange={(e) => onChange({ from: e.target.value })}
          />
        </div>
        <div className="flex flex-col gap-1.5">
          <Label htmlFor="inc-to">To</Label>
          <Input
            id="inc-to"
            type="date"
            value={filters.to}
            min={filters.from || undefined}
            onChange={(e) => onChange({ to: e.target.value })}
          />
        </div>
        <div className="flex items-end">
          <Button type="button" variant="ghost" disabled={!hasActiveFilters(filters)} onClick={onClear}>
            <X />
            Clear Filters
          </Button>
        </div>
      </div>
    </form>
  );
}
