import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { ArrowDown, ArrowUp, ArrowUpDown, Check, Plus, QrCode, Search } from "lucide-react";
import { useAuth } from "@/auth/context";
import { FilterSelect } from "@/components/FilterSelect";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useDebouncedValue } from "@/hooks/use-debounced-value";
import { useList } from "@/hooks/use-list";
import { useUrlParams } from "@/hooks/use-url-params";
import { api } from "@/lib/api";
import { timeAgo } from "@/lib/format";
import { OnboardingQrDialog } from "@/features/responders/OnboardingQrDialog";
import { ResponderBadges } from "@/features/responders/ResponderBadges";
import { ResponderFormDialog } from "@/features/responders/ResponderFormDialog";
import type { ResponderFull } from "@/types/api";

const KEYS = ["q", "reg", "active", "sort", "page"] as const;
const PAGE_SIZE = 20;

function SortHead({
  field,
  label,
  sort,
  onSort,
}: {
  field: string;
  label: string;
  sort: string;
  onSort: (f: string) => void;
}) {
  const active = sort === field || sort === `-${field}`;
  const desc = sort === `-${field}`;
  const Icon = !active ? ArrowUpDown : desc ? ArrowDown : ArrowUp;
  return (
    <TableHead aria-sort={!active ? "none" : desc ? "descending" : "ascending"}>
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

export default function ResponderDirectoryPage() {
  const { user } = useAuth();
  const isAdmin = user?.role === "admin";
  const { values, update, clear } = useUrlParams(KEYS, { sort: "call_sign" });
  const page = Math.max(1, Number.parseInt(values.page || "1", 10) || 1);

  const [search, setSearch] = useState(values.q);
  const debounced = useDebouncedValue(search, 300);
  useEffect(() => {
    if (debounced !== values.q) update({ q: debounced });
    // eslint-disable-next-line react-hooks/exhaustive-deps -- only react to the debounced text
  }, [debounced]);
  useEffect(() => setSearch(values.q), [values.q]);

  const list = useList<ResponderFull>("/responders", {
    q: values.q.trim(),
    is_registered: values.reg === "registered" ? true : values.reg === "unregistered" ? false : undefined,
    is_active: values.active === "active" ? true : values.active === "inactive" ? false : undefined,
    sort: values.sort,
    page,
    limit: PAGE_SIZE,
  });

  const [formOpen, setFormOpen] = useState(false);
  const [qrFor, setQrFor] = useState<ResponderFull | null>(null);
  const [approving, setApproving] = useState<string | null>(null);

  const rows = list.data?.data ?? [];
  const meta = list.data?.meta;
  const filtered = Boolean(values.q || values.reg || values.active);

  function onSort(field: string) {
    if (values.sort === field) update({ sort: `-${field}` });
    else update({ sort: field });
  }

  async function approve(r: ResponderFull) {
    setApproving(r.id);
    try {
      await api.patch(`/responders/${r.id}`, { is_registered: true });
      list.reload();
    } finally {
      setApproving(null);
    }
  }

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h1 className="text-2xl font-bold tracking-tight">Field Responders</h1>
        {isAdmin && (
          <Button onClick={() => setFormOpen(true)}>
            <Plus />
            Onboard Responder
          </Button>
        )}
      </div>

      <form
        role="search"
        aria-label="Filter responders"
        className="grid gap-3 rounded-lg border bg-card p-4 sm:grid-cols-2 lg:grid-cols-4"
        onSubmit={(e) => e.preventDefault()}
      >
        <div className="flex min-w-0 flex-col gap-1.5">
          <Label htmlFor="resp-search">Search</Label>
          <div className="relative">
            <Search aria-hidden className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
            <Input
              id="resp-search"
              type="search"
              className="pl-8"
              placeholder="Call sign, name, team"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
          </div>
        </div>
        <FilterSelect
          id="resp-reg"
          label="Registration"
          value={values.reg}
          options={[
            { value: "registered", label: "Registered" },
            { value: "unregistered", label: "Unregistered" },
          ]}
          onChange={(reg) => update({ reg })}
        />
        <FilterSelect
          id="resp-active"
          label="Activity"
          value={values.active}
          options={[
            { value: "active", label: "Active" },
            { value: "inactive", label: "Inactive" },
          ]}
          onChange={(active) => update({ active })}
        />
        <div className="flex items-end">
          <Button type="button" variant="ghost" disabled={!filtered} onClick={() => clear(["q", "reg", "active"])}>
            Clear Filters
          </Button>
        </div>
      </form>

      {list.error && (
        <Card role="alert">
          <CardHeader>
            <CardTitle>Could Not Load Responders</CardTitle>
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
              <p className="py-8 text-center text-muted-foreground">
                {filtered ? "No responders match these filters." : "No responders yet."}
              </p>
            ) : (
              <Table>
                <TableHeader>
                  <TableRow>
                    <SortHead field="call_sign" label="Call Sign" sort={values.sort} onSort={onSort} />
                    <SortHead field="display_name" label="Name" sort={values.sort} onSort={onSort} />
                    <SortHead field="team_type" label="Team" sort={values.sort} onSort={onSort} />
                    <TableHead className="hidden lg:table-cell">Barangay</TableHead>
                    <TableHead>Status</TableHead>
                    <SortHead field="last_seen_at" label="Last Seen" sort={values.sort} onSort={onSort} />
                    {isAdmin && (
                      <TableHead className="text-right">
                        <span className="sr-only">Actions</span>
                      </TableHead>
                    )}
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {rows.map((r) => (
                    <TableRow key={r.id}>
                      <TableCell className="tabular font-medium">
                        <Link to={`/responders/${r.id}`} className="text-primary hover:underline">
                          {r.call_sign}
                        </Link>
                      </TableCell>
                      <TableCell>{r.display_name ?? "—"}</TableCell>
                      <TableCell>{r.team_type}</TableCell>
                      <TableCell className="hidden lg:table-cell">
                        {r.latest_location?.barangay_name ?? r.assigned_barangay_name ?? "—"}
                      </TableCell>
                      <TableCell>
                        <ResponderBadges r={r} />
                      </TableCell>
                      <TableCell className="tabular">{r.last_seen_at ? timeAgo(r.last_seen_at) : "Never"}</TableCell>
                      {isAdmin && (
                        <TableCell>
                          <div className="flex justify-end gap-1">
                            {!r.is_registered && (
                              <Button
                                size="sm"
                                variant="outline"
                                disabled={approving === r.id}
                                onClick={() => approve(r)}
                              >
                                <Check />
                                Approve
                              </Button>
                            )}
                            <Button
                              size="icon-sm"
                              variant="ghost"
                              aria-label={`Onboarding QR for ${r.call_sign}`}
                              onClick={() => setQrFor(r)}
                            >
                              <QrCode />
                            </Button>
                          </div>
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
              onClick={() => update({ page: String(meta.page - 1) })}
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
              onClick={() => update({ page: String(meta.page + 1) })}
            >
              Next
            </Button>
          </div>
        </nav>
      )}

      <ResponderFormDialog
        open={formOpen}
        onOpenChange={setFormOpen}
        onSaved={(saved) => {
          list.reload();
          // Straight to the QR card: onboarding is create → print → hand over.
          setQrFor(saved);
        }}
      />
      <OnboardingQrDialog responder={qrFor} onClose={() => setQrFor(null)} />
    </div>
  );
}
