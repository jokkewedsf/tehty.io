/**
 * Writes made on a phone without a connection (hours, materials, the work card, extra work) are kept
 * here and sent, in order, when the connection returns. Each carries an Idempotency-Key, so the server
 * does a write only once even if a send is repeated. Kept per user in this browser.
 */
export type QueuedWrite = {
  id: string;
  method: string;
  path: string;
  body?: unknown;
  label: string;
  createdAt: string;
  error?: string;
};

export const OFFLINE_EVENT = "kentta-offline-queue";

const storageKey = (userId: number) => `kentta-offline-${userId}`;

export function newKey(): string {
  return typeof crypto !== "undefined" && "randomUUID" in crypto
    ? crypto.randomUUID()
    : `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

export function queuedWrites(userId: number): QueuedWrite[] {
  if (typeof window === "undefined") return [];
  try {
    return JSON.parse(localStorage.getItem(storageKey(userId)) ?? "[]") as QueuedWrite[];
  } catch {
    return [];
  }
}

function save(userId: number, items: QueuedWrite[]) {
  localStorage.setItem(storageKey(userId), JSON.stringify(items));
  window.dispatchEvent(new Event(OFFLINE_EVENT));
}

export function enqueue(userId: number, item: QueuedWrite) {
  save(userId, [...queuedWrites(userId), item]);
}

export function removeWrite(userId: number, id: string) {
  save(userId, queuedWrites(userId).filter((item) => item.id !== id));
}

export function markFailed(userId: number, id: string, error: string) {
  save(userId, queuedWrites(userId).map((item) => (item.id === id ? { ...item, error } : item)));
}

/** What a send attempt should do next: sent, stop (no connection or no login) or failed for good. */
export type SendResult = "sent" | "offline" | { failed: string };

/**
 * Sends queued writes in order until one cannot be sent. A write the server refuses (4xx) is kept
 * with its reason, for the user to see, and the rest continue.
 */
export async function flushQueue(userId: number, send: (item: QueuedWrite) => Promise<SendResult>): Promise<number> {
  let sent = 0;
  for (const item of queuedWrites(userId)) {
    if (item.error) continue;
    const result = await send(item);
    if (result === "offline") break;
    if (result === "sent") {
      removeWrite(userId, item.id);
      sent++;
    } else {
      markFailed(userId, item.id, result.failed);
    }
  }
  return sent;
}
