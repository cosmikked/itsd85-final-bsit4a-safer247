import { ArrowDown, RotateCw } from "lucide-react";
import { Fragment, useLayoutEffect, useRef, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { IncidentCard } from "@/features/channels/IncidentCard";
import type { FeedItem } from "@/features/channels/feed";
import { TxStatusBadge } from "@/features/channels/TxStatusBadge";
import { dayKey, formatDay, formatHm } from "@/lib/format";
import type { Message } from "@/types/api";

const NEAR_BOTTOM_PX = 80;

interface Props {
  items: FeedItem[];
  loading: boolean;
  error: { message: string } | null;
  onRetry: () => void;
  hasOlder: boolean;
  loadingOlder: boolean;
  onLoadOlder: () => void;
  busy: boolean;
  onOpenMessage: (id: string) => void;
  onResend: (id: string) => void;
  emptyText: string;
}

function initials(callSign: string | null): string {
  return (callSign ?? "?").replace(/[^A-Za-z0-9]/g, "").slice(0, 2).toUpperCase() || "?";
}

function IncomingBubble({ m, onOpen }: { m: Message; onOpen: (id: string) => void }) {
  return (
    <div className="flex items-end gap-2">
      <span
        aria-hidden
        className="tabular flex size-7 shrink-0 items-center justify-center rounded-full bg-muted text-[11px] font-semibold text-muted-foreground"
      >
        {initials(m.sender_call_sign)}
      </span>
      <div className="flex max-w-[85%] min-w-0 flex-col items-start gap-1">
        <div className="flex flex-wrap items-center gap-x-2 text-xs">
          <span className="tabular font-semibold">{m.sender_call_sign ?? "Unknown sender"}</span>
          {m.sender_is_registered === false && (
            <Badge variant="outline" className="border-transparent bg-warning-soft text-on-warning-soft">
              Unregistered
            </Badge>
          )}
          <span className="tabular text-muted-foreground">{formatHm(m.received_at ?? m.created_at)}</span>
        </div>
        <button
          type="button"
          onClick={() => onOpen(m.id)}
          aria-label={`Message from ${m.sender_call_sign ?? "unknown sender"}: ${m.body}. Open details`}
          className="rounded-lg rounded-bl-sm bg-muted px-3 py-2 text-left text-sm wrap-anywhere whitespace-pre-wrap hover:bg-muted/70"
        >
          {m.body}
        </button>
      </div>
    </div>
  );
}

function OutgoingBubble({
  item,
  busy,
  onOpen,
  onResend,
}: {
  item: Extract<FeedItem, { type: "message" }>;
  busy: boolean;
  onOpen: (id: string) => void;
  onResend: (id: string) => void;
}) {
  const { message: m, status, at, latest } = item;
  // Radio has no delivery receipt, so a sent message can be re-aired too. Only the newest copy offers it,
  // and not while it is still in flight.
  const resendable = latest && status !== "preparing" && status !== "sending";
  return (
    <div className="flex flex-col items-end gap-1">
      <div className="flex max-w-[85%] items-center gap-1">
        {resendable && (
          <Button
            size="icon-sm"
            variant="ghost"
            disabled={busy}
            onClick={() => onResend(m.id)}
            aria-label="Resend message"
            title="Resend"
          >
            <RotateCw />
          </Button>
        )}
        <button
          type="button"
          onClick={() => onOpen(m.id)}
          aria-label={`Your message: ${m.body}. Open details`}
          className="min-w-0 rounded-lg rounded-br-sm border border-primary/20 bg-primary-soft px-3 py-2 text-left text-sm wrap-anywhere whitespace-pre-wrap text-on-primary-soft hover:bg-primary-soft/70"
        >
          {m.body}
        </button>
      </div>
      <div className="flex flex-wrap items-center justify-end gap-x-2 gap-y-1 text-xs text-muted-foreground">
        <span>{m.sender_username ?? "HQ"}</span>
        <span className="tabular">{formatHm(at)}</span>
        <TxStatusBadge status={status} />
      </div>
    </div>
  );
}

/**
 * Chat-style log of messages and incident cards, oldest at the top.
 * Follows new rows only while you're at the bottom; otherwise shows an "N new" pill.
 * Loading older rows keeps your reading position.
 */
export function ChannelThread({
  items,
  loading,
  error,
  onRetry,
  hasOlder,
  loadingOlder,
  onLoadOlder,
  busy,
  onOpenMessage,
  onResend,
  emptyText,
}: Props) {
  const scroller = useRef<HTMLDivElement>(null);
  const nearBottom = useRef(true);
  const last = useRef<{ first: string | null; last: string | null; height: number }>({
    first: null,
    last: null,
    height: 0,
  });
  const [unseen, setUnseen] = useState(0);

  useLayoutEffect(() => {
    const el = scroller.current;
    if (!el) return;
    const first = items[0]?.key ?? null;
    const tail = items.at(-1) ?? null;
    const prev = last.current;

    if (prev.last === null) {
      el.scrollTop = el.scrollHeight; // first fill: start at the newest row
    } else if (first !== prev.first && tail?.key === prev.last) {
      el.scrollTop += el.scrollHeight - prev.height; // older rows added above: stay where you were
    } else if (tail && tail.key !== prev.last) {
      const mine = tail.type === "message" && tail.message.direction === "outgoing";
      if (nearBottom.current || mine) {
        el.scrollTo({ top: el.scrollHeight, behavior: "smooth" });
      } else {
        const at = items.findIndex((i) => i.key === prev.last);
        setUnseen((n) => n + (at === -1 ? 1 : items.length - 1 - at));
      }
    }
    last.current = { first, last: tail?.key ?? null, height: el.scrollHeight };
  }, [items]);

  function onScroll() {
    const el = scroller.current;
    if (!el) return;
    nearBottom.current = el.scrollHeight - el.scrollTop - el.clientHeight < NEAR_BOTTOM_PX;
    if (nearBottom.current) setUnseen(0);
  }

  function jumpToNewest() {
    scroller.current?.scrollTo({ top: scroller.current.scrollHeight, behavior: "smooth" });
    setUnseen(0);
  }

  return (
    <div className="relative flex min-h-0 flex-1 flex-col">
      <div
        ref={scroller}
        onScroll={onScroll}
        role="log"
        aria-live="polite"
        aria-label="Channel messages and incident reports"
        tabIndex={0}
        className="flex flex-1 flex-col gap-3 overflow-y-auto px-3 py-4 focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none focus-visible:ring-inset"
      >
        {loading && (
          <div className="flex flex-col gap-3" aria-busy>
            <Skeleton className="h-12 w-2/3" />
            <Skeleton className="ml-auto h-12 w-1/2" />
            <Skeleton className="h-20 w-3/4" />
          </div>
        )}

        {error && (
          <div role="alert" className="flex flex-wrap items-center justify-between gap-2 text-sm text-destructive">
            {error.message}
            <Button size="sm" variant="outline" onClick={onRetry}>
              Retry
            </Button>
          </div>
        )}

        {!loading && !error && items.length === 0 && (
          <p className="m-auto py-8 text-center text-muted-foreground">{emptyText}</p>
        )}

        {!loading && items.length > 0 && (
          <div className="flex justify-center">
            {hasOlder ? (
              <Button size="sm" variant="outline" disabled={loadingOlder} onClick={onLoadOlder}>
                {loadingOlder ? "Loading…" : "Load Older"}
              </Button>
            ) : (
              <p className="text-xs text-muted-foreground">Start of the channel</p>
            )}
          </div>
        )}

        {items.map((item, i) => {
          const prev = items[i - 1];
          const newDay = !prev || dayKey(prev.at) !== dayKey(item.at);
          return (
            <Fragment key={item.key}>
              {newDay && (
                <div className="flex justify-center">
                  <span className="rounded-full border bg-card px-3 py-0.5 text-xs font-medium text-muted-foreground">
                    {formatDay(item.at)}
                  </span>
                </div>
              )}
              {item.type === "incident" ? (
                <IncidentCard incident={item.incident} />
              ) : item.message.direction === "outgoing" ? (
                <OutgoingBubble item={item} busy={busy} onOpen={onOpenMessage} onResend={onResend} />
              ) : (
                <IncomingBubble m={item.message} onOpen={onOpenMessage} />
              )}
            </Fragment>
          );
        })}
      </div>

      {unseen > 0 && (
        <Button
          size="sm"
          onClick={jumpToNewest}
          className="absolute bottom-3 left-1/2 -translate-x-1/2 shadow-md"
          aria-label={`${unseen} new, jump to newest`}
        >
          <ArrowDown />
          {unseen} new
        </Button>
      )}
    </div>
  );
}
