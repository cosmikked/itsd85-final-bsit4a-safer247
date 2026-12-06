import { Pencil, Plus, Trash2 } from "lucide-react";
import { useMemo, useState } from "react";
import { toast } from "sonner";
import { useAuth } from "@/auth/context";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { FilterSelect } from "@/components/FilterSelect";
import { SearchBox } from "@/components/SearchBox";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { TemplateFormDialog } from "@/features/templates/TemplateFormDialog";
import { useList } from "@/hooks/use-list";
import { useUrlParams } from "@/hooks/use-url-params";
import { api } from "@/lib/api";
import { formatDateTime } from "@/lib/format";
import type { AdvisoryTemplate } from "@/types/api";

const KEYS = ["q", "cat", "page"] as const;
const PAGE_SIZE = 10;

export default function TemplatesPage() {
  const { user } = useAuth();
  const isAdmin = user?.role === "admin";
  const { values, update, clear } = useUrlParams(KEYS, {});

  const list = useList<AdvisoryTemplate>("/advisory-templates", {
    page: Number(values.page) || 1,
    limit: PAGE_SIZE,
    q: values.q,
    category: values.cat,
  });
  // Unfiltered copy, only to offer the category choices.
  const everything = useList<AdvisoryTemplate>("/advisory-templates", { limit: 100 });
  const categories = useMemo(
    () => [...new Set((everything.data?.data ?? []).map((t) => t.category))].sort((a, b) => a.localeCompare(b)),
    [everything.data],
  );

  const [formOpen, setFormOpen] = useState(false);
  const [editing, setEditing] = useState<AdvisoryTemplate | undefined>(undefined);
  const [toDelete, setToDelete] = useState<AdvisoryTemplate | null>(null);

  const rows = list.data?.data ?? [];
  const meta = list.data?.meta;
  const filtered = Boolean(values.q || values.cat);

  function reloadAll() {
    list.reload();
    everything.reload();
  }

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Advisory Templates</h1>
          <p className="text-sm text-muted-foreground">Reusable broadcasts that appear as quick replies in Channels.</p>
        </div>
        <Button
          onClick={() => {
            setEditing(undefined);
            setFormOpen(true);
          }}
        >
          <Plus />
          New Template
        </Button>
      </div>

      <Card aria-busy={list.loading}>
        <CardHeader>
          <CardTitle>Templates</CardTitle>
          <CardDescription>Each message must be one line of plain text, up to 175 characters.</CardDescription>
        </CardHeader>
        <CardContent className="flex flex-col gap-4">
          <div className="grid gap-3 sm:grid-cols-2">
            <SearchBox
              id="tpl-search"
              label="Search"
              placeholder="Title, category or message"
              value={values.q}
              onCommit={(q) => update({ q })}
            />
            <FilterSelect
              id="tpl-cat"
              label="Category"
              value={values.cat}
              options={categories.map((c) => ({ value: c, label: c }))}
              onChange={(cat) => update({ cat })}
            />
          </div>
          {filtered && (
            <Button variant="ghost" size="sm" className="w-fit" onClick={() => clear(["q", "cat"])}>
              Clear Filters
            </Button>
          )}

          {list.error ? (
            <div role="alert" className="flex flex-wrap items-center justify-between gap-2 text-sm text-destructive">
              Could not load templates: {list.error.message}
              <Button size="sm" variant="outline" onClick={list.reload}>
                Retry
              </Button>
            </div>
          ) : !list.loading && rows.length === 0 ? (
            <p className="py-8 text-center text-muted-foreground">
              {filtered ? "No templates match these filters." : "No templates yet. Create one to get started."}
            </p>
          ) : (
            <div className={list.loading && list.data ? "opacity-60 transition-opacity" : undefined}>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>Title</TableHead>
                    <TableHead className="hidden md:table-cell">Category</TableHead>
                    <TableHead className="hidden sm:table-cell">Message</TableHead>
                    <TableHead className="hidden lg:table-cell">Updated</TableHead>
                    <TableHead className="w-24 text-right">
                      <span className="sr-only">Actions</span>
                    </TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {rows.map((t) => (
                    <TableRow key={t.id}>
                      <TableCell className="max-w-[14rem] font-medium">
                        <span className="block truncate">{t.title}</span>
                        <span className="block truncate text-xs font-normal text-muted-foreground md:hidden">{t.category}</span>
                        <span className="line-clamp-2 text-xs font-normal break-words text-muted-foreground sm:hidden">
                          {t.body}
                        </span>
                      </TableCell>
                      <TableCell className="hidden md:table-cell">{t.category}</TableCell>
                      <TableCell className="hidden max-w-md sm:table-cell">
                        <span className="block truncate" title={t.body}>
                          {t.body}
                        </span>
                      </TableCell>
                      <TableCell className="tabular hidden lg:table-cell">{formatDateTime(t.updated_at)}</TableCell>
                      <TableCell className="text-right">
                        <div className="flex justify-end gap-1">
                          <Button
                            variant="ghost"
                            size="icon-sm"
                            aria-label={`Edit template ${t.title}`}
                            onClick={() => {
                              setEditing(t);
                              setFormOpen(true);
                            }}
                          >
                            <Pencil />
                          </Button>
                          {isAdmin && (
                            <Button
                              variant="ghost"
                              size="icon-sm"
                              aria-label={`Delete template ${t.title}`}
                              onClick={() => setToDelete(t)}
                            >
                              <Trash2 className="text-destructive" />
                            </Button>
                          )}
                        </div>
                      </TableCell>
                    </TableRow>
                  ))}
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
        </CardContent>
      </Card>

      <TemplateFormDialog
        open={formOpen}
        onOpenChange={setFormOpen}
        template={editing}
        categories={categories}
        onSaved={(saved, created) => {
          toast.success(created ? `Template “${saved.title}” created` : `Template “${saved.title}” saved`);
          reloadAll();
        }}
      />

      <ConfirmDialog
        open={toDelete !== null}
        onOpenChange={(o) => !o && setToDelete(null)}
        title={`Delete “${toDelete?.title ?? ""}”?`}
        description="This removes the template for everyone. Messages already sent from it are not affected."
        confirmLabel="Delete"
        destructive
        onConfirm={async () => {
          if (!toDelete) return;
          await api.del(`/advisory-templates/${toDelete.id}`);
          toast.success(`Template “${toDelete.title}” deleted`);
          reloadAll();
        }}
      />
    </div>
  );
}
