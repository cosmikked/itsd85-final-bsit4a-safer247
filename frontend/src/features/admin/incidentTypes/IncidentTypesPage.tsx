import { MoreHorizontal, Plus } from "lucide-react";
import { useState } from "react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { TypeFormDialog } from "@/features/admin/incidentTypes/TypeFormDialog";
import { useList } from "@/hooks/use-list";
import { api } from "@/lib/api";
import type { IncidentType } from "@/types/api";

// One request is enough: there are 5 baseline types plus a handful of custom ones.
const LIMIT = 100;

function usedBy(count: number): string {
  if (count === 0) return "Not used";
  return count === 1 ? "1 report" : `${count} reports`;
}

export default function IncidentTypesPage() {
  const list = useList<IncidentType>("/incident-types", { limit: LIMIT });

  const [formOpen, setFormOpen] = useState(false);
  const [editing, setEditing] = useState<IncidentType | undefined>(undefined);
  const [toDelete, setToDelete] = useState<IncidentType | null>(null);

  const rows = list.data?.data ?? [];

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Incident Types</h1>
          <p className="text-sm text-muted-foreground">The categories used to classify incident reports.</p>
        </div>
        <Button
          onClick={() => {
            setEditing(undefined);
            setFormOpen(true);
          }}
        >
          <Plus />
          New Type
        </Button>
      </div>

      <Card aria-busy={list.loading}>
        <CardHeader>
          <CardTitle>Types</CardTitle>
          <CardDescription>
            The five baseline types match the phone app and can’t be deleted. A custom type can be deleted only while no
            incident report uses it. Names can’t be changed after creation.
          </CardDescription>
        </CardHeader>
        <CardContent className="flex flex-col gap-4">
          {list.error ? (
            <div role="alert" className="flex flex-wrap items-center justify-between gap-2 text-sm text-destructive">
              Could not load incident types: {list.error.message}
              <Button size="sm" variant="outline" onClick={list.reload}>
                Retry
              </Button>
            </div>
          ) : !list.loading && rows.length === 0 ? (
            <p className="py-8 text-center text-muted-foreground">No incident types yet.</p>
          ) : (
            <div className={list.loading && list.data ? "opacity-60 transition-opacity" : undefined}>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>Type</TableHead>
                    <TableHead className="hidden sm:table-cell">Description</TableHead>
                    <TableHead className="hidden md:table-cell">Kind</TableHead>
                    <TableHead className="hidden md:table-cell">Used By</TableHead>
                    <TableHead className="text-right">
                      <span className="sr-only">Actions</span>
                    </TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {rows.map((t) => (
                    <TableRow key={t.id}>
                      <TableCell className="font-medium">
                        <span className="flex items-center gap-2">
                          <span
                            aria-hidden
                            className="size-3 shrink-0 rounded-full border border-foreground/10"
                            style={{ backgroundColor: t.color_hex }}
                          />
                          <span className="break-all">{t.name}</span>
                          <span className="sr-only">, colour {t.color_hex.toUpperCase()}</span>
                        </span>
                        {/* Narrow screens fold the hidden columns under the name. */}
                        {t.description && (
                          <span className="mt-1 line-clamp-2 block text-xs font-normal text-muted-foreground sm:hidden">
                            {t.description}
                          </span>
                        )}
                        <span className="mt-1 flex flex-wrap items-center gap-1 text-xs font-normal text-muted-foreground md:hidden">
                          <Badge variant={t.is_system ? "default" : "secondary"}>{t.is_system ? "System" : "Custom"}</Badge>
                          {usedBy(t.incident_count)}
                        </span>
                      </TableCell>
                      <TableCell className="hidden max-w-sm sm:table-cell">
                        <span className="line-clamp-2 break-words">{t.description ?? "—"}</span>
                      </TableCell>
                      <TableCell className="hidden md:table-cell">
                        <Badge variant={t.is_system ? "default" : "secondary"}>{t.is_system ? "System" : "Custom"}</Badge>
                      </TableCell>
                      <TableCell className="tabular hidden md:table-cell">{usedBy(t.incident_count)}</TableCell>
                      <TableCell>
                        <div className="flex justify-end">
                          <DropdownMenu>
                            <DropdownMenuTrigger
                              render={<Button variant="ghost" size="icon-sm" aria-label={`Actions for ${t.name}`} />}
                            >
                              <MoreHorizontal />
                            </DropdownMenuTrigger>
                            <DropdownMenuContent align="end" className="w-52">
                              <DropdownMenuItem
                                onClick={() => {
                                  setEditing(t);
                                  setFormOpen(true);
                                }}
                              >
                                Edit
                              </DropdownMenuItem>
                              {/* The 5 baseline types never offer Delete (the server answers 422). */}
                              {!t.is_system && (
                                <>
                                  <DropdownMenuSeparator />
                                  <DropdownMenuItem
                                    variant="destructive"
                                    disabled={t.incident_count > 0}
                                    onClick={() => setToDelete(t)}
                                  >
                                    {t.incident_count > 0 ? "Delete (in use)" : "Delete"}
                                  </DropdownMenuItem>
                                </>
                              )}
                            </DropdownMenuContent>
                          </DropdownMenu>
                        </div>
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </div>
          )}

          {list.data && (
            <p className="tabular text-xs text-muted-foreground" aria-live="polite">
              {list.data.meta.total} {list.data.meta.total === 1 ? "type" : "types"}
            </p>
          )}
        </CardContent>
      </Card>

      <TypeFormDialog
        open={formOpen}
        onOpenChange={setFormOpen}
        type={editing}
        onSaved={(saved, created) => {
          toast.success(created ? `Type “${saved.name}” created` : `Type “${saved.name}” saved`);
          list.reload();
        }}
      />

      <ConfirmDialog
        open={toDelete !== null}
        onOpenChange={(o) => !o && setToDelete(null)}
        title={`Delete “${toDelete?.name ?? ""}”?`}
        description="This removes the type for everyone. Radio reports that use this name will show as Unlisted until someone reclassifies them."
        confirmLabel="Delete"
        destructive
        onConfirm={async () => {
          if (!toDelete) return;
          await api.del(`/incident-types/${toDelete.id}`);
          toast.success(`Type “${toDelete.name}” deleted`);
          list.reload();
        }}
      />
    </div>
  );
}
