import { Link } from "react-router-dom";
import { Badge } from "@/components/ui/badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import type { RfIngestEvent } from "@/types/api";

const KIND = { beacon: "Beacon", quick_message: "Message", incident_report: "Incident Report" } as const;

function detail(e: RfIngestEvent) {
  if (e.kind === "incident_report") {
    return (
      <span className="flex flex-wrap items-center gap-x-2 gap-y-1">
        {e.incident_id ? (
          <Link to={`/incidents/${e.incident_id}`} className="tabular font-medium text-primary hover:underline">
            {e.report_code}
          </Link>
        ) : (
          <span className="tabular font-medium">{e.report_code}</span>
        )}
        <span>{e.incident_type_name}</span>
        {e.is_unlisted_type && (
          <Badge variant="outline" className="border-transparent bg-warning-soft text-on-warning-soft">
            Unlisted
          </Badge>
        )}
      </span>
    );
  }
  if (e.kind === "quick_message") {
    return (
      <span className="break-words">
        {e.body}
        {e.ack_incident_id && <span className="text-muted-foreground"> (ACK linked to an incident)</span>}
      </span>
    );
  }
  return <span className="text-muted-foreground">{e.barangay_name ?? "Position update"}</span>;
}

/** Packets the backend decoded and saved from one upload. */
export function DecodedEvents({ events }: { events: RfIngestEvent[] }) {
  if (events.length === 0) return null;
  return (
    <div className="flex flex-col gap-2">
      <h3 className="text-[11px] font-semibold tracking-[0.3px] text-muted-foreground uppercase">Saved Packets</h3>
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>Type</TableHead>
            <TableHead>From</TableHead>
            <TableHead>Details</TableHead>
            <TableHead className="hidden sm:table-cell">Position</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {events.map((e) => (
            <TableRow key={`${e.kind}-${e.message_id}`}>
              <TableCell>{KIND[e.kind]}</TableCell>
              <TableCell className="tabular">
                {e.call_sign}
                {e.is_unregistered && (
                  <Badge variant="outline" className="ml-1.5 border-transparent bg-warning-soft text-on-warning-soft">
                    Unregistered
                  </Badge>
                )}
              </TableCell>
              <TableCell className="max-w-[16rem] sm:max-w-md">{detail(e)}</TableCell>
              <TableCell className="tabular hidden sm:table-cell">
                {e.lat !== null && e.lng !== null ? `${e.lat.toFixed(5)}, ${e.lng.toFixed(5)}` : "—"}
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}
