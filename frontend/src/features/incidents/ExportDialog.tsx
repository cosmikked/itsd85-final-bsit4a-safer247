import { useState } from "react";
import { FileSpreadsheet, FileText } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import type { QueryValue } from "@/lib/query";
import { EXPORT_MAX_ROWS, exportCsv, exportPdf, fetchAllIncidents } from "@/features/incidents/export";

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  total: number;
  apiParams: Record<string, QueryValue>;
}

export function ExportDialog({ open, onOpenChange, total, apiParams }: Props) {
  const [busy, setBusy] = useState<"csv" | "pdf" | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function run(kind: "csv" | "pdf") {
    setBusy(kind);
    setError(null);
    try {
      const { rows } = await fetchAllIncidents(apiParams);
      if (kind === "csv") exportCsv(rows);
      else await exportPdf(rows);
      onOpenChange(false);
    } catch {
      setError("Export failed. Check your connection and try again.");
    } finally {
      setBusy(null);
    }
  }

  const capped = total > EXPORT_MAX_ROWS;

  return (
    <Dialog open={open} onOpenChange={(o) => !busy && onOpenChange(o)}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Export Incidents</DialogTitle>
          <DialogDescription>
            Exports every incident matching the current filters (<span className="tabular">{total}</span>), sorted as
            shown.
            {capped && ` Only the first ${EXPORT_MAX_ROWS} are included; narrow the filters to export the rest.`}
          </DialogDescription>
        </DialogHeader>
        <div className="grid gap-2 sm:grid-cols-2">
          <Button variant="outline" disabled={busy !== null || total === 0} onClick={() => run("csv")}>
            <FileSpreadsheet />
            {busy === "csv" ? "Preparing…" : "Download CSV"}
          </Button>
          <Button variant="outline" disabled={busy !== null || total === 0} onClick={() => run("pdf")}>
            <FileText />
            {busy === "pdf" ? "Preparing…" : "Download PDF"}
          </Button>
        </div>
        <div aria-live="polite">{error && <p className="text-xs text-destructive">{error}</p>}</div>
        <DialogFooter>
          <Button variant="ghost" onClick={() => onOpenChange(false)} disabled={busy !== null}>
            Close
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
