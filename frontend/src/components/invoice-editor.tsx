"use client";

import { FocusEvent, useState } from "react";
import { FileDown, Plus, Trash2 } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import type { Customer, Invoice, InvoiceLine } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { Editor, Field } from "./ui";

/** Laskut > Uusi lasku: pick the customer, and optionally a job whose rows fill the draft. */
export function NewInvoiceDialog({ onClose, onCreated }: { onClose: () => void; onCreated: (invoice: Invoice) => void }) {
  const customers = useData<Customer[]>("/customers");
  const jobs = useData<{ id: number; code: string; name: string; customerId: number | null }[]>("/projects");
  const toInvoice = useData<number[]>("/projects/to-invoice");
  const [customerId, setCustomerId] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const open = new Set(toInvoice.data ?? []);
  const jobOptions = (jobs.data ?? []).filter((j) => open.has(j.id) && (!customerId || j.customerId === Number(customerId)));
  return (
    <Editor title="Uusi lasku" kicker="Laskutus" submitLabel="Luo luonnos" saving={busy} error={error} onClose={onClose} onSubmit={(event) => {
      event.preventDefault();
      const data = new FormData(event.currentTarget);
      const projectId = String(data.get("projectId") ?? "");
      setBusy(true);
      setError("");
      void request<Invoice>("POST", "/invoices/drafts", { customerId: customerId ? Number(customerId) : null, projectId: projectId ? Number(projectId) : null })
        .then(onCreated).catch((failure) => setError(failure instanceof Error ? failure.message : "Luonnosta ei voitu tehdä")).finally(() => setBusy(false));
    }}>
      <Field label="Asiakas">
        <select value={customerId} onChange={(e) => setCustomerId(e.target.value)} required>
          <option value="">Valitse asiakas</option>
          {(customers.data ?? []).map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
        </select>
      </Field>
      <Field label="Hae tiedot projektista (valinnainen)">
        <select name="projectId" defaultValue="">
          <option value="">Tyhjä lasku</option>
          {jobOptions.map((j) => <option key={j.id} value={j.id}>{j.code} {j.name}</option>)}
        </select>
      </Field>
      <p className="hint">Luonnoksen rivejä voi muokata. Laskunumero ja viite annetaan, kun lasku merkitään valmiiksi.</p>
    </Editor>
  );
}

const KIND_LABEL: Record<string, string> = { LABOUR: "Työ", MATERIAL: "Tarvike", COMMENT: "Kommentti", PURCHASE: "Ostettu", INSTALMENT: "Maksuerä", EXTRA_WORK: "Lisätyö" };

/** A draft invoice: rows edited in place (saved when a field is left), more jobs, VAT handling, finish or delete. */
export function InvoiceDraftEditor({ invoice, onChanged, onDeleted, onPreview, tradeNames = [] }: {
  invoice: Invoice; onChanged: (invoice: Invoice) => void; onDeleted: () => void; onPreview: (invoice: Invoice) => Promise<void> | void; tradeNames?: string[];
}) {
  const jobs = useData<{ id: number; code: string; name: string }[]>("/projects");
  const toInvoice = useData<number[]>("/projects/to-invoice");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [reverse, setReverse] = useState(invoice.vatMode === "REVERSE_CHARGE");
  const lines = invoice.lines ?? [];

  async function run(work: () => Promise<Invoice | void>) {
    setBusy(true);
    setError("");
    try {
      const result = await work();
      if (result) onChanged(result);
      await toInvoice.reload();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  const num = (value: string) => {
    const v = value.trim().replace(/\s/g, "").replace(",", ".");
    return v === "" ? null : Number(v);
  };
  function saveField(line: InvoiceLine, field: string, event: FocusEvent<HTMLInputElement>) {
    const raw = event.currentTarget.value;
    const numeric = ["quantity", "unitPrice", "discountPercent"].includes(field);
    const current = (line as Record<string, unknown>)[field];
    const next = numeric ? num(raw) : raw;
    if (String(current ?? "") === String(next ?? "")) return;
    if (field === "discountPercent" && next === null) {
      void run(() => request<Invoice>("PUT", `/invoices/${invoice.id}/lines/${line.id}`, { discountPercent: 0 }));
      return;
    }
    void run(() => request<Invoice>("PUT", `/invoices/${invoice.id}/lines/${line.id}`, { [field]: next }));
  }
  const open = new Set(toInvoice.data ?? []);
  const moreJobs = (jobs.data ?? []).filter((j) => open.has(j.id));

  return (
    <div className="invoice-editor">
      <p className="hint">Luonnos. Muutokset tallentuvat, kun siirryt pois kentästä.</p>
      <div className="table-wrap">
        <table className="invoice-edit-table">
          <caption className="sr-only">Laskun rivit</caption>
          <thead><tr><th>Laji</th><th>Tuotekoodi</th><th>Tuote / teksti</th><th>Määrä</th><th>Yks.</th><th>À-hinta</th><th>Ale %</th><th>Veroton</th><th><span className="sr-only">Poista</span></th></tr></thead>
          <tbody>
            {lines.map((line, index) => {
              const label = (what: string) => `Rivi ${index + 1}: ${what}`;
              const comment = line.kind === "COMMENT";
              return (
                <tr key={line.id} className={comment ? "comment-row" : ""}>
                  <td>{KIND_LABEL[line.kind] ?? line.kind}</td>
                  <td>{!comment && <input aria-label={label("tuotekoodi")} defaultValue={line.productCode ?? ""} maxLength={40} onBlur={(e) => saveField(line, "productCode", e)} />}</td>
                  <td colSpan={comment ? 6 : 1}><input aria-label={label("teksti")} defaultValue={line.description} maxLength={300} onBlur={(e) => saveField(line, "description", e)} /></td>
                  {!comment && <>
                    <td><input aria-label={label("määrä")} inputMode="decimal" className="num" defaultValue={String(line.quantity).replace(".", ",")} onBlur={(e) => saveField(line, "quantity", e)} /></td>
                    <td><input aria-label={label("yksikkö")} className="unit" defaultValue={line.unit ?? ""} maxLength={10} onBlur={(e) => saveField(line, "unit", e)} /></td>
                    <td><input aria-label={label("à-hinta")} inputMode="decimal" className="num" defaultValue={String(line.unitPrice).replace(".", ",")} onBlur={(e) => saveField(line, "unitPrice", e)} /></td>
                    <td><input aria-label={label("alennus %")} inputMode="decimal" className="num" defaultValue={line.discountPercent ? String(line.discountPercent).replace(".", ",") : ""} onBlur={(e) => saveField(line, "discountPercent", e)} /></td>
                    <td className="amount">{formatEuro(Number(line.amount))}</td>
                  </>}
                  <td>
                    <button type="button" className="icon-button" aria-label={label("poista")} disabled={busy}
                      onClick={() => void run(() => request<Invoice>("DELETE", `/invoices/${invoice.id}/lines/${line.id}`))}><Trash2 size={16} aria-hidden="true" /></button>
                  </td>
                </tr>
              );
            })}
            {lines.length === 0 && <tr><td colSpan={9} className="hint">Ei rivejä vielä. Lisää rivi tai hae tiedot projektista.</td></tr>}
          </tbody>
        </table>
      </div>
      <div className="hub-actions">
        <button type="button" className="ghost-button" disabled={busy} onClick={() => void run(() => request<Invoice>("POST", `/invoices/${invoice.id}/lines`,
          { kind: "MATERIAL", description: "Uusi rivi", quantity: 1, unit: "kpl", unitPrice: 0 }))}><Plus size={16} aria-hidden="true" /> Lisää tarvikerivi</button>
        <button type="button" className="ghost-button" disabled={busy} onClick={() => void run(() => request<Invoice>("POST", `/invoices/${invoice.id}/lines`,
          { kind: "LABOUR", description: "Työ", quantity: 1, unit: "h", unitPrice: 0 }))}><Plus size={16} aria-hidden="true" /> Lisää työrivi</button>
        <button type="button" className="ghost-button" disabled={busy} onClick={() => void run(() => request<Invoice>("POST", `/invoices/${invoice.id}/lines`,
          { kind: "COMMENT", description: "Kommentti" }))}><Plus size={16} aria-hidden="true" /> Lisää kommenttirivi</button>
      </div>
      {moreJobs.length > 0 && (
        <Field label="Hae tiedot projektista (koontilasku)">
          <select value="" onChange={(e) => { const id = e.target.value; if (id) void run(() => request<Invoice>("POST", `/invoices/${invoice.id}/jobs/${id}`)); }}>
            <option value="">Valitse työ, jolla on laskuttamatonta</option>
            {moreJobs.map((j) => <option key={j.id} value={j.id}>{j.code} {j.name}</option>)}
          </select>
        </Field>
      )}
      <fieldset className="form-section">
        <legend>Laskun tiedot</legend>
        {tradeNames.length > 0 && (
          <Field label="Laskuttaja">
            <select defaultValue={tradeNames.find((t) => invoice.sellerName?.startsWith(`${t} (`)) ?? ""}
              onChange={(e) => { const v = e.target.value; void run(() => request<Invoice>("PUT", `/invoices/${invoice.id}/draft`, { tradeName: v })); }}>
              <option value="">Yrityksen oma nimi</option>
              {tradeNames.map((t) => <option key={t} value={t}>{t} (aputoiminimi)</option>)}
            </select>
          </Field>
        )}
        <label className="check"><input type="checkbox" checked={reverse}
          onChange={(e) => { const on = e.target.checked; setReverse(on); void run(() => request<Invoice>("PUT", `/invoices/${invoice.id}/draft`, { vatMode: on ? "REVERSE_CHARGE" : "NORMAL" })); }} />
          Rakentamispalvelujen käännetty verovelvollisuus (ALV 0 %, ostaja tilittää)</label>
        <div className="form-row">
          <Field label="Viitteenne / tilausnumero"><input defaultValue={invoice.buyerReference ?? ""} maxLength={70}
            onBlur={(e) => { if (e.currentTarget.value !== (invoice.buyerReference ?? "")) { const v = e.currentTarget.value; void run(() => request<Invoice>("PUT", `/invoices/${invoice.id}/draft`, { buyerReference: v })); } }} /></Field>
          <Field label="Eräpäivä"><input type="date" defaultValue={invoice.dueDate}
            onBlur={(e) => { if (e.currentTarget.value && e.currentTarget.value !== invoice.dueDate) { const v = e.currentTarget.value; void run(() => request<Invoice>("PUT", `/invoices/${invoice.id}/draft`, { dueDate: v })); } }} /></Field>
        </div>
        <Field label="Lisätietoja laskulle"><textarea rows={2} maxLength={1000} defaultValue={invoice.extraText ?? ""}
          onBlur={(e) => { if (e.currentTarget.value !== (invoice.extraText ?? "")) { const v = e.currentTarget.value; void run(() => request<Invoice>("PUT", `/invoices/${invoice.id}/draft`, { extraText: v })); } }} /></Field>
      </fieldset>
      <div className="invoice-lines">
        <div className="kv"><span>Veroton yhteensä</span><b>{formatEuro(invoice.subtotal ?? invoice.labourNet + invoice.materialNet)}</b></div>
        <div className="kv"><span>{invoice.vatMode === "REVERSE_CHARGE" ? "ALV 0 % (käännetty verovelvollisuus)" : "ALV 25,5 %"}</span><b>{formatEuro(invoice.vat)}</b></div>
        <div className="kv"><span>Yhteensä</span><b>{formatEuro(invoice.total)}</b></div>
      </div>
      {error && <p className="form-error" role="alert">{error}</p>}
      <div className="modal-actions">
        <button type="button" className="ghost-button" onClick={() => {
          setError("");
          Promise.resolve().then(() => onPreview(invoice)).catch((failure) => setError(failure instanceof Error ? `PDF: ${failure.message}` : "PDF:n teko epäonnistui"));
        }}><FileDown size={16} aria-hidden="true" /> Esikatselu (PDF)</button>
        <button type="button" className="ghost-button danger" disabled={busy} onClick={() => {
          if (window.confirm("Poistetaanko luonnos? Töiltä haetut rivit palaavat laskuttamattomiksi.")) void run(async () => { await request("DELETE", `/invoices/${invoice.id}`); onDeleted(); });
        }}>Poista luonnos</button>
        <button type="button" className="primary-button" disabled={busy || lines.length === 0} onClick={() => void run(() => request<Invoice>("POST", `/invoices/${invoice.id}/finish`))}>Valmis</button>
      </div>
    </div>
  );
}
