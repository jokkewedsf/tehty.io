"use client";

import { useState } from "react";
import { Download } from "lucide-react";
import { API_BASE, currentSession, request } from "@/lib/api";
import { previousPayPeriod } from "@/lib/periods";
import { Field } from "./ui";

/**
 * Kirjanpitäjä ja kirjanpitoaineisto (as Finago Ecom hands material to the accountant): the bookkeeper
 * is a free read-only user, and the period's sales and purchase invoices download as one CSV.
 */
export function BookkeepingCard({ canInvite, onInvite }: { canInvite: boolean; onInvite: () => void }) {
  const last = previousPayPeriod("MONTH", null, new Date().toISOString().slice(0, 10));
  const [from, setFrom] = useState(last.from);
  const [to, setTo] = useState(last.to);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");

  async function download() {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const session = currentSession();
      let name = `kirjanpitoaineisto-${from}-${to}.csv`;
      let rows = 0;
      let blob: Blob;
      if (session?.mode === "demo") {
        const result = await request<{ fileName: string; csv: string; rows: number }>("GET", `/exports/accounting.csv?from=${from}&to=${to}`);
        name = result.fileName;
        rows = result.rows;
        blob = new Blob([result.csv], { type: "text/csv;charset=utf-8" });
      } else {
        const response = await fetch(`${API_BASE}/exports/accounting.csv?from=${from}&to=${to}`, { headers: { Authorization: `Bearer ${session?.token ?? ""}` } });
        if (!response.ok) {
          const body = await response.json().catch(() => ({}));
          throw new Error((body as { message?: string }).message ?? "Aineistoa ei voitu tehdä");
        }
        name = /filename="([^"]+)"/.exec(response.headers.get("Content-Disposition") ?? "")?.[1] ?? name;
        rows = Number(response.headers.get("X-Rows") ?? 0);
        blob = await response.blob();
      }
      const link = document.createElement("a");
      link.href = URL.createObjectURL(blob);
      link.download = name;
      link.click();
      setNotice(`${rows} laskua tiedostossa ${name}.`);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Lataus epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <section className="panel" aria-labelledby="bookkeeper-invite">
        <h2 id="bookkeeper-invite">Kirjanpitäjän tunnukset</h2>
        <p className="subheading">Kutsu kirjanpitäjä käyttäjäksi roolilla <b>Vain luku</b>. Hän näkee laskut, ostolaskut ja raportit ja lataa aineiston itse, mutta ei voi muuttaa mitään. Vain luku -käyttäjät ovat maksuttomia.</p>
        {canInvite && <button type="button" className="ghost-button" onClick={onInvite}>Kutsu kirjanpitäjä</button>}
      </section>
      <section className="panel" aria-labelledby="bookkeeper-export">
        <h2 id="bookkeeper-export">Kirjanpitoaineisto</h2>
        <p className="subheading">Jakson myynti- ja ostolaskut yhtenä CSV-tiedostona (Excel avaa sen suoraan): numero, päivä, asiakas tai toimittaja, Y-tunnus, veroton, ALV, yhteensä, tila ja maksupäivä. Luonnokset eivät ole mukana.</p>
        <div className="form-row">
          <Field label="Alkaen"><input type="date" value={from} onChange={(event) => setFrom(event.target.value)} /></Field>
          <Field label="Päättyen"><input type="date" value={to} onChange={(event) => setTo(event.target.value)} /></Field>
        </div>
        <button type="button" className="primary-button" disabled={busy} onClick={() => void download()}><Download size={16} aria-hidden="true" /> Lataa kirjanpitoaineisto</button>
        {notice && <p className="form-success" role="status">{notice}</p>}
        {error && <p className="form-error" role="alert">{error}</p>}
      </section>
    </>
  );
}
