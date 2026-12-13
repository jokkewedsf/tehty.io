"use client";

import { useCallback, useEffect, useState } from "react";
import { sendOfflineQueue } from "@/lib/api";
import { OFFLINE_EVENT, queuedWrites, removeWrite, type QueuedWrite } from "@/lib/offline-queue";

/**
 * Shows when the phone has no connection, and what is waiting to be sent. Sends the queue when the
 * connection returns, when the app opens and every 30 seconds while something waits.
 */
export function OfflineStatus({ userId, onSent }: { userId: number; onSent: () => void }) {
  const [online, setOnline] = useState(true);
  const [items, setItems] = useState<QueuedWrite[]>([]);
  const [sending, setSending] = useState(false);

  const refresh = useCallback(() => setItems(queuedWrites(userId)), [userId]);
  const send = useCallback(async () => {
    if (sending || !navigator.onLine) return;
    setSending(true);
    try {
      const sent = await sendOfflineQueue();
      if (sent > 0) onSent();
    } finally {
      setSending(false);
      refresh();
    }
  }, [sending, onSent, refresh]);

  useEffect(() => {
    setOnline(navigator.onLine);
    refresh();
    const goOnline = () => { setOnline(true); void send(); };
    const goOffline = () => setOnline(false);
    window.addEventListener("online", goOnline);
    window.addEventListener("offline", goOffline);
    window.addEventListener(OFFLINE_EVENT, refresh);
    return () => {
      window.removeEventListener("online", goOnline);
      window.removeEventListener("offline", goOffline);
      window.removeEventListener(OFFLINE_EVENT, refresh);
    };
  }, [refresh, send]);

  const waiting = items.filter((item) => !item.error);
  const failed = items.filter((item) => item.error);
  useEffect(() => {
    if (waiting.length === 0) return;
    const timer = window.setInterval(() => void send(), 30_000);
    return () => window.clearInterval(timer);
  }, [waiting.length, send]);
  useEffect(() => {
    if (waiting.length > 0 && navigator.onLine) void send();
    // Only when the app opens; later sends are triggered by events and the timer.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  if (online && items.length === 0) return null;
  return (
    <div className={`offline-bar${online ? "" : " is-offline"}`} role="status" aria-live="polite">
      {!online && <span><b>Ei verkkoyhteyttä.</b> Näet viimeksi ladatut tiedot. Kirjaukset tallentuvat puhelimeen ja lähetetään, kun yhteys palaa.</span>}
      {waiting.length > 0 && (
        <span>
          {waiting.length === 1 ? "1 kirjaus odottaa lähetystä" : `${waiting.length} kirjausta odottaa lähetystä`}: {waiting.map((item) => item.label).join(", ")}
          {online && <button type="button" disabled={sending} onClick={() => void send()}>{sending ? "Lähetetään…" : "Lähetä nyt"}</button>}
        </span>
      )}
      {failed.map((item) => (
        <span key={item.id} className="offline-failed">
          {item.label} ei tallentunut: {item.error}
          <button type="button" onClick={() => removeWrite(userId, item.id)}>Ohita</button>
        </span>
      ))}
    </div>
  );
}

/** Registers the service worker that makes the app installable and keeps it usable offline. */
export function useServiceWorker() {
  useEffect(() => {
    if (process.env.NODE_ENV !== "production" || !("serviceWorker" in navigator)) return;
    const base = process.env.NEXT_PUBLIC_BASE_PATH ?? "";
    void navigator.serviceWorker.register(`${base}/sw.js`, { scope: `${base}/` }).catch(() => undefined);
  }, []);
}
