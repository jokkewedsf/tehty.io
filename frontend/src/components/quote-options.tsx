"use client";

import { useState, type FormEvent } from "react";
import { BellRing, Pencil, Plus, Trash2 } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import type { Quote } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { DEFAULT_FOLLOW_UP, type CompanySettings, type QuoteFollowUp } from "@/lib/company-settings";
import { Editor, Field, StateMessage } from "./ui";

export type QuoteOption = { id: number; title: string; description: string | null; amount: number; amountWithVat: number; selected: boolean };

/**
 * Lisävalinnat on the office's quote: extras the customer may tick on the quote page (e.g. a wall
 * bracket or extra piping), each with its own price. Fixed once the customer has answered; then it
 * shows what the customer chose.
 */
export function QuoteOptionsCard({ quote, onChanged }: { quote: Quote; onChanged?: () => void }) {
  const options = useData<QuoteOption[]>(`/quotes/${quote.id}/options`);
  const [editing, setEditing] = useState<QuoteOption | "new" | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const answered = quote.status === "ACCEPTED" || quote.status === "REJECTED" || Boolean(quote.respondedAt);
  const list = options.data ?? [];
  if (quote.status === "REQUEST") return null;
  const draft = editing === "new" ? null : editing;

  async function run(work: () => Promise<unknown>) {
    setBusy(true);
    setError("");
    try {
      await work();
      await options.reload();
      setEditing(null);
      onChanged?.();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  const chosen = list.filter((o) => o.selected);
  return (
    <section className="quote-options">
      <div className="hub-card-head">
        <h3>Lisävalinnat</h3>
        {!answered && <button type="button" className="ghost-button small-button" onClick={() => { setError(""); setEditing("new"); }}><Plus size={15} aria-hidden="true" /> Lisää</button>}
      </div>
      {list.length === 0 && <p className="hint">{answered ? "Ei lisävalintoja." : "Lisää valinnaisia lisätöitä tai -tuotteita, jotka asiakas voi rastittaa tarjoussivulla. Ne nostavat keskimääräistä kauppaa."}</p>}
      <ul className="plain-list option-list">
        {list.map((o) => (
          <li key={o.id} className={answered && o.selected ? "chosen" : ""}>
            <div><b>{o.title}</b>{o.description && <small>{o.description}</small>}</div>
            <span className="option-price">{formatEuro(o.amountWithVat)}{answered ? (o.selected ? " · valittu" : " · ei valittu") : ""}</span>
            {!answered && <>
              <button type="button" className="icon-button" aria-label={`Muokkaa: ${o.title}`} onClick={() => { setError(""); setEditing(o); }}><Pencil size={15} /></button>
              <button type="button" className="icon-button" aria-label={`Poista: ${o.title}`} disabled={busy} onClick={() => void run(() => request("DELETE", `/quotes/${quote.id}/options/${o.id}`))}><Trash2 size={15} /></button>
            </>}
          </li>
        ))}
      </ul>
      {answered && chosen.length > 0 && <p className="hint">Asiakas valitsi lisävalintoja {formatEuro(chosen.reduce((s, o) => s + o.amountWithVat, 0))} edestä. Ne lisätään työn budjettiin, kun teet tarjouksesta työn.</p>}
      {error && !editing && <p className="form-error" role="alert">{error}</p>}
      {editing && (
        <Editor title={draft ? "Muokkaa lisävalintaa" : "Uusi lisävalinta"} kicker={quote.quoteNumber} onClose={() => setEditing(null)} saving={busy} error={error}
          submitLabel={draft ? "Tallenna" : "Lisää"} onSubmit={(event) => {
            event.preventDefault();
            const data = new FormData(event.currentTarget);
            const body = { title: String(data.get("title") ?? ""), description: String(data.get("description") ?? ""), amount: Number(String(data.get("amount") ?? "").replace(",", ".")) };
            void run(() => request(draft ? "PUT" : "POST", draft ? `/quotes/${quote.id}/options/${draft.id}` : `/quotes/${quote.id}/options`, body));
          }}>
          <Field label="Nimi"><input name="title" required maxLength={160} defaultValue={draft?.title ?? ""} placeholder="esim. Ulkoyksikön seinäteline" /></Field>
          <Field label="Kuvaus (valinnainen)"><input name="description" maxLength={1000} defaultValue={draft?.description ?? ""} /></Field>
          <Field label="Hinta alv 0 % (€)"><input name="amount" inputMode="decimal" required defaultValue={draft ? String(draft.amount).replace(".", ",") : ""} /></Field>
        </Editor>
      )}
    </section>
  );
}

/** Follow-ups on a sent quote: how many went out, and "Lähetä muistutus" now. */
export function QuoteFollowUpLine({ quote, onChanged }: { quote: Quote; onChanged: () => void }) {
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  if (quote.status !== "SENT") return null;
  const sent = quote.followUpsSent ?? 0;
  return (
    <div className="follow-up-line">
      <p className="hint">
        {quote.sentAt ? `Lähetetty ${new Date(quote.sentAt).toLocaleDateString("fi-FI")}. ` : ""}
        {sent > 0 ? `Muistutettu ${sent} ${sent === 1 ? "kerran" : "kertaa"}${quote.lastFollowUpAt ? `, viimeksi ${new Date(quote.lastFollowUpAt).toLocaleDateString("fi-FI")}` : ""}.` : "Ei vielä muistutettu."}
      </p>
      <button type="button" className="ghost-button small-button" disabled={busy} onClick={() => {
        setBusy(true);
        setMessage("");
        request("POST", `/quotes/${quote.id}/follow-up`).then(() => { setMessage("Muistutus lähetetty asiakkaalle."); onChanged(); },
          (failure) => setMessage(failure instanceof Error ? failure.message : "Lähetys epäonnistui")).finally(() => setBusy(false));
      }}><BellRing size={15} aria-hidden="true" /> Lähetä muistutus nyt</button>
      {message && <p className="hint" role="status">{message}</p>}
    </div>
  );
}

/** Asetukset → Tarjousten muistutukset: on/off, the two days after sending, and the e-mail text. */
export function QuoteFollowUpSettings({ canEdit }: { canEdit: boolean }) {
  const settings = useData<CompanySettings>("/company/settings");
  const [draft, setDraft] = useState<QuoteFollowUp | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const s = settings.data;
  const f = draft ?? s?.quoteFollowUp ?? null;
  const set = (change: Partial<QuoteFollowUp>) => f && setDraft({ ...f, ...change });

  function save(event: FormEvent) {
    event.preventDefault();
    if (!s || !f) return;
    setBusy(true);
    setError("");
    setNotice("");
    request<CompanySettings>("PUT", "/admin/company/settings", { ...s, quoteFollowUp: f })
      .then(() => { setNotice("Muistutukset tallennettu."); setDraft(null); return settings.reload(); })
      .catch((failure) => setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui"))
      .finally(() => setBusy(false));
  }

  if (!s || !f) return <StateMessage loading={settings.loading} error={settings.error} onRetry={() => void settings.reload()} />;
  return (
    <form className="stack" onSubmit={save}>
      <fieldset disabled={!canEdit} className="form-section">
        <legend>Tarjousten muistutukset</legend>
        <p className="hint">Kun tarjous on lähetetty asiakkaalle eikä siihen ole vastattu, Kenttä lähettää asiakkaalle sähköpostimuistutuksen, jossa on linkki tarjoukseen. Muistutus lähtee arkiaamuisin klo 9, eikä enää sen jälkeen, kun asiakas on vastannut tai tarjous on vanhentunut.</p>
        <label className="check-row"><input type="checkbox" checked={f.enabled} onChange={(e) => set({ enabled: e.currentTarget.checked })} /> Lähetä muistutukset automaattisesti</label>
        <div className="form-grid">
          <Field label="Ensimmäinen muistutus, päivää lähetyksestä"><input inputMode="numeric" value={String(f.firstDays)} onChange={(e) => set({ firstDays: Number(e.currentTarget.value) || 0 })} /></Field>
          <Field label="Toinen muistutus, päivää lähetyksestä (0 = ei toista)"><input inputMode="numeric" value={String(f.secondDays)} onChange={(e) => set({ secondDays: Number(e.currentTarget.value) || 0 })} /></Field>
        </div>
        <Field label="Muistutuksen teksti"><textarea rows={4} maxLength={2000} value={f.text} onChange={(e) => set({ text: e.currentTarget.value })} /></Field>
        <button type="button" className="ghost-button small-button" onClick={() => set({ text: DEFAULT_FOLLOW_UP })}>Palauta oletusteksti</button>
        <p className="hint">Viestiin lisätään automaattisesti tarjouksen numero, otsikko, summa, voimassaolo ja linkki. Muistutuksen voi lähettää myös käsin tarjouksen sivulta.</p>
      </fieldset>
      {error && <p className="form-error" role="alert">{error}</p>}
      {notice && <p className="hint" role="status">{notice}</p>}
      {canEdit && <div className="form-actions"><button className="primary-button" type="submit" disabled={busy || !draft}>Tallenna</button></div>}
    </form>
  );
}
