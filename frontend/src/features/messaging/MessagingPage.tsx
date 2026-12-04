import { useState } from "react";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { useList } from "@/hooks/use-list";
import { useUrlParams } from "@/hooks/use-url-params";
import { Composer } from "@/features/messaging/Composer";
import { MessageDetailDialog } from "@/features/messaging/MessageDetailDialog";
import { MessageHistory } from "@/features/messaging/MessageHistory";
import { MSG_KEYS, MSG_PAGE_SIZE } from "@/features/messaging/messageFilters";
import { useTransmit } from "@/features/messaging/useTransmit";
import type { Message } from "@/types/api";

export default function MessagingPage() {
  const { values, update, clear } = useUrlParams(MSG_KEYS, {});
  const list = useList<Message>("/messages", {
    page: Number(values.page) || 1,
    limit: MSG_PAGE_SIZE,
    sort: "-created_at",
    direction: values.dir || undefined,
    transmission_status: values.tx || undefined,
    q: values.q || undefined,
  });
  const tx = useTransmit(list.reload);
  const [openId, setOpenId] = useState<string | null>(null);

  return (
    <div className="flex flex-col gap-4">
      <h1 className="text-2xl font-bold tracking-tight">Messaging</h1>

      {tx.notice && (
        <Alert variant={tx.notice.tone === "error" ? "destructive" : "default"} role="status">
          <AlertDescription className="flex flex-wrap items-center justify-between gap-2">
            {tx.notice.text}
            <span className="flex gap-2">
              {tx.notice.replay && (
                <Button size="sm" onClick={() => tx.replay(tx.notice!.replay!)} disabled={tx.busy}>
                  Play Radio Audio
                </Button>
              )}
              <Button size="sm" variant="ghost" onClick={tx.dismiss}>
                Dismiss
              </Button>
            </span>
          </AlertDescription>
        </Alert>
      )}

      <div className="grid items-start gap-4 lg:grid-cols-[24rem_minmax(0,1fr)]">
        <Composer busy={tx.busy} onSend={tx.send} />
        <MessageHistory
          list={list}
          values={values}
          update={update}
          clear={clear}
          busy={tx.busy}
          onOpen={setOpenId}
          onResend={(id) => void tx.resend(id)}
        />
      </div>

      <MessageDetailDialog
        messageId={openId}
        busy={tx.busy}
        onClose={() => setOpenId(null)}
        onResend={(id) => void tx.resend(id).then(() => list.reload())}
      />
    </div>
  );
}
