import { useEffect, useState, type FormEvent } from "react";
import { ColorField } from "@/components/ColorField";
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
import { Textarea } from "@/components/ui/textarea";
import { api, ApiClientError } from "@/lib/api";
import type { IncidentType } from "@/types/api";

const NAME_MAX = 24; // radio wire limit for <TYPE_NAME>
const DESC_MAX = 300;
const DEFAULT_COLOR = "#0891b2";

type Field = "name" | "description" | "color_hex" | "form";
type Errors = Partial<Record<Field, string>>;

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** Omit to create; pass one to edit (name is immutable). */
  type?: IncidentType;
  onSaved: (saved: IncidentType, created: boolean) => void;
}

/** Mirrors the backend: 1–24 printable ASCII characters, none of `|`, `[` or `]`. */
function validateName(raw: string): string | null {
  const v = raw.trim();
  if (!v) return "Enter a type name.";
  if (v.length > NAME_MAX) return `Use at most ${NAME_MAX} characters.`;
  if (/[^\x20-\x7E]/.test(v)) return "Use plain letters, numbers and punctuation only (no emoji or accented characters).";
  if (/[|[\]]/.test(v)) return "The name can’t contain | [ or ].";
  return null;
}

/** Copy field-level messages from a backend 422 (`details: [{ field, message }]`) onto the form. */
function fieldErrors(err: ApiClientError): Errors {
  const out: Errors = {};
  if (Array.isArray(err.details)) {
    for (const d of err.details as { field?: string; message?: string }[]) {
      const name = d.field?.split(".").pop();
      if (name === "name" || name === "description" || name === "color_hex") out[name] = d.message;
    }
  }
  return Object.keys(out).length ? out : { form: err.message };
}

export function TypeFormDialog({ open, onOpenChange, type, onSaved }: Props) {
  const editing = type !== undefined;
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [color, setColor] = useState(DEFAULT_COLOR);
  const [errors, setErrors] = useState<Errors>({});
  const [pending, setPending] = useState(false);

  // Reset the fields each time the dialog opens.
  useEffect(() => {
    if (!open) return;
    setName(type?.name ?? "");
    setDescription(type?.description ?? "");
    setColor(type?.color_hex.toLowerCase() ?? DEFAULT_COLOR);
    setErrors({});
  }, [open, type]);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    const errs: Errors = {};
    if (!editing) {
      const n = validateName(name);
      if (n) errs.name = n;
    }
    if (description.trim().length > DESC_MAX) errs.description = `Use at most ${DESC_MAX} characters.`;
    setErrors(errs);
    if (Object.keys(errs).length) return;

    setPending(true);
    try {
      const desc = description.trim();
      const saved = editing
        ? await api.patch<IncidentType>(`/incident-types/${type.id}`, {
            description: desc || null,
            color_hex: color,
          })
        : await api.post<IncidentType>("/incident-types", {
            name: name.trim(),
            description: desc || null,
            color_hex: color,
          });
      onSaved(saved, !editing);
      onOpenChange(false);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 409) setErrors({ name: err.message });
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
          <DialogTitle>{editing ? `Edit ${type.name}` : "New Incident Type"}</DialogTitle>
          <DialogDescription>
            {editing
              ? "The name can’t be changed because it is the label sent over the radio. You can change the description and colour."
              : "Radio reports that use this exact name (any letter case) will match it automatically. The name can’t be changed later."}
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="it-name">Name{editing ? "" : " *"}</Label>
            <Input
              id="it-name"
              value={editing ? type.name : name}
              onChange={(e) => setName(e.target.value)}
              disabled={editing}
              maxLength={NAME_MAX}
              autoComplete="off"
              placeholder="Earthquake"
              aria-invalid={errors.name ? true : undefined}
              aria-describedby={errors.name ? "it-name-err" : "it-name-hint"}
            />
            {errors.name ? (
              <p id="it-name-err" className="text-xs text-destructive">
                {errors.name}
              </p>
            ) : (
              !editing && (
                <p id="it-name-hint" className="tabular text-xs text-muted-foreground">
                  {name.trim().length}/{NAME_MAX}
                </p>
              )
            )}
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="it-desc">Description</Label>
            <Textarea
              id="it-desc"
              value={description}
              maxLength={DESC_MAX}
              rows={3}
              onChange={(e) => setDescription(e.target.value)}
              aria-invalid={errors.description ? true : undefined}
              aria-describedby={errors.description ? "it-desc-err" : undefined}
            />
            {errors.description && (
              <p id="it-desc-err" className="text-xs text-destructive">
                {errors.description}
              </p>
            )}
          </div>
          <div className="flex flex-col gap-1.5">
            <ColorField id="it-color" label="Colour" value={color} onChange={setColor} />
            {errors.color_hex && <p className="text-xs text-destructive">{errors.color_hex}</p>}
          </div>
          <div aria-live="polite">{errors.form && <p className="text-xs text-destructive">{errors.form}</p>}</div>
          <DialogFooter>
            <Button type="button" variant="ghost" disabled={pending} onClick={() => onOpenChange(false)}>
              Cancel
            </Button>
            <Button type="submit" disabled={pending}>
              {pending ? "Saving…" : editing ? "Save Changes" : "Create Type"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
