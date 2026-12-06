import { QRCodeSVG } from "qrcode.react";
import { Printer } from "lucide-react";
import markCrimsonUrl from "@/assets/safer247-mark-crimson.svg";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Skeleton } from "@/components/ui/skeleton";
import { useApi } from "@/hooks/use-api";
import type { QrPayload, Responder } from "@/types/api";

interface Props {
  responder: Pick<Responder, "id" | "call_sign" | "display_name" | "team_type"> | null;
  onClose: () => void;
}

/** Personal Onboarding QR card (`S247:1`, identity only). Print via the browser; only the card is printed. */
export function OnboardingQrDialog({ responder, onClose }: Props) {
  const qr = useApi<QrPayload>(responder ? `/responders/${responder.id}/onboarding-qr` : null);

  return (
    <Dialog open={responder !== null} onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Onboarding QR Card</DialogTitle>
          <DialogDescription>
            On first launch, the responder taps “Scan QR” in the SAFER 247 app. The call sign is then locked on their
            phone. No internet is needed.
          </DialogDescription>
        </DialogHeader>

        {qr.loading && <Skeleton className="mx-auto size-64" />}
        {qr.error && (
          <p role="alert" className="text-sm text-destructive">
            {qr.error.message}
          </p>
        )}
        {qr.data && responder && (
          <div className="print-area mx-auto flex w-full max-w-xs flex-col items-center gap-3 rounded-lg border bg-white p-6 text-center">
            <div className="flex items-center gap-1.5">
              <img src={markCrimsonUrl} alt="" aria-hidden className="size-4 shrink-0" />
              <p className="text-xs font-semibold tracking-widest text-neutral-500 uppercase">SAFER 247 · Responder</p>
            </div>
            <QRCodeSVG value={qr.data.qr_text} size={224} level="M" marginSize={2} />
            <p className="tabular text-2xl font-bold">{responder.call_sign}</p>
            <p className="text-sm text-neutral-700">
              {responder.display_name ? `${responder.display_name} · ` : ""}
              {responder.team_type}
            </p>
            <p className="text-[11px] text-neutral-500">Keep this card private. Anyone with it can claim this call sign.</p>
          </div>
        )}

        <DialogFooter>
          <Button variant="ghost" onClick={onClose}>
            Close
          </Button>
          <Button onClick={() => window.print()} disabled={!qr.data}>
            <Printer />
            Print Card
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
