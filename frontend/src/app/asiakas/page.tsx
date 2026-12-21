"use client";

import { Suspense, useEffect, useState, type FormEvent } from "react";
import { publicRequest } from "@/lib/api";
import { formatEuro, formatViite } from "@/lib/money";
import { downloadInvoicePdf } from "@/lib/pdf";
import { DEMO_IBAN_NOTE, invoiceSheet, isDemoIban, sellerFromInvoice } from "@/lib/payments";
import { labelStatus } from "@/lib/labels";
import type { Company, Invoice } from "@/lib/types";

type Hub = {
  company: Company;
  customerName: string;
  address: string;
  quotes: { number: string; title: string; status: string; total: number | null; validUntil: string | null; shareToken: string | null }[];
  visits: { code: string; name: string; start: string; end: string | null; address: string | null; status: string }[];
  jobs: { code: string; name: string; status: string; startDate: string | null; endDate: string | null }[];
  invoices: Invoice[];
  services: string[];
};

const date = (iso: string | null) => (iso ? new Date(iso.length === 10 ? `${iso}T00:00:00` : iso).toLocaleDateString("fi-FI") : "");
const time = (iso: string) => new Date(iso).toLocaleTimeString("fi-FI", { hour: "numeric", minute: "2-digit" });
const QUOTE_STATUS: Record<string, string> = { REQUEST: "Pyyntö vastaanotettu", SENT: "Odottaa vastaustasi", ACCEPTED: "Hyväksytty", REJECTED: "Hylätty" };

/**
 * Asiakasportaali: a customer's own page from a sign-in link. Quotes to answer, coming visits,
 * invoices with the bank reference and PDF, the job history, and a new request. Without a link: ask
 * for one by e-mail.
 */
function CustomerHub() {
  const [token, setToken] = useState("");
  const [formKey, setFormKey] = useState("");
  const [hub, setHub] = useState<Hub | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [asking, setAsking] = useState(false);

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const t = params.get("t") || "";
    setToken(t);
    setFormKey(params.get("f") || "");
    if (t) publicRequest<Hub>("GET", `/portal/customer/${encodeURIComponent(t)}`).then(setHub).catch((e) => setError(e instanceof Error ? e.message : "Linkki ei ole voimassa."));
  }, []);

  async function login(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    setError("");
    try {
      const result = await publicRequest<{ message: string }>("POST", "/portal/customer/login", { formKey, email: String(new FormData(event.currentTarget).get("email") ?? "") });
      setNotice(result.message);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Lähetys epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  async function request(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    setBusy(true);
    setError("");
    try {
      const result = await publicRequest<{ message: string }>("POST", `/portal/customer/${encodeURIComponent(token)}/request`, {
        service: String(data.get("service") ?? ""), description: String(data.get("description") ?? ""), preferredDate: String(data.get("preferredDate") ?? "") || null,
      });
      setNotice(result.message);
      setAsking(false);
      setHub(await publicRequest<Hub>("GET", `/portal/customer/${encodeURIComponent(token)}`));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Lähetys epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  if (!token) {
    return (
      <main className="portal">
        <section className="portal-card">
          <h1>Asiakasportaali</h1>
          <p>Näet portaalissa tarjouksesi, tulevat käynnit, laskut ja työhistorian sekä voit pyytää uutta työtä.</p>
          {notice ? <p className="portal-result" role="status">{notice}</p> : (
            <form className="portal-form" onSubmit={(e) => void login(e)}>
              <label>Sähköpostiosoitteesi<input name="email" type="email" required autoComplete="email" /></label>
              {error && <p className="form-error" role="alert">{error}</p>}
              <div className="portal-actions"><button className="primary-button" type="submit" disabled={busy || !formKey}>Lähetä kirjautumislinkki</button></div>
              {!formKey && <p className="hint">Avaa portaali yrityksen antamasta linkistä.</p>}
            </form>
          )}
        </section>
      </main>
    );
  }
  if (!hub) return <main className="portal"><section className="portal-card"><p className={error ? "form-error" : ""}>{error || "Ladataan…"}</p>
    {error && <p className="hint">Pyydä yritykseltä uusi linkki tai tilaa se sähköpostiisi portaalin kirjautumissivulta.</p>}</section></main>;
  const openInvoices = hub.invoices.filter((i) => i.status !== "PAID" && i.status !== "CREDITED");
  return (
    <main className="portal customer-hub">
      <header className="portal-brand">
        {/* eslint-disable-next-line @next/next/no-img-element -- a data URL from the company settings */}
        {hub.company.logoDataUrl ? <img className="company-logo" src={hub.company.logoDataUrl} alt="" /> : null}
        <div><strong>{hub.company.name}</strong><span>{[hub.company.phone, hub.company.email].filter(Boolean).join(" · ")}</span></div>
      </header>
      <section className="portal-card">
        <p className="eyebrow">Asiakasportaali</p>
        <h1>Hei {hub.customerName}</h1>
        {hub.address && <p className="hint">{hub.address}</p>}
        {notice && <p className="portal-result" role="status">{notice}</p>}
        {asking ? (
          <form className="portal-form" onSubmit={(e) => void request(e)}>
            {hub.services.length > 0 && <label>Palvelu<select name="service" defaultValue="">{[<option key="" value="">Valitse…</option>, ...hub.services.map((s) => <option key={s} value={s}>{s}</option>)]}</select></label>}
            <label>Mitä tarvitset?<textarea name="description" required rows={3} maxLength={2000} /></label>
            <label>Toivottu ajankohta (valinnainen)<input name="preferredDate" type="date" /></label>
            {error && <p className="form-error" role="alert">{error}</p>}
            <div className="portal-actions"><button className="primary-button" type="submit" disabled={busy}>Lähetä pyyntö</button>
              <button className="ghost-button" type="button" onClick={() => setAsking(false)}>Peruuta</button></div>
          </form>
        ) : (
          <div className="portal-actions"><button className="primary-button" type="button" onClick={() => { setNotice(""); setAsking(true); }}>Pyydä uutta työtä</button></div>
        )}
      </section>

      {hub.visits.length > 0 && (
        <section className="portal-card">
          <h2>Tulevat käynnit</h2>
          <ul className="hub-list">
            {hub.visits.map((v) => (
              <li key={`${v.code}-${v.start}`}><b>{date(v.start)} klo {time(v.start)}{v.end ? `–${time(v.end)}` : ""}</b><span>{v.name}{v.address ? ` · ${v.address}` : ""}</span></li>
            ))}
          </ul>
        </section>
      )}

      <section className="portal-card">
        <h2>Tarjoukset</h2>
        {hub.quotes.length === 0 && <p className="hint">Ei tarjouksia.</p>}
        <ul className="hub-list">
          {hub.quotes.map((q) => (
            <li key={q.number}>
              <b>{q.title}</b>
              <span>{q.number} · {QUOTE_STATUS[q.status] ?? labelStatus(q.status)}{q.total != null ? ` · ${formatEuro(q.total)}` : ""}{q.validUntil && q.status === "SENT" ? ` · voimassa ${date(q.validUntil)} asti` : ""}</span>
              {q.shareToken && <a className="primary-button small-button" href={`../portaali/?t=${encodeURIComponent(q.shareToken)}`}>Avaa ja vastaa</a>}
            </li>
          ))}
        </ul>
      </section>

      <section className="portal-card">
        <h2>Laskut</h2>
        {hub.invoices.length === 0 && <p className="hint">Ei laskuja.</p>}
        {openInvoices.length > 0 && <p className="hint">Avoinna {formatEuro(openInvoices.reduce((s, i) => s + i.total, 0))}.</p>}
        {hub.invoices.map((invoice) => {
          const seller = sellerFromInvoice(invoice, hub.company);
          return (
            <article className="portal-invoice" key={invoice.id}>
              <div><b>{invoice.number}</b><span>{invoice.projectName}</span></div>
              <div><span className={`invoice-status ${invoice.status.toLowerCase()}`}>{labelStatus(invoice.status)}</span><b>{formatEuro(invoice.total)}</b></div>
              {invoice.status !== "PAID" && <p>Eräpäivä {date(invoice.dueDate)} · viite {formatViite(invoice.reference)}{seller.iban ? ` · ${seller.iban}` : ""}</p>}
              {isDemoIban(seller.iban) && invoice.status !== "PAID" && <p>{DEMO_IBAN_NOTE}</p>}
              <button className="ghost-button small-button" type="button" onClick={() => void downloadInvoicePdf(invoiceSheet(invoice, seller))}>Lataa PDF</button>
            </article>
          );
        })}
      </section>

      {hub.jobs.length > 0 && (
        <section className="portal-card">
          <h2>Työhistoria</h2>
          <ul className="hub-list">
            {hub.jobs.map((j) => <li key={j.code}><b>{j.name}</b><span>{j.code} · {labelStatus(j.status)}{j.startDate ? ` · ${date(j.startDate)}` : ""}</span></li>)}
          </ul>
        </section>
      )}
      <p className="portal-footer">Portaalin tarjoaa Kenttä · linkki on henkilökohtainen</p>
    </main>
  );
}

export default function CustomerPortalPage() {
  return <Suspense fallback={<main className="portal"><p>Ladataan…</p></main>}><CustomerHub /></Suspense>;
}
