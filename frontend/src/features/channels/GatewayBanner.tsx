import { Radio, TriangleAlert } from "lucide-react";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import type { RfGatewayStatus } from "@/types/api";

interface Props {
  status: RfGatewayStatus | "unknown";
  queued: number;
}

/**
 * Only appears when something needs attention: the gateway is down or slow, or messages are waiting.
 * While it's offline, sends are saved as queued and can be resent later.
 */
export function GatewayBanner({ status, queued }: Props) {
  if (status === "connected" && queued === 0) return null;
  if (status === "unknown" && queued === 0) return null;

  const waiting = queued > 0 ? `${queued} message${queued === 1 ? " is" : "s are"} queued and waiting to be sent.` : null;

  if (status === "offline") {
    return (
      <Alert role="status">
        <TriangleAlert aria-hidden />
        <AlertTitle>RF Gateway offline</AlertTitle>
        <AlertDescription>
          Messages you send are saved as queued and will not go out over radio. {waiting ?? "Use Resend once it is back."}
        </AlertDescription>
      </Alert>
    );
  }
  if (status === "degraded") {
    return (
      <Alert role="status">
        <TriangleAlert aria-hidden />
        <AlertTitle>RF Gateway degraded</AlertTitle>
        <AlertDescription>The gateway is responding slowly, so transmissions may fail. {waiting}</AlertDescription>
      </Alert>
    );
  }
  return (
    <Alert role="status">
      <Radio aria-hidden />
      <AlertTitle>Queued messages</AlertTitle>
      <AlertDescription>{waiting} Use Resend on a queued message to transmit it.</AlertDescription>
    </Alert>
  );
}
