"use client";

import { useEffect, useState } from "react";
import { previousPayPeriod, type PayPeriod } from "@/lib/periods";
import { Minus, Plus, Upload } from "lucide-react";
import { API_BASE, currentSession, request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { PlanNotice } from "./plan-notice";
import { Editor, Field, StateMessage } from "./ui";

/**
 * Asetukset > Integraatiot: accounting systems and e-invoicing. Every system works today by
 * Finvoice files (sales invoices out, supplier e-invoices in); API credentials can be saved for the
 * live connection each vendor's partner access will enable.
 */

type Card = { provider: string; label: string; kind: "ACCOUNTING" | "EINVOICE" | "PAYROLL"; description: string; transfers: string[];
  salesInvoices: boolean; purchaseInvoices: boolean; payroll: boolean; connected: boolean;
  mode: "FILE" | "API" | null; hasCredentials: boolean; connectedByName: string | null; connectedAt: string | null; lastTransferAt: string | null;
  waitingInvoices: number; apiStatus: string };
type Transfer = { id: number; provider: string; direction: "IN" | "OUT"; entityType: string; documentNumber: string | null; status: string;
  message: string | null; batchName: string | null; createdByName: string | null; createdAt: string };

const HOW: Record<string, string> = {
  ACCOUNTING: "Kentän laskut siirretään kirjanpitoon Finvoice-verkkolaskuaineistona: lataa siirtotiedosto ja tuo se ohjelman verkkolaskujen tai myyntilaskujen tuonnilla. Kukin lasku siirtyy kerran. Ohjelmasta saadut ostolaskut voi tuoda Kenttään Finvoice-tiedostona.",
  PAYROLL: "Hyväksytyt tunnit siirtyvät palkanlaskentaan palkka-aineistona: valitse jakso ja lataa CSV, ja tuo se palkanlaskennan tuntien tuonnilla. Sarakkeet yhdistetään palkanlaskennassa kerran. Henkilönumerona on Kentän käyttäjänumero.",
  EINVOICE: "Kentän laskut lähetetään verkkolaskuina Maventan kautta: lataa siirtotiedosto ja lähetä se Maventaan. Ostolaskut vastaanotetaan Maventan kautta ja tuodaan Kenttään Finvoice-tiedostona; tilausnumero yhdistää laskun tilaukseen.",
};

function dateTime(iso: string | null) {
  return iso ? new Date(iso).toLocaleString("fi-FI", { day: "numeric", month: "numeric", year: "numeric", hour: "2-digit", minute: "2-digit" }) : "";
}

export function IntegrationsView({ isOwner }: { isOwner: boolean }) {
  const cards = useData<Card[]>("/integrations");
  const log = useData<Transfer[]>("/integrations/transfers");
  const [open, setOpen] = useState<string | null>(null);
  const [credentialsFor, setCredentialsFor] = useState<Card | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  async function run(work: () => Promise<string | void>) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const done = await work();
      if (done) setNotice(done);
      await Promise.all([cards.reload(), log.reload()]);
      return true;
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Toiminto epäonnistui");
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function download(card: Card, all: boolean) {
    const session = currentSession();
    const response = await fetch(`${API_BASE}/integrations/${card.provider.toLowerCase()}/invoices.zip${all ? "?all=true" : ""}`,
      { method: "POST", headers: { Authorization: `Bearer ${session?.token ?? ""}` } });
    if (!response.ok) {
      const body = await response.json().catch(() => ({}));
      throw new Error((body as { message?: string }).message ?? "Siirtotiedostoa ei voitu tehdä");
    }
    const count = response.headers.get("X-Invoice-Count");
    const name = /filename="([^"]+)"/.exec(response.headers.get("Content-Disposition") ?? "")?.[1] ?? "laskut.zip";
    const link = document.createElement("a");
    link.href = URL.createObjectURL(await response.blob());
    link.download = name;
    link.click();
    return `${count} laskua siirtotiedostossa ${name}.`;
  }

  async function importFile(card: Card, file: File) {
    const session = currentSession();
    const form = new FormData();
    form.append("file", file);
    const response = await fetch(`${API_BASE}/integrations/${card.provider.toLowerCase()}/purchase-invoices`,
      { method: "POST", body: form, headers: { Authorization: `Bearer ${session?.token ?? ""}` } });
    const body = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error((body as { message?: string }).message ?? "Laskua ei voitu tuoda");
    const read = body as { supplierName: string; invoiceNumber: string; message: string };
    return `Ostolasku ${read.invoiceNumber} (${read.supplierName}) tuotu. ${read.message}.`;
  }

  const groups: [string, Card["kind"]][] = [["Tuetut taloushallinto-ohjelmistot", "ACCOUNTING"], ["Laskutus- ja rahoituspalvelut", "EINVOICE"], ["Palkanlaskenta", "PAYROLL"]];
  const lastMonth = new Date(new Date().getFullYear(), new Date().getMonth() - 1, 1);
  const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
  const [from, setFrom] = useState(iso(lastMonth));
  const [to, setTo] = useState(iso(new Date(lastMonth.getFullYear(), lastMonth.getMonth() + 1, 0)));
  // Payroll material defaults to the last finished pay period (Asetukset > Palkanmaksu ja liukuma).
  const payPeriods = useData<{ payroll?: { payPeriod: PayPeriod; payPeriodStart: string | null } }>("/company/settings").data?.payroll;
  const [datesTouched, setDatesTouched] = useState(false);
  useEffect(() => {
    if (!payPeriods || datesTouched) return;
    const period = previousPayPeriod(payPeriods.payPeriod, payPeriods.payPeriodStart, iso(new Date()));
    setFrom(period.from);
    setTo(period.to);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- only when the settings arrive
  }, [payPeriods?.payPeriod, payPeriods?.payPeriodStart]);

  async function payroll(card: Card) {
    const session = currentSession();
    const response = await fetch(`${API_BASE}/integrations/${card.provider.toLowerCase()}/payroll.csv?from=${from}&to=${to}`,
      { method: "POST", headers: { Authorization: `Bearer ${session?.token ?? ""}` } });
    if (!response.ok) {
      const body = await response.json().catch(() => ({}));
      throw new Error((body as { message?: string }).message ?? "Palkka-aineistoa ei voitu tehdä");
    }
    const name = /filename="([^"]+)"/.exec(response.headers.get("Content-Disposition") ?? "")?.[1] ?? "palkka-aineisto.csv";
    const unapproved = Number(response.headers.get("X-Unapproved") ?? 0);
    const link = document.createElement("a");
    link.href = URL.createObjectURL(await response.blob());
    link.download = name;
    link.click();
    return `${response.headers.get("X-Rows")} hyväksyttyä kirjausta tiedostossa ${name}.${unapproved ? ` Hyväksymättä ${unapproved} kirjausta: hyväksy ne kohdassa Tunnit ja lataa uudelleen.` : ""}`;
  }
  return (
    <div className="page-content integrations-page">
      <div className="module-heading">
        <div>
          <p className="eyebrow">Asetukset</p>
          <h1>Integraatiot</h1>
          <p className="subheading">Siirrä laskut kirjanpitoon ja verkkolaskuina eteenpäin, ja tuo toimittajien verkkolaskut ostolaskuiksi.</p>
        </div>
      </div>
      <StateMessage loading={cards.loading && !cards.data} error={cards.error} onRetry={() => void cards.reload()} />
      {notice && <p className="hint" role="status">{notice}</p>}
      {error && <p className="form-error" role="alert">{error}</p>}
      {groups.map(([title, kind]) => (
        <section key={kind} className="panel" aria-labelledby={`int-${kind}`}>
          <h2 id={`int-${kind}`}>{title}</h2>
          <ul className="integration-list">
            {(cards.data ?? []).filter((card) => card.kind === kind).map((card) => {
              const expanded = open === card.provider;
              return (
                <li key={card.provider}>
                  <button type="button" className="integration-head" aria-expanded={expanded} aria-controls={`int-body-${card.provider}`}
                    onClick={() => setOpen(expanded ? null : card.provider)}>
                    <b>{card.label}</b>
                    {card.connected && <span className="state-pill good">{card.mode === "API" ? "Tunnukset tallennettu" : "Käytössä"}</span>}
                    {card.connected && card.salesInvoices && card.waitingInvoices > 0 && <span className="state-pill warn">{card.waitingInvoices} laskua siirtämättä</span>}
                    {expanded ? <Minus size={20} aria-hidden="true" /> : <Plus size={20} aria-hidden="true" />}
                  </button>
                  {expanded && (
                    <div id={`int-body-${card.provider}`} className="integration-body">
                      <p>{card.description}</p>
                      <p><b>Mitä siirtyy:</b></p>
                      <ul>{card.transfers.map((t) => <li key={t}>{t}</li>)}</ul>
                      <p><b>Miten toimii:</b> {HOW[card.kind]}</p>
                      <p className="hint">{card.apiStatus}</p>
                      {card.connected && card.lastTransferAt && <p className="hint">Viimeksi siirretty {dateTime(card.lastTransferAt)}.</p>}
                      <div className="hub-actions">
                        {!card.connected && isOwner && (
                          <button type="button" className="primary-button" disabled={busy}
                            onClick={() => void run(async () => { await request("PUT", `/integrations/${card.provider.toLowerCase()}`, { mode: "FILE" }); return `${card.label} on käytössä.`; })}>
                            Ota käyttöön
                          </button>
                        )}
                        {!card.connected && !isOwner && <p className="hint">Integraation ottaa käyttöön yrityksen omistaja.</p>}
                        {card.connected && card.salesInvoices && (
                          <button type="button" className="primary-button" disabled={busy || card.waitingInvoices === 0}
                            onClick={() => void run(() => download(card, false))}>Lataa uudet laskut ({card.waitingInvoices})</button>
                        )}
                        {card.connected && card.salesInvoices && (
                          <button type="button" className="ghost-button" disabled={busy} onClick={() => void run(() => download(card, true))}>Lataa kaikki laskut</button>
                        )}
                        {card.connected && card.payroll && (
                          <span className="payroll-period">
                            <label htmlFor={`from-${card.provider}`}>Jakso</label>
                            <input id={`from-${card.provider}`} type="date" value={from} onChange={(event) => { setDatesTouched(true); setFrom(event.target.value); }} />
                            <label htmlFor={`to-${card.provider}`} className="sr-only">Jakso päättyy</label>
                            <input id={`to-${card.provider}`} type="date" value={to} onChange={(event) => { setDatesTouched(true); setTo(event.target.value); }} />
                            <button type="button" className="primary-button" disabled={busy} onClick={() => void run(() => payroll(card))}>Lataa palkka-aineisto</button>
                          </span>
                        )}
                        {card.connected && card.purchaseInvoices && (
                          <label className="ghost-button file-pick">
                            <Upload size={15} aria-hidden="true" /> Tuo ostolasku (Finvoice)
                            <input type="file" className="sr-only" accept=".xml,application/xml,text/xml" onChange={(event) => {
                              const file = event.target.files?.[0];
                              event.target.value = "";
                              if (file) void run(() => importFile(card, file));
                            }} />
                          </label>
                        )}
                        {isOwner && (
                          <button type="button" className="ghost-button" disabled={busy} onClick={() => { setError(""); setCredentialsFor(card); }}>Rajapintatunnukset</button>
                        )}
                        {card.connected && isOwner && (
                          <button type="button" className="ghost-button danger" disabled={busy}
                            onClick={() => { if (window.confirm(`Poistetaanko ${card.label} käytöstä? Siirtohistoria säilyy.`)) void run(async () => { await request("DELETE", `/integrations/${card.provider.toLowerCase()}`); return `${card.label} poistettu käytöstä.`; }); }}>
                            Poista käytöstä
                          </button>
                        )}
                      </div>
                    </div>
                  )}
                </li>
              );
            })}
          </ul>
        </section>
      ))}

      <section className="panel" aria-labelledby="int-log">
        <h2 id="int-log">Siirtohistoria</h2>
        <StateMessage loading={log.loading && !log.data} error={log.error} onRetry={() => void log.reload()} />
        {log.data?.length === 0 && <p className="hint">Ei vielä siirtoja.</p>}
        {log.data && log.data.length > 0 && (
          <div className="table-scroll">
            <table className="platform-table">
              <thead><tr><th>Aika</th><th>Järjestelmä</th><th>Suunta</th><th>Asiakirja</th><th>Tila</th><th>Huomio</th></tr></thead>
              <tbody>
                {log.data.map((t) => (
                  <tr key={t.id}>
                    <td>{dateTime(t.createdAt)}</td>
                    <td>{(cards.data ?? []).find((c) => c.provider === t.provider)?.label ?? t.provider}</td>
                    <td>{t.direction === "OUT" ? "Lasku ulos" : "Ostolasku sisään"}</td>
                    <td>{t.documentNumber ?? "–"}</td>
                    <td><span className={`state-pill ${t.status === "DONE" ? "good" : "bad"}`}>{t.status === "DONE" ? "Siirretty" : "Virhe"}</span></td>
                    <td>{t.message ?? ""}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {credentialsFor && (
        <Editor title={`${credentialsFor.label}: rajapintatunnukset`} kicker="Integraatiot" submitLabel="Tallenna tunnukset" saving={busy} error={error}
          onClose={() => setCredentialsFor(null)} onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            const credentials = { clientId: String(form.get("clientId") ?? ""), apiKey: String(form.get("apiKey") ?? ""), companyId: String(form.get("companyId") ?? "") };
            void run(async () => { await request("PUT", `/integrations/${credentialsFor.provider.toLowerCase()}`, { mode: "API", credentials }); return "Tunnukset tallennettu salattuina."; })
              .then((ok) => ok && setCredentialsFor(null));
          }}>
          <PlanNotice feature="INTEGRATIONS" />
          <p className="hint">{credentialsFor.apiStatus} Tunnukset tallennetaan salattuina, eikä niitä näytetä uudelleen.</p>
          <Field label="Käyttäjätunnus tai asiakas-ID"><input name="clientId" autoComplete="off" /></Field>
          <Field label="API-avain tai salasana"><input name="apiKey" type="password" autoComplete="new-password" /></Field>
          <Field label="Yrityksen tunniste järjestelmässä (valinnainen)"><input name="companyId" autoComplete="off" /></Field>
        </Editor>
      )}
    </div>
  );
}
