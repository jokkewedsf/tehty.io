"use client";

import { useState } from "react";
import { currentSession, fileBlobUrl, upload } from "@/lib/api";
import { fiDate } from "@/lib/format";
import { formatEuro } from "@/lib/money";
import { Modal } from "./ui";

type Outcome = "PAID" | "PARTIAL" | "OVERPAID" | "CORRECTION" | "UNKNOWN" | "NOT_SENT" | "DUPLICATE";
type Row = { archiveId: string; bookingDate: string; amount: number; reference: string | null; payerName: string | null;
  invoiceId: number | null; invoiceNumber: string | null; customerName: string | null; invoiceTotal: number | null; paidAfter: number | null; outcome: Outcome };
type Result = { saved: boolean; rows: Row[]; matched: number; paid: number; unknown: number; duplicates: number; matchedAmount: number };

const OUTCOME: Record<Outcome, { label: string; css: string }> = {
  PAID: { label: "Maksettu", css: "paid" },
  PARTIAL: { label: "Osamaksu", css: "sent" },
  OVERPAID: { label: "Ylimaksu", css: "overdue" },
  CORRECTION: { label: "Oikaisu", css: "overdue" },
  UNKNOWN: { label: "Ei laskua", css: "draft" },
  NOT_SENT: { label: "Luonnos", css: "draft" },
  DUPLICATE: { label: "Jo tuotu", css: "draft" },
};

/** Laskut > Tuo tiliote: read a bank file, show what would be booked, then book it. */
export function BankImport({ onClose, onDone }: { onClose: () => void; onDone: () => void }) {
  const [file, setFile] = useState<File | null>(null);
  const [result, setResult] = useState<Result | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function sample() {
    const url = await fileBlobUrl("/invoices/payments/sample");
    const a = document.createElement("a");
    a.href = url; a.download = "esimerkkitiliote.xml";
    document.body.appendChild(a); a.click(); a.remove();
  }

  async function run(save: boolean) {
    if (!file) return;
    setBusy(true);
    setError("");
    try {
      const form = new FormData();
      form.append("file", file);
      const next = await upload<Result>(`/invoices/payments/import?save=${save}`, form);
      setResult(next);
      if (save) onDone();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Tiedostoa ei voitu lukea");
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal title="Tuo tiliote" kicker="Maksut" onClose={onClose}>
      <p className="hint">Lataa pankin verkkopankista tiliote (camt.053 tai camt.054, XML) tai viitesiirtotiedosto. Maksut kohdistetaan laskuihin viitenumerolla. Näet ensin, mitä kirjataan.</p>
      {currentSession()?.mode === "demo" && !result && (
        <p className="hint">Demossa: <button type="button" className="link-button" onClick={() => void sample()}>lataa esimerkkitiliote</button> demon avoimista laskuista ja tuo se alla.</p>
      )}
      {!result?.saved && (
        <label className="file-pick">Tiedosto
          <input type="file" accept=".xml,.txt,.dat,.nda,text/xml,text/plain" onChange={(e) => { setFile(e.target.files?.[0] ?? null); setResult(null); }} />
        </label>
      )}
      {error && <p className="form-error" role="alert">{error}</p>}
      {result && (
        <>
          <p className="import-summary" role="status">
            {result.saved ? "Kirjattu: " : "Esikatselu: "}
            {result.matched} kohdistettu ({formatEuro(result.matchedAmount)}), {result.paid} laskua maksettu
            {result.unknown ? `, ${result.unknown} ilman laskua` : ""}{result.duplicates ? `, ${result.duplicates} jo aiemmin tuotu` : ""}.
          </p>
          <div className="table-scroll">
            <table className="bank-table">
              <thead><tr><th>Päivä</th><th>Maksaja</th><th>Viite</th><th>Summa</th><th>Lasku</th><th>Tulos</th></tr></thead>
              <tbody>
                {result.rows.map((row) => (
                  <tr key={row.archiveId}>
                    <td>{fiDate(row.bookingDate)}</td>
                    <td>{row.payerName ?? "–"}</td>
                    <td>{row.reference ?? "–"}</td>
                    <td className="num">{formatEuro(row.amount)}</td>
                    <td>{row.invoiceNumber ? <>{row.invoiceNumber}<span>{row.customerName}</span></> : "–"}</td>
                    <td><span className={`invoice-status ${OUTCOME[row.outcome].css}`}>{OUTCOME[row.outcome].label}</span>
                      {row.outcome === "PARTIAL" && row.invoiceTotal != null && row.paidAfter != null && <span>{formatEuro(row.paidAfter)} / {formatEuro(row.invoiceTotal)}</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {!result.saved && result.unknown > 0 && <p className="hint">Maksut ilman laskua tallentuvat kohdistamattomiksi, ja ne voi tarkistaa myöhemmin.</p>}
        </>
      )}
      <div className="modal-actions">
        {result?.saved ? <button className="primary-button" type="button" onClick={onClose}>Valmis</button> : (
          <>
            <button className="ghost-button" type="button" onClick={onClose}>Peruuta</button>
            {!result
              ? <button className="primary-button" type="button" disabled={!file || busy} onClick={() => void run(false)}>{busy ? "Luetaan…" : "Esikatsele"}</button>
              : <button className="primary-button" type="button" disabled={busy || result.rows.every((r) => r.outcome === "DUPLICATE")} onClick={() => void run(true)}>{busy ? "Kirjataan…" : "Kirjaa maksut"}</button>}
          </>
        )}
      </div>
    </Modal>
  );
}
