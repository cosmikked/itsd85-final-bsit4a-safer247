import { Radio } from "lucide-react";
import { useRef, useState } from "react";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { ChannelComposer } from "@/features/channels/ChannelComposer";
import { ChannelThread } from "@/features/channels/ChannelThread";
import { ChannelToolbar } from "@/features/channels/ChannelToolbar";
import type { FeedFilter } from "@/features/channels/feed";
import { GatewayBanner } from "@/features/channels/GatewayBanner";
import { useChannelFeed } from "@/features/channels/useChannelFeed";
import { useGatewayStatus } from "@/features/channels/useGatewayStatus";
import { MessageDetailDialog } from "@/features/channels/MessageDetailDialog";
import { useTransmit } from "@/features/channels/useTransmit";
import { useUrlParams } from "@/hooks/use-url-params";

const KEYS = ["show", "q"] as const;

export default function ChannelsPage() {
  const { values, update } = useUrlParams(KEYS, {});
  const filter: FeedFilter = values.show === "incidents" || values.show === "messages" ? values.show : "all";

  const feed = useChannelFeed(filter, values.q);
  const tx = useTransmit(feed.upsertMessage);
  const gateway = useGatewayStatus();
  const composerInput = useRef<HTMLInputElement>(null);
  const [openId, setOpenId] = useState<string | null>(null);

  return (
    // Fill the viewport under the header so the thread scrolls inside the page, not the page itself.
    <div className="flex h-[calc(100svh-3.5rem-2rem)] flex-col gap-3 sm:h-[calc(100svh-3.5rem-3rem)] lg:h-[calc(100svh-3.5rem-4rem)]">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Channels</h1>
          <p className="text-sm text-muted-foreground">All Units · incident reports and radio messages</p>
        </div>
        <Button variant="outline" onClick={() => composerInput.current?.focus()}>
          <Radio />
          Broadcast
        </Button>
      </div>

      <GatewayBanner status={gateway.status} queued={gateway.queued} />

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

      <section aria-label="All Units channel" className="flex min-h-0 flex-1 flex-col rounded-lg border bg-card">
        <ChannelToolbar
          filter={filter}
          q={values.q}
          onFilter={(f) => update({ show: f === "all" ? "" : f })}
          onSearch={(q) => update({ q })}
        />
        {/* Remounting on filter/search change makes the thread start at the newest row again. */}
        <ChannelThread
          key={`${filter}|${values.q}`}
          items={feed.items}
          loading={feed.loading}
          error={feed.error}
          onRetry={feed.retry}
          hasOlder={feed.hasOlder}
          loadingOlder={feed.loadingOlder}
          onLoadOlder={() => void feed.loadOlder()}
          busy={tx.busy}
          onOpenMessage={setOpenId}
          onResend={(id) => void tx.resend(id)}
          emptyText={values.q ? "Nothing matches this search." : "No messages or incident reports yet."}
        />
        <ChannelComposer busy={tx.busy} onSend={tx.send} inputRef={composerInput} />
      </section>

      <MessageDetailDialog
        messageId={openId}
        busy={tx.busy}
        onClose={() => setOpenId(null)}
        onResend={(id) => void tx.resend(id)}
      />
    </div>
  );
}
