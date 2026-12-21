"use client";

import { Suspense, useEffect, useState } from "react";
import { publicRequest } from "@/lib/api";
import { formatEuro, formatViite } from "@/lib/money";
import { downloadInvoicePdf, downloadQuotePdf } from "@/lib/pdf";
import { DEMO_IBAN_NOTE, invoiceSheet, isDemoIban, quoteSheet, sellerFromCompany, sellerFromInvoice } from "@/lib/payments";
import type { Company, Invoice, Quote } from "@/lib/types";
import { labelStatus } from "@/lib/labels";

type PortalPayload = {
  quote: Quote;
  customerAddress: string | null;
  customerCity: string | null;
  invoices: Invoice[];
  seller: Company;
  /** Lisävalinnat the customer may tick; amounts with VAT. */
  options?: { id: number; title: string; description: string | null; amountWithVat: number; selected: boolean }[];
};

function Portal() {
  const [token, setToken] = useState("");
  const [data, setData] = useState<PortalPayload | null>(null);
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);
  const [name, setName] = useState("");
  const [comment, setComment] = useState("");
  const [picked, setPicked] = useState<number[]>([]);

  useEffect(() => {
    const value = new URLSearchParams(window.location.search).get("t") || "";
    setToken(value);
    if (!value) {
      setError("Linkistä puuttuu tunniste.");
      return;
    }
    publicRequest<PortalPayload>("GET", `/portal/${encodeURIComponent(value)}`)
      .then(setData)
      .catch((reason: unknown) => setError(reason instanceof Error ? reason.message : "Tarjousta ei voitu avata"));
  }, []);

  const respond = async (decision: "ACCEPTED" | "REJECTED") => {
    if (!name.trim()) {
      setError("Nimi puuttuu");
      return;
    }
    setSaving(true);
    setError("");
    try {
      const updated = await publicRequest<PortalPayload>("POST", `/portal/${encodeURIComponent(token)}/respond`, {
        decision,
        name,
        comment,
        options: decision === "ACCEPTED" ? picked : [],
      });
      setData(updated);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Vastausta ei voitu tallentaa");
    } finally {
      setSaving(false);
    }
  };

  if (!data && !error) return <main className="portal"><p>Ladataan tarjousta…</p></main>;
  if (!data) return <main className="portal"><p className="form-error">{error}</p></main>;
  const quote = data.quote;
  const answered = quote.status === "ACCEPTED" || quote.status === "REJECTED";
  const seller = sellerFromCompany(data.seller);
  const options = data.options ?? [];
  const chosen = answered ? options.filter((o) => o.selected) : options.filter((o) => picked.includes(o.id));
  const grandTotal = quote.totalAmount + chosen.reduce((sum, o) => sum + o.amountWithVat, 0);
  return (
    <main className="portal">
      <header className="portal-brand">
        <svg className="logo" viewBox="0 0 32 32" aria-hidden="true"><rect width="32" height="32" rx="8" fill="#000053" /><path d="M10.5 8v16" stroke="#ffffff" strokeWidth="2.6" strokeLinecap="round" /><path d="M22 8.5 12.6 16.6" stroke="#ffffff" strokeWidth="2.6" strokeLinecap="round" /><path d="M15.6 14.4 22.4 23.5" stroke="#ffffff" strokeWidth="2.6" strokeLinecap="round" /><circle cx="22.4" cy="23.5" r="1.9" fill="#e6ff00" /></svg>
        <div><strong>{data.seller.name}</strong><span>{[data.seller.phone, data.seller.email].filter(Boolean).join(" · ")}</span></div>
      </header>
      <section className="portal-card">
        <p className="eyebrow">Tarjous {quote.quoteNumber}</p>
        <h1>{quote.title}</h1>
        <p>{quote.customerName}{data.customerAddress ? ` · ${data.customerAddress}` : data.customerCity ? ` · ${data.customerCity}` : ""}</p>
        <p>Y-tunnus {data.seller.businessId} · voimassa {quote.validityDate} · {quote.paymentTerms}</p>
        <div className="kv"><span>Työ, veroton</span><b>{formatEuro(quote.labourAmount)}</b></div>
        <div className="kv"><span>Materiaalit, veroton</span><b>{formatEuro(quote.materialAmount)}</b></div>
        <div className="kv"><span>ALV 25,5 %</span><b>{formatEuro(quote.vat)}</b></div>
        <div className="kv"><span>Yhteensä</span><b>{formatEuro(quote.totalAmount)}</b></div>
        {options.length > 0 && (
          <fieldset className="portal-options">
            <legend>Lisävalinnat</legend>
            {!answered && <p className="hint">Rastita haluamasi lisävalinnat. Hinnat sisältävät alv:n.</p>}
            {options.map((o) => (
              <label key={o.id} className="portal-option">
                <input type="checkbox" disabled={answered} checked={answered ? o.selected : picked.includes(o.id)}
                  onChange={(event) => setPicked((list) => event.target.checked ? [...list, o.id] : list.filter((id) => id !== o.id))} />
                <span><b>{o.title}</b>{o.description && <small>{o.description}</small>}</span>
                <b className="option-price">+ {formatEuro(o.amountWithVat)}</b>
              </label>
            ))}
            {chosen.length > 0 && <div className="kv"><span>Yhteensä valinnoilla</span><b>{formatEuro(grandTotal)}</b></div>}
          </fieldset>
        )}
        <p className="credit-note">{quoteSheet(quote, seller).householdNote}</p>
        <button className="ghost-button" type="button" onClick={() => void downloadQuotePdf(quoteSheet({ ...quote, options }, seller))}>Lataa tarjouksen PDF</button>
        {answered ? (
          <p className="portal-result">{quote.status === "ACCEPTED" ? "Tarjous on hyväksytty" : "Tarjous on hylätty"}{quote.responseName ? ` · ${quote.responseName}` : ""}{quote.responseComment ? ` · ${quote.responseComment}` : ""}</p>
        ) : (
          <form className="portal-form" onSubmit={(event) => { event.preventDefault(); void respond("ACCEPTED"); }}>
            <label>Nimesi<input value={name} onChange={(event) => setName(event.target.value)} required placeholder="Etunimi Sukunimi" /></label>
            <label>Kommentti<input value={comment} onChange={(event) => setComment(event.target.value)} placeholder="Valinnainen" /></label>
            {error && <p className="form-error">{error}</p>}
            <div className="portal-actions">
              <button className="primary-button" type="submit" disabled={saving}>Hyväksy</button>
              <button className="ghost-button" type="button" disabled={saving} onClick={() => void respond("REJECTED")}>Hylkää</button>
            </div>
          </form>
        )}
      </section>
      <section className="portal-card">
        <h2>Laskut</h2>
        {data.invoices.length === 0 && <p>Ei laskuja.</p>}
        {data.invoices.map((invoice) => {
          const invoiceSeller = sellerFromInvoice(invoice, data.seller);
          return (
          <article className="portal-invoice" key={invoice.id}>
            <div><b>{invoice.number}</b><span>{invoice.projectName}</span></div>
            <div><span className={`invoice-status ${invoice.status.toLowerCase()}`}>{labelStatus(invoice.status)}</span><b>{formatEuro(invoice.total)}</b></div>
            <p>Eräpäivä {invoice.dueDate} · viite {formatViite(invoice.reference)}{invoiceSeller.iban ? ` · ${invoiceSeller.iban}` : ""}</p>
            {isDemoIban(invoiceSeller.iban) && <p>{DEMO_IBAN_NOTE}</p>}
            <button className="ghost-button" type="button" onClick={() => void downloadInvoicePdf(invoiceSheet(invoice, invoiceSeller))}>Lataa laskun PDF</button>
          </article>
          );
        })}
      </section>
    </main>
  );
}

export default function PortalPage() {
  return <Suspense fallback={<main className="portal"><p>Ladataan tarjousta…</p></main>}><Portal /></Suspense>;
}
