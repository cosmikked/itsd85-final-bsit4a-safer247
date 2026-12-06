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
import { PasswordField } from "@/features/admin/users/PasswordField";
import { validatePassword } from "@/features/admin/users/password";
import { api, ApiClientError } from "@/lib/api";
import type { UserAccount } from "@/types/api";

interface Props {
  /** The account being reset; `null` keeps the dialog closed. */
  user: UserAccount | null;
  onClose: () => void;
  onSaved: (user: UserAccount) => void;
}

export function ResetPasswordDialog({ user, onClose, onSaved }: Props) {
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | undefined>();
  const [formError, setFormError] = useState<string | undefined>();
  const [pending, setPending] = useState(false);

  useEffect(() => {
    if (!user) return;
    setPassword("");
    setError(undefined);
    setFormError(undefined);
  }, [user]);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    if (!user) return;
    const problem = validatePassword(password);
    setError(problem ?? undefined);
    if (problem) return;

    setPending(true);
    setFormError(undefined);
    try {
      const saved = await api.patch<UserAccount>(`/users/${user.id}`, { password });
      onSaved(saved);
      onClose();
    } catch (err) {
      setFormError(err instanceof ApiClientError ? err.message : "Could not reset the password. Try again.");
    } finally {
      setPending(false);
    }
  }

  return (
    <Dialog open={user !== null} onOpenChange={(o) => !o && !pending && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Reset Password for {user?.username}</DialogTitle>
          <DialogDescription>
            Type a new password and hand it over in person. Anyone already signed in stays signed in until their session
            expires (up to 1 hour for the access token).
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
          <PasswordField id="reset-password" label="New Password *" value={password} onChange={setPassword} error={error} />
          <div aria-live="polite">{formError && <p className="text-xs text-destructive">{formError}</p>}</div>
          <DialogFooter>
            <Button type="button" variant="ghost" disabled={pending} onClick={onClose}>
              Cancel
            </Button>
            <Button type="submit" disabled={pending}>
              {pending ? "Saving…" : "Reset Password"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
