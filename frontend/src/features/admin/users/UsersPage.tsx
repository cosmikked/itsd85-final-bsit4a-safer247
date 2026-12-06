import { MoreHorizontal, Plus } from "lucide-react";
import { useState } from "react";
import { toast } from "sonner";
import { useAuth } from "@/auth/context";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { FilterSelect } from "@/components/FilterSelect";
import { PaginationBar } from "@/components/PaginationBar";
import { SearchBox } from "@/components/SearchBox";
import { SortHead } from "@/components/SortHead";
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
import { ResetPasswordDialog } from "@/features/admin/users/ResetPasswordDialog";
import { UserFormDialog } from "@/features/admin/users/UserFormDialog";
import { useList } from "@/hooks/use-list";
import { useUrlParams } from "@/hooks/use-url-params";
import { api, ApiClientError } from "@/lib/api";
import { formatDateTime } from "@/lib/format";
import type { UserAccount } from "@/types/api";

const KEYS = ["q", "role", "status", "sort", "page"] as const;
const PAGE_SIZE = 20;

function RoleBadge({ role }: { role: UserAccount["role"] }) {
  return <Badge variant={role === "admin" ? "default" : "secondary"}>{role === "admin" ? "Admin" : "Dispatcher"}</Badge>;
}

function StatusBadge({ active }: { active: boolean }) {
  return <Badge variant={active ? "secondary" : "outline"}>{active ? "Active" : "Inactive"}</Badge>;
}

export default function UsersPage() {
  const { user: me } = useAuth();
  const { values, update, clear } = useUrlParams(KEYS, { sort: "username" });

  const list = useList<UserAccount>("/users", {
    page: Number(values.page) || 1,
    limit: PAGE_SIZE,
    q: values.q.trim(),
    role: values.role || undefined,
    is_active: values.status === "active" ? true : values.status === "inactive" ? false : undefined,
    sort: values.sort,
  });

  const [formOpen, setFormOpen] = useState(false);
  const [editing, setEditing] = useState<UserAccount | undefined>(undefined);
  const [resetFor, setResetFor] = useState<UserAccount | null>(null);
  const [toDeactivate, setToDeactivate] = useState<UserAccount | null>(null);
  const [toDelete, setToDelete] = useState<UserAccount | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);

  const rows = list.data?.data ?? [];
  const meta = list.data?.meta;
  const filtered = Boolean(values.q || values.role || values.status);

  function onSort(field: string) {
    update({ sort: values.sort === field ? `-${field}` : field });
  }

  async function reactivate(u: UserAccount) {
    setBusyId(u.id);
    try {
      await api.patch(`/users/${u.id}`, { is_active: true });
      toast.success(`${u.username} can sign in again`);
      list.reload();
    } catch (err) {
      toast.error(err instanceof ApiClientError ? err.message : "Could not reactivate. Try again.");
    } finally {
      setBusyId(null);
    }
  }

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Users</h1>
          <p className="text-sm text-muted-foreground">Command Center accounts for admins and dispatchers.</p>
        </div>
        <Button
          onClick={() => {
            setEditing(undefined);
            setFormOpen(true);
          }}
        >
          <Plus />
          New User
        </Button>
      </div>

      <Card aria-busy={list.loading}>
        <CardHeader>
          <CardTitle>Accounts</CardTitle>
          <CardDescription>
            Deactivate someone to stop them signing in and keep their history. Delete removes the account and the author
            name from anything they wrote.
          </CardDescription>
        </CardHeader>
        <CardContent className="flex flex-col gap-4">
          <div role="search" aria-label="Filter users" className="grid gap-3 sm:grid-cols-3">
            <SearchBox
              id="user-search"
              label="Search"
              placeholder="Username or full name"
              value={values.q}
              onCommit={(q) => update({ q })}
            />
            <FilterSelect
              id="user-role"
              label="Role"
              value={values.role}
              options={[
                { value: "admin", label: "Admin" },
                { value: "dispatcher", label: "Dispatcher" },
              ]}
              onChange={(role) => update({ role })}
            />
            <FilterSelect
              id="user-status"
              label="Status"
              value={values.status}
              options={[
                { value: "active", label: "Active" },
                { value: "inactive", label: "Inactive" },
              ]}
              onChange={(status) => update({ status })}
            />
          </div>
          {filtered && (
            <Button variant="ghost" size="sm" className="w-fit" onClick={() => clear(["q", "role", "status"])}>
              Clear Filters
            </Button>
          )}

          {list.error ? (
            <div role="alert" className="flex flex-wrap items-center justify-between gap-2 text-sm text-destructive">
              Could not load users: {list.error.message}
              <Button size="sm" variant="outline" onClick={list.reload}>
                Retry
              </Button>
            </div>
          ) : !list.loading && rows.length === 0 ? (
            <p className="py-8 text-center text-muted-foreground">
              {filtered ? "No users match these filters." : "No users yet."}
            </p>
          ) : (
            <div className={list.loading && list.data ? "opacity-60 transition-opacity" : undefined}>
              <Table>
                <TableHeader>
                  <TableRow>
                    <SortHead field="username" label="Username" sort={values.sort} onSort={onSort} />
                    <SortHead field="full_name" label="Full Name" sort={values.sort} onSort={onSort} className="hidden sm:table-cell" />
                    <SortHead field="role" label="Role" sort={values.sort} onSort={onSort} className="hidden md:table-cell" />
                    <TableHead className="hidden md:table-cell">Status</TableHead>
                    <SortHead field="created_at" label="Created" sort={values.sort} onSort={onSort} className="hidden lg:table-cell" />
                    <TableHead className="text-right">
                      <span className="sr-only">Actions</span>
                    </TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {rows.map((u) => {
                    const isSelf = u.id === me?.id;
                    const busy = busyId === u.id;
                    return (
                      <TableRow key={u.id}>
                        <TableCell className="font-medium">
                          <span className="flex flex-wrap items-center gap-1.5">
                            <span className="break-all">{u.username}</span>
                            {isSelf && <Badge variant="outline">You</Badge>}
                          </span>
                          {/* Narrow screens fold the hidden columns under the username. */}
                          <span className="mt-1 block text-xs font-normal text-muted-foreground sm:hidden">{u.full_name}</span>
                          <span className="mt-1 flex flex-wrap gap-1 md:hidden">
                            <RoleBadge role={u.role} />
                            <StatusBadge active={u.is_active} />
                          </span>
                        </TableCell>
                        <TableCell className="hidden sm:table-cell">{u.full_name}</TableCell>
                        <TableCell className="hidden md:table-cell">
                          <RoleBadge role={u.role} />
                        </TableCell>
                        <TableCell className="hidden md:table-cell">
                          <StatusBadge active={u.is_active} />
                        </TableCell>
                        <TableCell className="tabular hidden lg:table-cell">{formatDateTime(u.created_at)}</TableCell>
                        <TableCell>
                          <div className="flex justify-end">
                            <DropdownMenu>
                              <DropdownMenuTrigger
                                render={
                                  <Button
                                    variant="ghost"
                                    size="icon-sm"
                                    disabled={busy}
                                    aria-label={`Actions for ${u.username}`}
                                  />
                                }
                              >
                                <MoreHorizontal />
                              </DropdownMenuTrigger>
                              <DropdownMenuContent align="end" className="w-44">
                                <DropdownMenuItem
                                  onClick={() => {
                                    setEditing(u);
                                    setFormOpen(true);
                                  }}
                                >
                                  Edit
                                </DropdownMenuItem>
                                <DropdownMenuItem onClick={() => setResetFor(u)}>Reset Password</DropdownMenuItem>
                                {/* The server blocks self-deactivation and self-deletion, so don't offer them. */}
                                {!isSelf && (
                                  <>
                                    {u.is_active ? (
                                      <DropdownMenuItem onClick={() => setToDeactivate(u)}>Deactivate</DropdownMenuItem>
                                    ) : (
                                      <DropdownMenuItem onClick={() => reactivate(u)}>Reactivate</DropdownMenuItem>
                                    )}
                                    <DropdownMenuSeparator />
                                    <DropdownMenuItem variant="destructive" onClick={() => setToDelete(u)}>
                                      Delete
                                    </DropdownMenuItem>
                                  </>
                                )}
                              </DropdownMenuContent>
                            </DropdownMenu>
                          </div>
                        </TableCell>
                      </TableRow>
                    );
                  })}
                </TableBody>
              </Table>
            </div>
          )}

          {meta && <PaginationBar meta={meta} onPage={(p) => update({ page: String(p) })} />}
        </CardContent>
      </Card>

      <UserFormDialog
        open={formOpen}
        onOpenChange={setFormOpen}
        account={editing}
        isSelf={editing?.id === me?.id}
        onSaved={(saved, created) => {
          toast.success(created ? `User ${saved.username} created` : `User ${saved.username} saved`);
          list.reload();
        }}
      />

      <ResetPasswordDialog
        user={resetFor}
        onClose={() => setResetFor(null)}
        onSaved={(saved) => toast.success(`Password reset for ${saved.username}`)}
      />

      <ConfirmDialog
        open={toDeactivate !== null}
        onOpenChange={(o) => !o && setToDeactivate(null)}
        title={`Deactivate ${toDeactivate?.username ?? ""}?`}
        description="They can no longer sign in, and anyone signed in with this account is cut off on their next request. Their history stays. You can reactivate them later."
        confirmLabel="Deactivate"
        destructive
        onConfirm={async () => {
          if (!toDeactivate) return;
          await api.patch(`/users/${toDeactivate.id}`, { is_active: false });
          toast.success(`${toDeactivate.username} deactivated`);
          list.reload();
        }}
      />

      <ConfirmDialog
        open={toDelete !== null}
        onOpenChange={(o) => !o && setToDelete(null)}
        title={`Delete ${toDelete?.username ?? ""}?`}
        description="This permanently removes the account. Incident notes, messages and templates they created stay, but show no author. Deactivate instead if you want to keep the record."
        confirmLabel="Delete"
        destructive
        onConfirm={async () => {
          if (!toDelete) return;
          await api.del(`/users/${toDelete.id}`);
          toast.success(`User ${toDelete.username} deleted`);
          list.reload();
        }}
      />
    </div>
  );
}
