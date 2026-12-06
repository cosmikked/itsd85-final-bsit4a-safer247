import { useEffect, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { PasswordField } from "@/features/admin/users/PasswordField";
import { validatePassword } from "@/features/admin/users/password";
import { api, ApiClientError } from "@/lib/api";
import type { Role, UserAccount } from "@/types/api";

const ROLE_ITEMS: { value: Role; label: string }[] = [
  { value: "dispatcher", label: "Dispatcher" },
  { value: "admin", label: "Admin" },
];

type Field = "username" | "full_name" | "role" | "password" | "form";
type Errors = Partial<Record<Field, string>>;

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** Omit to create; pass one to edit (username is immutable). */
  account?: UserAccount;
  /** True when editing the signed-in admin: their own role can't be changed. */
  isSelf?: boolean;
  onSaved: (saved: UserAccount, created: boolean) => void;
}

/** Mirrors the backend's length rules and keeps usernames to plain, shareable characters. */
function validateUsername(raw: string): string | null {
  const v = raw.trim();
  if (v.length < 3) return "Use at least 3 characters.";
  if (v.length > 50) return "Use at most 50 characters.";
  if (!/^[A-Za-z0-9._-]+$/.test(v)) return "Use letters, numbers, dots, dashes or underscores only (no spaces).";
  return null;
}

/** Copy field-level messages from a backend 422 (`details: [{ field, message }]`) onto the form. */
function fieldErrors(err: ApiClientError): Errors {
  const out: Errors = {};
  if (Array.isArray(err.details)) {
    for (const d of err.details as { field?: string; message?: string }[]) {
      const name = d.field?.split(".").pop();
      if (name === "username" || name === "full_name" || name === "role" || name === "password") out[name] = d.message;
    }
  }
  return Object.keys(out).length ? out : { form: err.message };
}

export function UserFormDialog({ open, onOpenChange, account, isSelf = false, onSaved }: Props) {
  const editing = account !== undefined;
  const [username, setUsername] = useState("");
  const [fullName, setFullName] = useState("");
  const [role, setRole] = useState<Role>("dispatcher");
  const [password, setPassword] = useState("");
  const [errors, setErrors] = useState<Errors>({});
  const [pending, setPending] = useState(false);

  // Reset the fields each time the dialog opens.
  useEffect(() => {
    if (!open) return;
    setUsername(account?.username ?? "");
    setFullName(account?.full_name ?? "");
    setRole(account?.role ?? "dispatcher");
    setPassword("");
    setErrors({});
  }, [open, account]);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    const errs: Errors = {};
    if (!editing) {
      const u = validateUsername(username);
      if (u) errs.username = u;
      const p = validatePassword(password);
      if (p) errs.password = p;
    }
    if (!fullName.trim()) errs.full_name = "Enter the person’s full name.";
    else if (fullName.trim().length > 120) errs.full_name = "Use at most 120 characters.";
    setErrors(errs);
    if (Object.keys(errs).length) return;

    setPending(true);
    try {
      const saved = editing
        ? await api.patch<UserAccount>(`/users/${account.id}`, {
            full_name: fullName.trim(),
            // The server rejects self-demotion, so never send the role for your own row.
            ...(isSelf ? {} : { role }),
          })
        : await api.post<UserAccount>("/users", {
            username: username.trim(),
            full_name: fullName.trim(),
            role,
            password,
          });
      onSaved(saved, !editing);
      onOpenChange(false);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 409) setErrors({ username: err.message });
      else if (err instanceof ApiClientError) setErrors(fieldErrors(err));
      else setErrors({ form: "Could not save. Try again." });
    } finally {
      setPending(false);
    }
  }

  return (
    <Dialog open={open} onOpenChange={(o) => !pending && onOpenChange(o)}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{editing ? `Edit ${account.username}` : "New User"}</DialogTitle>
          <DialogDescription>
            {editing
              ? "The username can’t be changed. Use Reset Password to change the password."
              : "Creates a Command Center account. There is no self-registration, so hand the password over in person."}
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="u-username">Username{editing ? "" : " *"}</Label>
            <Input
              id="u-username"
              value={editing ? account.username : username}
              onChange={(e) => setUsername(e.target.value)}
              disabled={editing}
              maxLength={50}
              autoComplete="off"
              autoCapitalize="none"
              spellCheck={false}
              aria-invalid={errors.username ? true : undefined}
              aria-describedby={errors.username ? "u-username-err" : undefined}
            />
            {errors.username && (
              <p id="u-username-err" className="text-xs text-destructive">
                {errors.username}
              </p>
            )}
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="u-name">Full Name *</Label>
            <Input
              id="u-name"
              value={fullName}
              maxLength={120}
              onChange={(e) => setFullName(e.target.value)}
              aria-invalid={errors.full_name ? true : undefined}
              aria-describedby={errors.full_name ? "u-name-err" : undefined}
            />
            {errors.full_name && (
              <p id="u-name-err" className="text-xs text-destructive">
                {errors.full_name}
              </p>
            )}
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="u-role">Role *</Label>
            <Select items={ROLE_ITEMS} value={role} disabled={isSelf} onValueChange={(v) => setRole(v as Role)}>
              <SelectTrigger id="u-role" className="w-full">
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                {ROLE_ITEMS.map((r) => (
                  <SelectItem key={r.value} value={r.value}>
                    {r.label}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
            <p className="text-xs text-muted-foreground">
              {isSelf
                ? "You can’t change your own role. Ask another admin."
                : "Admins manage users, responders and reference data. Dispatchers run incidents and radio."}
            </p>
            {errors.role && <p className="text-xs text-destructive">{errors.role}</p>}
          </div>
          {!editing && (
            <PasswordField id="u-password" label="Password *" value={password} onChange={setPassword} error={errors.password} />
          )}
          <div aria-live="polite">{errors.form && <p className="text-xs text-destructive">{errors.form}</p>}</div>
          <DialogFooter>
            <Button type="button" variant="ghost" disabled={pending} onClick={() => onOpenChange(false)}>
              Cancel
            </Button>
            <Button type="submit" disabled={pending}>
              {pending ? "Saving…" : editing ? "Save Changes" : "Create User"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
