import { RotateCw } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { TxStatusBadge } from "@/features/channels/TxStatusBadge";
import { useApi } from "@/hooks/use-api";
import { formatDateTime } from "@/lib/format";
import type { MessageDetail } from "@/types/api";

interface Props {
  messageId: string | null;
  busy: boolean;
  onClose: () => void;
  onResend: (id: string) => void;
}

export function MessageDetailDialog({ messageId, busy, onClose, onResend }: Props) {
  const { data, error, loading } = useApi<MessageDetail>(messageId ? `/messages/${messageId}` : null);

  return (
    <Dialog open={messageId !== null} onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="max-h-[90svh] overflow-y-auto sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>Message Details</DialogTitle>
          <DialogDescription>
            {data ? `${data.direction === "outgoing" ? "Sent from HQ" : "Received over radio"} · ${formatDateTime(data.created_at)}` : "Loading…"}
          </DialogDescription>
        </DialogHeader>

        {error && <p role="alert" className="text-sm text-destructive">{error.message}</p>}
        {loading && !data && <p className="text-sm text-muted-foreground">Loading…</p>}

        {data && (
          <div className="flex flex-col gap-4 text-sm">
            <div className="flex flex-wrap items-center gap-2">
              <TxStatusBadge status={data.transmission_status} />
              <span className="tabular text-muted-foreground">
                {data.direction === "outgoing"
                  ? `by ${data.sender_username ?? "unknown"}`
                  : `from ${data.sender_call_sign ?? "unknown sender"}${data.sender_is_registered === false ? " (unregistered)" : ""}`}
              </span>
            </div>

            <p className="rounded-md border bg-muted/40 p-3 wrap-anywhere whitespace-pre-wrap">{data.body}</p>

            {data.lat !== null && data.lng !== null && (
              <p className="tabular text-xs text-muted-foreground">
                Location {data.lat.toFixed(5)}, {data.lng.toFixed(5)}
              </p>
            )}

            {data.raw_tnc2 && (
              <div className="flex flex-col gap-1">
                <h3 className="text-[11px] font-semibold tracking-[0.3px] text-muted-foreground uppercase">Raw Packet (TNC2)</h3>
                <code className="rounded-md border bg-muted/40 p-2 text-xs break-all">{data.raw_tnc2}</code>
              </div>
            )}

            {data.direction === "outgoing" && (
              <div className="flex flex-col gap-2">
                <h3 className="text-[11px] font-semibold tracking-[0.3px] text-muted-foreground uppercase">
                  Transmission Attempts
                </h3>
                {data.attempts.length === 0 ? (
                  <p className="text-xs text-muted-foreground">No attempts yet.</p>
                ) : (
                  <ol className="flex flex-col divide-y rounded-md border">
                    {data.attempts.map((a) => (
                      <li key={a.id} className="flex flex-wrap items-baseline justify-between gap-x-3 px-3 py-2">
                        <span className="tabular font-medium">
                          #{a.attempt_number} · {a.status}
                        </span>
                        <span className="tabular text-xs text-muted-foreground">{formatDateTime(a.attempted_at)}</span>
                        {a.result_details && <span className="w-full text-xs text-muted-foreground">{a.result_details}</span>}
                      </li>
                    ))}
                  </ol>
                )}
                <Button className="w-fit" variant="outline" disabled={busy} onClick={() => onResend(data.id)}>
                  <RotateCw />
                  Resend
                </Button>
              </div>
            )}
          </div>
        )}
      </DialogContent>
    </Dialog>
  );
}
