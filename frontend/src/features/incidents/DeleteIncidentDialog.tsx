import { useState } from "react";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { api, ApiClientError } from "@/lib/api";
import type { IncidentReport } from "@/types/api";

interface Props {
  incident: IncidentReport | null;
  onClose: () => void;
  onDeleted: () => void;
}

/** Admin-only hard delete (`DELETE /incident-reports/{id}` → 204). */
export function DeleteIncidentDialog({ incident, onClose, onDeleted }: Props) {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function confirm() {
    if (!incident) return;
    setPending(true);
    setError(null);
    try {
      await api.del(`/incident-reports/${incident.id}`);
      onDeleted();
      onClose();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : "Could not delete the incident.");
    } finally {
      setPending(false);
    }
  }

  return (
    <AlertDialog open={incident !== null} onOpenChange={(o) => !o && !pending && onClose()}>
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle>Delete Incident {incident?.report_code}?</AlertDialogTitle>
          <AlertDialogDescription>
            This permanently removes the incident and its operational notes. It cannot be undone. To keep the record,
            dismiss it instead.
          </AlertDialogDescription>
        </AlertDialogHeader>
        <div aria-live="polite">{error && <p className="text-xs text-destructive">{error}</p>}</div>
        <AlertDialogFooter>
          <AlertDialogCancel disabled={pending}>Cancel</AlertDialogCancel>
          <AlertDialogAction variant="destructive" disabled={pending} onClick={confirm}>
            {pending ? "Deleting…" : "Delete"}
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  );
}
