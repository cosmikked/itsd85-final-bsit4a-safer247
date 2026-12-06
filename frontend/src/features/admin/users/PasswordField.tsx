import { useState } from "react";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { PASSWORD_MAX } from "@/features/admin/users/password";

interface Props {
  id: string;
  label: string;
  value: string;
  onChange: (v: string) => void;
  error?: string;
}

/** Password input with a text Show/Hide toggle. Autocomplete is `new-password` so browsers don't fill the admin's own login. */
export function PasswordField({ id, label, value, onChange, error }: Props) {
  const [shown, setShown] = useState(false);
  const errId = `${id}-err`;
  return (
    <div className="flex flex-col gap-1.5">
      <Label htmlFor={id}>{label}</Label>
      <div className="relative">
        <Input
          id={id}
          type={shown ? "text" : "password"}
          autoComplete="new-password"
          className="pr-16"
          value={value}
          maxLength={PASSWORD_MAX}
          onChange={(e) => onChange(e.target.value)}
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? errId : undefined}
        />
        <button
          type="button"
          onClick={() => setShown((s) => !s)}
          aria-pressed={shown}
          aria-controls={id}
          className="absolute top-1/2 right-2 -translate-y-1/2 rounded px-1.5 py-0.5 text-xs font-medium text-primary hover:bg-muted"
        >
          {shown ? "Hide" : "Show"}
        </button>
      </div>
      {error && (
        <p id={errId} className="text-xs text-destructive">
          {error}
        </p>
      )}
    </div>
  );
}
