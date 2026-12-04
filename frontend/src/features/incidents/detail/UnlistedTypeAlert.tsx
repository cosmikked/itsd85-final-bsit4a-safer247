import { useState } from "react";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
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
import { api, ApiClientError } from "@/lib/api";
import type { IncidentDetail, IncidentType } from "@/types/api";

interface Props {
  incident: IncidentDetail;
  types: IncidentType[];
  isAdmin: boolean;
  onChanged: () => void;
}

/** Shown for RF reports whose type name matched no catalogue entry (`Unlisted: <name>`). */
export function UnlistedTypeAlert({ incident, types, isAdmin, onChanged }: Props) {
  const raw = incident.raw_incident_type_name ?? "Unknown";
  const [typeId, setTypeId] = useState("");
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [promoteOpen, setPromoteOpen] = useState(false);
  const [color, setColor] = useState("#0891b2");

  async function reclassify(id: string) {
    setPending(true);
    setError(null);
    try {
      await api.patch(`/incident-reports/${incident.id}`, { incident_type_id: Number(id) });
      onChanged();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : "Could not reclassify.");
    } finally {
      setPending(false);
    }
  }

  async function promote() {
    setPending(true);
    setError(null);
    try {
      const created = await api.post<IncidentType>("/incident-types", { name: raw, color_hex: color });
      await api.patch(`/incident-reports/${incident.id}`, { incident_type_id: created.id });
      setPromoteOpen(false);
      onChanged();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : "Could not add the type.");
    } finally {
      setPending(false);
    }
  }

  return (
    <Alert className="border-warning/40 bg-warning-soft text-on-warning-soft">
      <AlertTitle>Unlisted type: {raw}</AlertTitle>
      <AlertDescription className="flex flex-col gap-3 text-on-warning-soft">
        <span>The radio report used a type name that isn’t in the catalogue. Reclassify it to an existing type.</span>
        <div className="flex flex-wrap items-end gap-2">
          <div className="flex min-w-48 flex-col gap-1.5">
            <Label htmlFor="reclassify">Reclassify as</Label>
            <Select
              items={[{ value: "", label: "Choose type…" }, ...types.map((t) => ({ value: String(t.id), label: t.name }))]}
              value={typeId}
              onValueChange={(v) => setTypeId(v ? String(v) : "")}
            >
              <SelectTrigger id="reclassify" className="w-full bg-card">
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                {types.map((t) => (
                  <SelectItem key={t.id} value={String(t.id)}>
                    {t.name}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>
          <Button size="sm" disabled={!typeId || pending} onClick={() => reclassify(typeId)}>
            Reclassify
          </Button>
          {isAdmin && (
            <Button size="sm" variant="outline" disabled={pending} onClick={() => setPromoteOpen(true)}>
              Add “{raw}” as New Type
            </Button>
          )}
        </div>
        <div aria-live="polite">{error && <span className="text-xs text-destructive">{error}</span>}</div>
      </AlertDescription>

      <Dialog open={promoteOpen} onOpenChange={(o) => !pending && setPromoteOpen(o)}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Add “{raw}” as a New Incident Type</DialogTitle>
            <DialogDescription>
              Creates a custom type with this exact name (it can’t be renamed later) and reclassifies this incident.
              Future radio reports using this name will match it automatically.
            </DialogDescription>
          </DialogHeader>
          <div className="flex items-center gap-3">
            <Label htmlFor="type-color">Colour</Label>
            <Input
              id="type-color"
              type="color"
              value={color}
              onChange={(e) => setColor(e.target.value)}
              className="h-9 w-16 p-1"
            />
            <span className="tabular text-xs text-muted-foreground">{color.toUpperCase()}</span>
          </div>
          <div aria-live="polite">{error && <p className="text-xs text-destructive">{error}</p>}</div>
          <DialogFooter>
            <Button variant="ghost" disabled={pending} onClick={() => setPromoteOpen(false)}>
              Cancel
            </Button>
            <Button disabled={pending} onClick={promote}>
              {pending ? "Adding…" : "Add Type"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </Alert>
  );
}
