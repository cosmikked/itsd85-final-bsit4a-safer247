import { ArrowDownLeft, ArrowUpRight, RotateCw } from "lucide-react";
import { SearchBox } from "@/components/SearchBox";
import { FilterSelect } from "@/components/FilterSelect";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { TxStatusBadge } from "@/features/messaging/TxStatusBadge";
import { DIRECTION_OPTIONS, STATUS_OPTIONS, type MsgKey } from "@/features/messaging/messageFilters";
import { formatDateTime, timeAgo } from "@/lib/format";
import type { ApiState } from "@/hooks/use-api";
import type { ListEnvelope, Message } from "@/types/api";

interface Props {
  list: ApiState<ListEnvelope<Message>>;
  values: Record<MsgKey, string>;
  update: (patch: Partial<Record<MsgKey, string>>) => void;
  clear: (keys: readonly MsgKey[]) => void;
  busy: boolean;
  onOpen: (id: string) => void;
  onResend: (id: string) => void;
}

export function MessageHistory({ list, values, update, clear, busy, onOpen, onResend }: Props) {
  const rows = list.data?.data ?? [];
  const meta = list.data?.meta;
  const filtered = Boolean(values.dir || values.tx || values.q);

  return (
    <Card aria-busy={list.loading}>
      <CardHeader>
        <CardTitle>Message Log</CardTitle>
        <CardDescription>Every broadcast sent from HQ and every message received over radio.</CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-4">
        <div className="grid gap-3 sm:grid-cols-3">
          <SearchBox
            id="msg-search"
            label="Search"
            placeholder="Message text or packet"
            value={values.q}
            onCommit={(q) => update({ q })}
          />
          <FilterSelect
            id="msg-dir"
            label="Direction"
            value={values.dir}
            options={DIRECTION_OPTIONS}
            onChange={(dir) => update({ dir })}
          />
          <FilterSelect
            id="msg-tx"
            label="Status"
            value={values.tx}
            options={STATUS_OPTIONS}
            onChange={(tx) => update({ tx })}
          />
        </div>
        {filtered && (
          <Button variant="ghost" size="sm" className="w-fit" onClick={() => clear(["dir", "tx", "q"])}>
            Clear Filters
          </Button>
        )}

        {list.error ? (
          <div role="alert" className="flex flex-wrap items-center justify-between gap-2 text-sm text-destructive">
            Could not load messages: {list.error.message}
            <Button size="sm" variant="outline" onClick={list.reload}>
              Retry
            </Button>
          </div>
        ) : !list.loading && rows.length === 0 ? (
          <p className="py-8 text-center text-muted-foreground">
            {filtered ? "No messages match these filters." : "No messages yet. Compose a broadcast to get started."}
          </p>
        ) : (
          <div className={list.loading && list.data ? "opacity-60 transition-opacity" : undefined}>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Direction</TableHead>
                  <TableHead>Message</TableHead>
                  <TableHead className="hidden md:table-cell">From</TableHead>
                  <TableHead>Status</TableHead>
                  <TableHead className="text-right">When</TableHead>
                  <TableHead className="w-10">
                    <span className="sr-only">Actions</span>
                  </TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {rows.map((m) => {
                  const out = m.direction === "outgoing";
                  const when = m.received_at ?? m.sent_at ?? m.created_at;
                  return (
                    <TableRow key={m.id}>
                      <TableCell>
                        <span className="inline-flex items-center gap-1 text-xs font-medium">
                          {out ? <ArrowUpRight aria-hidden className="size-3.5" /> : <ArrowDownLeft aria-hidden className="size-3.5" />}
                          {out ? "Out" : "In"}
                        </span>
                      </TableCell>
                      <TableCell className="max-w-[16rem] sm:max-w-sm">
                        <button
                          type="button"
                          onClick={() => onOpen(m.id)}
                          className="block max-w-full truncate rounded-sm text-left text-primary hover:underline"
                          title={m.body}
                        >
                          {m.body}
                        </button>
                      </TableCell>
                      <TableCell className="tabular hidden md:table-cell">
                        {out ? (m.sender_username ?? "HQ") : (m.sender_call_sign ?? "Unknown")}
                      </TableCell>
                      <TableCell>
                        <TxStatusBadge status={m.transmission_status} />
                      </TableCell>
                      <TableCell className="tabular text-right" title={formatDateTime(when)}>
                        {timeAgo(when)}
                      </TableCell>
                      <TableCell>
                        {out && (
                          <Button
                            variant="ghost"
                            size="icon-sm"
                            disabled={busy}
                            aria-label="Resend message"
                            onClick={() => onResend(m.id)}
                          >
                            <RotateCw />
                          </Button>
                        )}
                      </TableCell>
                    </TableRow>
                  );
                })}
              </TableBody>
            </Table>
          </div>
        )}

        {meta && meta.total > 0 && (
          <nav aria-label="Pagination" className="flex flex-wrap items-center justify-between gap-2">
            <p className="tabular text-xs text-muted-foreground" aria-live="polite">
              {(meta.page - 1) * meta.limit + 1}–{Math.min(meta.page * meta.limit, meta.total)} of {meta.total}
            </p>
            <div className="flex items-center gap-2">
              <Button variant="outline" size="sm" disabled={meta.page <= 1} onClick={() => update({ page: String(meta.page - 1) })}>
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
      </CardContent>
    </Card>
  );
}
