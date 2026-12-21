"use client";

import { useEffect, useMemo, useState } from "react";
import { Download, FileText, Inbox, Plus, Send, ThumbsDown, ThumbsUp, Archive, ListChecks } from "lucide-react";
import { fileBlobUrl, request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import { downloadQuotePdf } from "@/lib/pdf";
import { quoteSheet, sellerFromCompany } from "@/lib/payments";
import { portalHref } from "@/lib/portal-link";
import { useData } from "@/lib/use-data";
import type { Company, Customer, Project, Quote } from "@/lib/types";
import { QuoteFollowUpLine, QuoteOptionsCard, type QuoteOption } from "./quote-options";
import { Editor, Field, StateMessage, StatusBadge } from "./ui";
import { AiButton, useAi } from "./ai";
import { QuoteRequestDialog, type QuotePrefill } from "./ai-features";
import { QuoteEditor } from "./quote-editor";

/**
 * Tarjoukset as a sales pipeline: requests → sent → won or lost (and the archive), with counts and
 * values per stage, an owner and a follow-up date per quote, filters and a CSV export.
 */

type Stage = "requests" | "sent" | "won" | "lost" | "all" | "archive";
const STAGES: { id: Stage; label: string; icon: React.ReactNode; match: (quote: Quote) => boolean }[] = [
  { id: "requests", label: "Pyynnöt", icon: <Inbox size={18} />, match: (quote) => quote.status === "REQUEST" || quote.status === "DRAFT" },
  { id: "sent", label: "Tarjotut", icon: <Send size={18} />, match: (quote) => quote.status === "SENT" },
  { id: "won", label: "Voitetut", icon: <ThumbsUp size={18} />, match: (quote) => quote.status === "ACCEPTED" },
  { id: "lost", label: "Hävityt", icon: <ThumbsDown size={18} />, match: (quote) => quote.status === "REJECTED" },
  { id: "all", label: "Kaikki", icon: <ListChecks size={18} />, match: (quote) => quote.status !== "ARCHIVED" },
  { id: "archive", label: "Arkisto", icon: <Archive size={18} />, match: (quote) => quote.status === "ARCHIVED" },
];
const SOURCES = ["Puhelin", "Sähköposti", "Verkkosivut", "Urakkamaailma", "Suositus", "Vanha asiakas", "Muu"];
type Person = { id: number; name: string; role: string };

function day(iso: string | null | undefined) {
  if (!iso) return "–";
  return new Date(iso.length <= 10 ? `${iso}T12:00:00` : iso).toLocaleDateString("fi-FI");
}

export function QuotesPipeline({ search }: { search: string }) {
  const quotes = useData<Quote[]>("/quotes");
  const people = useData<Person[]>("/technicians");
  const company = useData<Company>("/company");
  const [stage, setStage] = useState<Stage>("requests");
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const [dateField, setDateField] = useState<"created" | "followUp" | "decided">("created");
  const [owner, setOwner] = useState("");
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [creating, setCreating] = useState<"request" | "quote" | "ai" | null>(null);
  const [prefill, setPrefill] = useState<QuotePrefill | null>(null);
  const ai = useAi();
  const [pricing, setPricing] = useState<Quote | null>(null);
  const [error, setError] = useState("");
  const reload = quotes.reload;
  useEffect(() => {
    const refresh = () => void reload();
    window.addEventListener("focus", refresh);
    return () => window.removeEventListener("focus", refresh);
  }, [reload]);

  const filtered = useMemo(() => (quotes.data ?? []).filter((quote) => {
    const term = search.trim().toLowerCase();
    if (term && !`${quote.quoteNumber} ${quote.title} ${quote.customerName ?? ""}`.toLowerCase().includes(term)) return false;
    if (owner && String(quote.ownerId ?? "") !== owner) return false;
    const date = (dateField === "created" ? quote.createdAt : dateField === "followUp" ? quote.followUpDate : quote.decidedAt)?.slice(0, 10);
    if ((from || to) && !date) return false;
    if (from && date! < from) return false;
    if (to && date! > to) return false;
    return true;
  }), [quotes.data, search, owner, dateField, from, to]);
  const current = STAGES.find((item) => item.id === stage)!;
  const rows = filtered.filter(current.match).sort((a, b) => (a.followUpDate ?? "9999").localeCompare(b.followUpDate ?? "9999") || (b.createdAt ?? "").localeCompare(a.createdAt ?? ""));
  const value = rows.reduce((sum, quote) => sum + (quote.subtotal ?? 0), 0);
  const won = filtered.filter((quote) => quote.status === "ACCEPTED").length;
  const lost = filtered.filter((quote) => quote.status === "REJECTED").length;
  const winRate = won + lost ? Math.round((won / (won + lost)) * 100) : null;
  const selected = (quotes.data ?? []).find((quote) => quote.id === selectedId) ?? null;
  const today = new Date().toISOString().slice(0, 10);

  async function exportCsv() {
    setError("");
    try {
      const url = await fileBlobUrl(`/quotes/export.csv${stage === "all" ? "" : `?status=${{ requests: "REQUEST", sent: "SENT", won: "ACCEPTED", lost: "REJECTED", archive: "ARCHIVED" }[stage]}`}`);
      const link = document.createElement("a");
      link.href = url;
      link.download = "tarjoukset.csv";
      document.body.appendChild(link);
      link.click();
      link.remove();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Lataus epäonnistui");
    }
  }

  return (
    <div className="page-content">
      <div className="welcome-row">
        <div>
          <p className="eyebrow">Myynti</p>
          <h1>Tarjoukset</h1>
          <p className="subheading">Pyynnöstä tarjoukseen ja kaupaksi. Jokaisella tarjouksella on vastuuhenkilö ja seuraava yhteydenottopäivä.</p>
        </div>
        <div className="quick-create">
          <button className="primary-button" type="button" onClick={() => setCreating("request")}><Plus size={16} aria-hidden="true" /> Uusi tarjouspyyntö</button>
          <button className="ghost-button" type="button" onClick={() => setCreating("quote")}><Plus size={16} aria-hidden="true" /> Uusi tarjous</button>
          {ai.can("QUOTE_FROM_REQUEST") && <AiButton label="Pyyntö tekstistä" onClick={() => setCreating("ai")} />}
        </div>
      </div>

      <nav className="stage-tabs" aria-label="Tarjousten vaiheet">
        {STAGES.map((item) => {
          const count = filtered.filter(item.match).length;
          return (
            <button key={item.id} type="button" className={`stage-tab${stage === item.id ? " active" : ""}`} aria-pressed={stage === item.id} onClick={() => { setStage(item.id); setSelectedId(null); }}>
              <span aria-hidden="true">{item.icon}</span><span>{item.label}</span><b>{count}</b>
            </button>
          );
        })}
      </nav>

      <div className="pipeline-kpis">
        <div><span>Määrä</span><b>{rows.length} kpl</b></div>
        <div><span>Arvo (alv 0 %)</span><b>{formatEuro(value)}</b></div>
        {(stage === "won" || stage === "lost" || stage === "all") && <div><span>Voittoprosentti</span><b>{winRate === null ? "–" : `${winRate} %`}</b><small>{won} voitettu, {lost} hävitty</small></div>}
      </div>

      <div className="pipeline-filters">
        <label>Alkaen<input type="date" value={from} onChange={(event) => setFrom(event.target.value)} /></label>
        <label>Päättyen<input type="date" value={to} onChange={(event) => setTo(event.target.value)} /></label>
        <label>Päivämäärä
          <select value={dateField} onChange={(event) => setDateField(event.target.value as typeof dateField)}>
            <option value="created">Luontipäivä</option><option value="followUp">Seuraava yhteydenotto</option><option value="decided">Päätöspäivä</option>
          </select>
        </label>
        <label>Vastuuhenkilö
          <select value={owner} onChange={(event) => setOwner(event.target.value)}>
            <option value="">Kaikki</option>
            {(people.data ?? []).map((person) => <option key={person.id} value={person.id}>{person.name}</option>)}
          </select>
        </label>
        <button className="ghost-button" type="button" onClick={() => void exportCsv()}><Download size={16} aria-hidden="true" /> Lataa CSV</button>
      </div>
      {error && <p className="form-error" role="alert">{error}</p>}
      <StateMessage loading={quotes.loading && !quotes.data} error={quotes.error} empty={!quotes.loading && rows.length === 0} onRetry={() => void quotes.reload()} />

      <div className="split pipeline-split">
        <ul className="pipeline-list">
          {rows.map((quote) => {
            const overdue = quote.followUpDate && quote.followUpDate < today && ["REQUEST", "DRAFT", "SENT"].includes(quote.status);
            return (
              <li key={quote.id}>
                <button type="button" className={`pipeline-card${selectedId === quote.id ? " active" : ""}`} onClick={() => setSelectedId(quote.id)}>
                  <span className="pipeline-card-top">
                    <span className={overdue ? "follow-up overdue" : "follow-up"}>{quote.followUpDate ? `${day(quote.followUpDate)}${overdue ? " · myöhässä" : ""}` : "Ei yhteydenottopäivää"}</span>
                    <StatusBadge status={quote.status} />
                  </span>
                  <b>{quote.quoteNumber} · {quote.title}</b>
                  <span className="pipeline-card-meta"><span>{quote.customerName}</span><span>{quote.ownerName ?? "Ei vastuuhenkilöä"}</span><span className="value">{quote.status === "REQUEST" ? "Hinnoittelematta" : formatEuro(quote.subtotal)}</span></span>
                </button>
              </li>
            );
          })}
        </ul>
        <aside className="panel pipeline-detail">
          {selected ? (
            <QuoteDetail quote={selected} people={people.data ?? []} company={company.data} onPrice={() => setPricing(selected)}
              onChanged={() => void quotes.reload()} />
          ) : <div className="empty-state">Valitse tarjous nähdäksesi tiedot ja seuraavat askeleet.</div>}
        </aside>
      </div>

      {creating === "ai" && <QuoteRequestDialog onClose={() => setCreating((c) => (c === "ai" ? null : c))} onUse={(p) => { setPrefill(p); setCreating("request"); }} />}
      {creating === "request" && <RequestEditor people={people.data ?? []} prefill={prefill} onClose={() => { setCreating(null); setPrefill(null); }} onCreated={(quote) => { setCreating(null); setStage("requests"); void quotes.reload().then(() => setSelectedId(quote.id)); }} />}
      {creating === "quote" && <QuoteEditor onClose={() => setCreating(null)} onCreated={(quote) => { setCreating(null); setStage("requests"); void quotes.reload().then(() => setSelectedId(quote.id)); }} />}
      {pricing && <QuoteEditor fromRequest={pricing} onClose={() => setPricing(null)} onCreated={(quote) => { setPricing(null); void quotes.reload().then(() => setSelectedId(quote.id)); }} />}
    </div>
  );
}

function RequestEditor({ people, prefill, onClose, onCreated }: { people: Person[]; prefill?: QuotePrefill | null; onClose: () => void; onCreated: (quote: Quote) => void }) {
  const customers = useData<Customer[]>("/customers");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  return (
    <Editor title="Uusi tarjouspyyntö" kicker={prefill ? "Tekoälyn luonnos – tarkista" : "Tarjoukset"} submitLabel="Tallenna" saving={saving} error={error} onClose={onClose} onSubmit={(event) => {
      event.preventDefault();
      const form = new FormData(event.currentTarget);
      const clientName = String(form.get("clientName") ?? "").trim();
      const existing = (customers.data ?? []).find((customer) => customer.name.toLowerCase() === clientName.toLowerCase())
        ?? (prefill?.customerId && prefill.clientName.toLowerCase() === clientName.toLowerCase() ? { id: prefill.customerId } : undefined);
      setSaving(true);
      setError("");
      request<Quote>("POST", "/quotes/requests", {
        customerId: existing?.id ?? null, clientName, title: form.get("title"), description: form.get("description"), source: form.get("source"),
        ownerId: form.get("ownerId") ? Number(form.get("ownerId")) : null, followUpDate: form.get("followUpDate") || null,
      }).then(onCreated, (failure) => { setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui"); setSaving(false); });
    }}>
      <Field label="Asiakas"><input name="clientName" required list="request-customers" autoComplete="off" placeholder="Valitse tai kirjoita uusi" defaultValue={prefill?.clientName ?? ""} /></Field>
      <datalist id="request-customers">{(customers.data ?? []).map((customer) => <option key={customer.id} value={customer.name} />)}</datalist>
      <Field label="Mitä asiakas pyytää"><input name="title" required maxLength={200} placeholder="esim. Kylpyhuoneremontti" defaultValue={prefill?.title ?? ""} /></Field>
      <Field label="Lisätiedot"><textarea name="description" rows={prefill ? 10 : 3} maxLength={4000} placeholder="Koko, toiveet, aikataulu, kuvat sähköpostissa…" defaultValue={prefill?.description ?? ""} /></Field>
      <Field label="Mistä pyyntö tuli"><select name="source" defaultValue={SOURCES.find((source) => prefill?.source && source.toLowerCase() === prefill.source.toLowerCase()) ?? (prefill?.source ? "Muu" : "Puhelin")}>{SOURCES.map((source) => <option key={source}>{source}</option>)}</select></Field>
      <Field label="Vastuuhenkilö"><select name="ownerId" defaultValue=""><option value="">Ei vielä</option>{people.map((person) => <option key={person.id} value={person.id}>{person.name}</option>)}</select></Field>
      <Field label="Seuraava yhteydenotto"><input name="followUpDate" type="date" defaultValue={new Date(Date.now() + 2 * 86400000).toISOString().slice(0, 10)} /></Field>
    </Editor>
  );
}

function QuoteDetail({ quote, people, company, onPrice, onChanged }: { quote: Quote; people: Person[]; company: Company | null; onPrice: () => void; onChanged: () => void }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [losing, setLosing] = useState(false);
  async function change(body: Record<string, unknown>) {
    setBusy(true);
    setError("");
    try {
      await request("PUT", `/quotes/${quote.id}/pipeline`, body);
      onChanged();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
    } finally {
      setBusy(false);
    }
  }
  async function share(open: boolean) {
    setBusy(true);
    setError("");
    try {
      const updated = quote.shareToken ? quote : await request<Quote>("POST", `/quotes/${quote.id}/share`);
      const link = portalHref(updated.shareToken || "");
      if (open) window.open(link, "_blank", "noopener");
      else { await navigator.clipboard?.writeText(link).catch(() => undefined); setNotice("Asiakaslinkki kopioitu. Tarjous on nyt Tarjotut-vaiheessa."); }
      onChanged();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Linkin teko epäonnistui");
    } finally {
      setBusy(false);
    }
  }
  const request_ = quote.status === "REQUEST";
  return (
    <>
      <p className="section-kicker">{quote.quoteNumber}{quote.source ? ` · ${quote.source}` : ""}</p>
      <h2>{quote.title}</h2>
      <p className="subheading">{quote.customerName} · luotu {day(quote.createdAt)}</p>
      {quote.requestDescription && <p className="pre request-text">{quote.requestDescription}</p>}
      {!request_ && <div className="kv"><span>Arvo alv 0 %</span><b>{formatEuro(quote.subtotal)}</b></div>}
      {!request_ && <div className="kv"><span>Yhteensä</span><b>{formatEuro(quote.totalAmount)}</b></div>}
      <QuoteOptionsCard key={`o-${quote.id}-${quote.status}`} quote={quote} onChanged={onChanged} />
      <QuoteFollowUpLine quote={quote} onChanged={onChanged} />
      {quote.lostReason && <p className="hint">Häviön syy: {quote.lostReason}</p>}
      {quote.responseName && <p className="hint">Asiakas vastasi: {quote.responseName}{quote.responseComment ? ` · ${quote.responseComment}` : ""}</p>}

      <div className="pipeline-fields">
        <label>Vastuuhenkilö
          <select value={quote.ownerId ?? ""} disabled={busy} onChange={(event) => void change({ ownerId: event.target.value ? Number(event.target.value) : 0 })}>
            <option value="">Ei vastuuhenkilöä</option>
            {people.map((person) => <option key={person.id} value={person.id}>{person.name}</option>)}
          </select>
        </label>
        <label>Seuraava yhteydenotto
          <input type="date" value={quote.followUpDate ?? ""} disabled={busy} onChange={(event) => void change(event.target.value ? { followUpDate: event.target.value } : { clearFollowUp: true })} />
        </label>
      </div>

      <div className="hub-actions">
        {request_ && <button className="primary-button" type="button" disabled={busy} onClick={onPrice}>Hinnoittele</button>}
        {quote.status === "DRAFT" && <button className="primary-button" type="button" disabled={busy} onClick={() => void share(false)}><Send size={15} aria-hidden="true" /> Lähetä asiakkaalle</button>}
        {!request_ && company && <button className="ghost-button" type="button" onClick={() => void request<QuoteOption[]>("GET", `/quotes/${quote.id}/options`).then((options) => downloadQuotePdf(quoteSheet({ ...quote, options }, sellerFromCompany(company))))}><FileText size={15} aria-hidden="true" /> PDF</button>}
        {(quote.status === "SENT" || quote.status === "DRAFT") && <button className="ghost-button" type="button" disabled={busy} onClick={() => void share(true)}>Asiakkaan näkymä</button>}
        {["DRAFT", "SENT", "REJECTED"].includes(quote.status) && <button className="ghost-button" type="button" disabled={busy} onClick={() => void change({ status: "ACCEPTED" })}><ThumbsUp size={15} aria-hidden="true" /> Voitettu</button>}
        {["REQUEST", "DRAFT", "SENT", "ACCEPTED"].includes(quote.status) && !quote.convertedProjectId && <button className="ghost-button" type="button" disabled={busy} onClick={() => setLosing(true)}><ThumbsDown size={15} aria-hidden="true" /> Hävitty</button>}
        {quote.status === "ACCEPTED" && !quote.convertedProjectId && (
          <button className="primary-button" type="button" disabled={busy} onClick={() => { setBusy(true); request<Project>("POST", `/quotes/${quote.id}/convert-to-project`, { name: quote.title }).then(() => { setNotice("Työ luotu tarjouksesta."); onChanged(); }, (failure) => setError(failure instanceof Error ? failure.message : "Työn luonti epäonnistui")).finally(() => setBusy(false)); }}>Luo työ</button>
        )}
        {quote.status !== "ARCHIVED" && <button className="ghost-button" type="button" disabled={busy} onClick={() => void change({ status: "ARCHIVED" })}><Archive size={15} aria-hidden="true" /> Arkistoi</button>}
      </div>
      {quote.convertedProjectId && <p className="hint">Tarjouksesta on tehty työ.</p>}
      {notice && <p className="form-success" role="status">{notice}</p>}
      {error && <p className="form-error" role="alert">{error}</p>}
      {losing && (
        <Editor title="Merkitse hävityksi" kicker={quote.quoteNumber} submitLabel="Tallenna" saving={busy} error={error} onClose={() => setLosing(false)} onSubmit={(event) => {
          event.preventDefault();
          const reason = String(new FormData(event.currentTarget).get("reason") ?? "");
          void change({ status: "REJECTED", lostReason: reason }).then(() => setLosing(false));
        }}>
          <Field label="Miksi tarjous hävittiin">
            <select name="reason" required defaultValue="">
              <option value="" disabled>Valitse</option>
              {["Hinta liian korkea", "Kilpailija valittiin", "Aikataulu ei sopinut", "Asiakas luopui hankkeesta", "Ei vastausta asiakkaalta", "Muu syy"].map((reason) => <option key={reason}>{reason}</option>)}
            </select>
          </Field>
        </Editor>
      )}
    </>
  );
}
