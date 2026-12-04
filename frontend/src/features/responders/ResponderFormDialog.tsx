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
import { useList } from "@/hooks/use-list";
import { api, ApiClientError } from "@/lib/api";
import type { Barangay, ResponderFull } from "@/types/api";

const TEAM_SUGGESTIONS = ["Fire", "Medical", "Rescue", "Police", "Barangay", "General"];
const NONE = "none";

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** Omit to onboard a new responder; pass one to edit (call sign is immutable). */
  responder?: ResponderFull;
  onSaved: (saved: ResponderFull, created: boolean) => void;
}

type Errors = Partial<Record<"call_sign" | "display_name" | "team_type" | "form", string>>;

function validateCallSign(raw: string): string | null {
  const v = raw.trim();
  if (!v) return "Enter a call sign.";
  if (v.length > 24) return "Call sign is at most 24 characters.";
  if (/[^\x20-\x7E]/.test(v)) return "Use plain letters, numbers and symbols only.";
  if (/[|[\]]/.test(v)) return "Call sign cannot contain | [ or ].";
  return null;
}

export function ResponderFormDialog({ open, onOpenChange, responder, onSaved }: Props) {
  const editing = responder !== undefined;
  const barangays = useList<Barangay>("/barangays", { limit: 100, sort: "name" });

  const [callSign, setCallSign] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [team, setTeam] = useState("General");
  const [barangayId, setBarangayId] = useState(NONE);
  const [errors, setErrors] = useState<Errors>({});
  const [pending, setPending] = useState(false);

  // Reset fields each time the dialog opens.
  useEffect(() => {
    if (!open) return;
    setCallSign(responder?.call_sign ?? "");
    setDisplayName(responder?.display_name ?? "");
    setTeam(responder?.team_type ?? "General");
    setBarangayId(responder?.assigned_barangay_id ? String(responder.assigned_barangay_id) : NONE);
    setErrors({});
  }, [open, responder]);

  const barangayItems = [
    { value: NONE, label: "None" },
    ...(barangays.data?.data ?? []).map((b) => ({ value: String(b.id), label: b.name })),
  ];

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    const errs: Errors = {};
    if (!editing) {
      const cs = validateCallSign(callSign);
      if (cs) errs.call_sign = cs;
    }
    if (!team.trim()) errs.team_type = "Enter a team type.";
    setErrors(errs);
    if (Object.keys(errs).length) return;

    setPending(true);
    try {
      const common = {
        display_name: displayName.trim() || null,
        team_type: team.trim(),
        assigned_barangay_id: barangayId === NONE ? null : Number(barangayId),
      };
      const saved = editing
        ? await api.patch<ResponderFull>(`/responders/${responder.id}`, common)
        : await api.post<ResponderFull>("/responders", { call_sign: callSign.trim(), ...common });
      onSaved(saved, !editing);
      onOpenChange(false);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 409) setErrors({ call_sign: err.message });
      else setErrors({ form: err instanceof ApiClientError ? err.message : "Could not save. Try again." });
    } finally {
      setPending(false);
    }
  }

  return (
    <Dialog open={open} onOpenChange={(o) => !pending && onOpenChange(o)}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{editing ? `Edit ${responder.call_sign}` : "Onboard Responder"}</DialogTitle>
          <DialogDescription>
            {editing
              ? "The call sign can’t be changed because it identifies this unit on the radio."
              : "Registers the unit and lets you print its onboarding QR card for the phone."}
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="r-callsign">Call Sign{editing ? "" : " *"}</Label>
            <Input
              id="r-callsign"
              className="tabular uppercase"
              value={editing ? responder.call_sign : callSign}
              onChange={(e) => setCallSign(e.target.value)}
              disabled={editing}
              maxLength={24}
              placeholder="FIRE-01"
              autoCapitalize="characters"
              aria-invalid={errors.call_sign ? true : undefined}
              aria-describedby={errors.call_sign ? "r-callsign-err" : undefined}
            />
            {errors.call_sign && (
              <p id="r-callsign-err" className="text-xs text-destructive">
                {errors.call_sign}
              </p>
            )}
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="r-name">Display Name</Label>
            <Input id="r-name" value={displayName} maxLength={120} onChange={(e) => setDisplayName(e.target.value)} />
          </div>
          <div className="grid gap-4 sm:grid-cols-2">
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="r-team">Team Type *</Label>
              <Input
                id="r-team"
                list="team-suggestions"
                value={team}
                maxLength={60}
                onChange={(e) => setTeam(e.target.value)}
                aria-invalid={errors.team_type ? true : undefined}
              />
              <datalist id="team-suggestions">
                {TEAM_SUGGESTIONS.map((t) => (
                  <option key={t} value={t} />
                ))}
              </datalist>
              {errors.team_type && <p className="text-xs text-destructive">{errors.team_type}</p>}
            </div>
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="r-barangay">Assigned Barangay</Label>
              <Select items={barangayItems} value={barangayId} onValueChange={(v) => setBarangayId(String(v ?? NONE))}>
                <SelectTrigger id="r-barangay" className="w-full">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  {barangayItems.map((b) => (
                    <SelectItem key={b.value} value={b.value}>
                      {b.label}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </div>
          </div>
          <div aria-live="polite">{errors.form && <p className="text-xs text-destructive">{errors.form}</p>}</div>
          <DialogFooter>
            <Button type="button" variant="ghost" disabled={pending} onClick={() => onOpenChange(false)}>
              Cancel
            </Button>
            <Button type="submit" disabled={pending}>
              {pending ? "Saving…" : editing ? "Save Changes" : "Onboard"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
