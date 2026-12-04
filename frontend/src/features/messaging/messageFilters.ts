export const MSG_KEYS = ["dir", "tx", "q", "page"] as const;
export type MsgKey = (typeof MSG_KEYS)[number];
export const MSG_PAGE_SIZE = 15;

export const DIRECTION_OPTIONS = [
  { value: "incoming", label: "Incoming" },
  { value: "outgoing", label: "Outgoing" },
];
export const STATUS_OPTIONS = [
  { value: "received", label: "Received" },
  { value: "queued", label: "Queued" },
  { value: "preparing", label: "Preparing" },
  { value: "sending", label: "Sending" },
  { value: "audio_complete", label: "Sent" },
  { value: "failed", label: "Failed" },
  { value: "canceled", label: "Canceled" },
];
