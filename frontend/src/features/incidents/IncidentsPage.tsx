import { useCallback, useMemo, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { ArrowDown, ArrowUp, ArrowUpDown, Download, Plus, Trash2 } from "lucide-react";
import { useAuth } from "@/auth/context";
import { IncidentTypeLabel } from "@/components/IncidentTypeLabel";
import { StatusBadge } from "@/components/StatusBadge";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useList } from "@/hooks/use-list";
import { formatDateTime, timeAgo } from "@/lib/format";
import { DeleteIncidentDialog } from "@/features/incidents/DeleteIncidentDialog";
import { ExportDialog } from "@/features/incidents/ExportDialog";
import { FilterBar } from "@/features/incidents/FilterBar";
import {
  DEFAULT_SORT,
  FILTER_KEYS,
  PAGE_SIZE,
  filtersToApi,
  readFilters,
  type IncidentFilters,
} from "@/features/incidents/filters";
import type { Barangay, IncidentReport, IncidentType } from "@/types/api";

function SortHead({
  field,
  label,
  sort,
  onSort,
  className,
}: {
  field: string;
  label: string;
  sort: string;
  onSort: (field: string) => void;
  className?: string;
}) {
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

export default function IncidentsPage() {
  const { user } = useAuth();
  const isAdmin = user?.role === "admin";
  const [searchParams, setSearchParams] = useSearchParams();
  const filters = useMemo(() => readFilters(searchParams), [searchParams]);

  const apiParams = useMemo(() => filtersToApi(filters), [filters]);
  const list = useList<IncidentReport>("/incident-reports", { ...apiParams, page: filters.page, limit: PAGE_SIZE });
  const types = useList<IncidentType>("/incident-types", { limit: 100 });
  const barangays = useList<Barangay>("/barangays", { limit: 100, sort: "name" });

  const [exportOpen, setExportOpen] = useState(false);
  const [toDelete, setToDelete] = useState<IncidentReport | null>(null);

  const update = useCallback(
    (patch: Partial<IncidentFilters>) => {
      setSearchParams(
        (prev) => {
          const next = new URLSearchParams(prev);
          for (const [k, v] of Object.entries(patch)) {
            const empty = v === "" || v === undefined || (k === "page" && v === 1) || (k === "sort" && v === DEFAULT_SORT);
            if (empty) next.delete(k);
            else next.set(k, String(v));
          }
          if (!("page" in patch)) next.delete("page"); // any filter/sort change returns to page 1
          return next;
        },
        { replace: true },
      );
    },
    [setSearchParams],
  );

  const clear = useCallback(() => {
    setSearchParams((prev) => {
      const next = new URLSearchParams(prev);
      for (const k of FILTER_KEYS) if (k !== "sort") next.delete(k);
      return next;
    });
  }, [setSearchParams]);

  function onSort(field: string) {
    const current = filters.sort;
    if (current === field) update({ sort: `-${field}` });
    else if (current === `-${field}`) update({ sort: field });
    else update({ sort: field === "reported_at" ? `-${field}` : field });
  }

  const rows = list.data?.data ?? [];
  const meta = list.data?.meta;

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h1 className="text-2xl font-bold tracking-tight">Incident Reports</h1>
        <div className="flex gap-2">
          <Button variant="outline" onClick={() => setExportOpen(true)} disabled={!meta || meta.total === 0}>
            <Download />
            Export
          </Button>
          <Button render={<Link to="/incidents/new" />}>
            <Plus />
            New Incident
          </Button>
        </div>
      </div>

      <FilterBar
        filters={filters}
        types={types.data?.data ?? []}
        barangays={barangays.data?.data ?? []}
        onChange={update}
        onClear={clear}
      />

      {list.error && (
        <Card role="alert">
          <CardHeader>
            <CardTitle>Could Not Load Incidents</CardTitle>
            <CardDescription>{list.error.message}</CardDescription>
          </CardHeader>
          <CardContent>
            <Button onClick={list.reload}>Retry</Button>
          </CardContent>
        </Card>
      )}

      {!list.error && (
        <Card aria-busy={list.loading}>
          <CardContent className={list.loading && list.data ? "opacity-60 transition-opacity" : undefined}>
            {!list.loading && rows.length === 0 ? (
              <p className="py-8 text-center text-muted-foreground">No incidents match these filters.</p>
            ) : (
              <Table>
                <TableHeader>
                  <TableRow>
                    <SortHead field="report_code" label="Report" sort={filters.sort} onSort={onSort} />
                    <TableHead>Type</TableHead>
                    <TableHead className="hidden md:table-cell">Barangay</TableHead>
                    <TableHead className="hidden lg:table-cell">Reporter</TableHead>
                    <SortHead field="status" label="Status" sort={filters.sort} onSort={onSort} />
                    <TableHead className="hidden lg:table-cell">Assigned</TableHead>
                    <SortHead
                      field="reported_at"
                      label="Reported"
                      sort={filters.sort}
                      onSort={onSort}
                      className="text-right"
                    />
                    {isAdmin && <TableHead className="w-10">
                      <span className="sr-only">Actions</span>
                    </TableHead>}
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {rows.map((i) => (
                    <TableRow key={i.id}>
                      <TableCell className="tabular font-medium">
                        <Link to={`/incidents/${i.id}`} className="text-primary hover:underline">
                          {i.report_code}
                        </Link>
                      </TableCell>
                      <TableCell>
                        <IncidentTypeLabel incident={i} />
                      </TableCell>
                      <TableCell className="hidden md:table-cell">{i.barangay_name ?? "—"}</TableCell>
                      <TableCell className="hidden lg:table-cell">
                        <span className="tabular">{i.reporter_call_sign ?? "HQ (manual)"}</span>
                        {i.reporter_is_registered === false && (
                          <Badge
                            variant="outline"
                            className="ml-1.5 border-transparent bg-warning-soft text-on-warning-soft"
                          >
                            Unregistered
                          </Badge>
                        )}
                      </TableCell>
                      <TableCell>
                        <StatusBadge status={i.status} />
                      </TableCell>
                      <TableCell className="tabular hidden lg:table-cell">
                        {i.assigned_responder_call_sign ?? "—"}
                      </TableCell>
                      <TableCell className="tabular text-right" title={formatDateTime(i.reported_at)}>
                        {timeAgo(i.reported_at)}
                      </TableCell>
                      {isAdmin && (
                        <TableCell>
                          <Button
                            variant="ghost"
                            size="icon-sm"
                            aria-label={`Delete incident ${i.report_code}`}
                            onClick={() => setToDelete(i)}
                          >
                            <Trash2 className="text-destructive" />
                          </Button>
                        </TableCell>
                      )}
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            )}
          </CardContent>
        </Card>
      )}

      {meta && meta.total > 0 && (
        <nav aria-label="Pagination" className="flex flex-wrap items-center justify-between gap-2">
          <p className="tabular text-xs text-muted-foreground" aria-live="polite">
            {(meta.page - 1) * meta.limit + 1}–{Math.min(meta.page * meta.limit, meta.total)} of {meta.total}
          </p>
          <div className="flex items-center gap-2">
            <Button
              variant="outline"
              size="sm"
              disabled={meta.page <= 1}
              onClick={() => update({ page: meta.page - 1 })}
            >
              Previous
            </Button>
            <span className="tabular text-xs">
              Page {meta.page} of {meta.total_pages}
            </span>
            <Button
              variant="outline"
              size="sm"
              disabled={meta.page >= meta.total_pages}
              onClick={() => update({ page: meta.page + 1 })}
            >
              Next
            </Button>
          </div>
        </nav>
      )}

      <ExportDialog
        open={exportOpen}
        onOpenChange={setExportOpen}
        total={meta?.total ?? 0}
        apiParams={apiParams}
      />
      <DeleteIncidentDialog incident={toDelete} onClose={() => setToDelete(null)} onDeleted={list.reload} />
    </div>
  );
}
