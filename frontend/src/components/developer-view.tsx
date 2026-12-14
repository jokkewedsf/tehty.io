"use client";

import { FormEvent, useState } from "react";
import { KeyRound, Webhook } from "lucide-react";
import { API_BASE, currentSession, request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { copyText } from "./ai";
import { PlanNotice } from "./plan-notice";
import { Field, StateMessage } from "./ui";

/**
 * Asetukset > Rajapinta (owner): API keys for the public REST API and webhooks that tell another
 * system when something happens. Secrets are shown once, when made.
 */

type Key = { id: number; name: string; prefix: string; access: "READ" | "WRITE"; createdByName: string | null; createdAt: string; lastUsedAt: string | null; revokedAt: string | null;
  expiresAt?: string | null };
type Hook = { id: number; url: string; events: string[]; active: boolean; createdByName: string | null; createdAt: string };
type Delivery = { id: number; webhookId: number; event: string; status: "PENDING" | "DELIVERED" | "FAILED"; attempts: number; lastStatusCode: number | null;
  lastError: string | null; createdAt: string; deliveredAt: string | null; nextAttemptAt: string };
type Hooks = { webhooks: Hook[]; deliveries: Delivery[]; events: string[] };

const EVENT_LABEL: Record<string, string> = {
  "invoice.created": "Lasku luotu", "invoice.paid": "Lasku maksettu", "job.completed": "Työ valmis",
  "quote.accepted": "Tarjous hyväksytty", "survey.answered": "Asiakaspalaute saatu", ping: "Testiviesti",
};
const STATUS_LABEL: Record<Delivery["status"], string> = { PENDING: "Odottaa", DELIVERED: "Toimitettu", FAILED: "Epäonnistui" };

function when(iso: string | null) {
  return iso ? new Date(iso).toLocaleString("fi-FI", { day: "numeric", month: "numeric", year: "numeric", hour: "2-digit", minute: "2-digit" }) : "–";
}

function Secret({ title, value, onDone }: { title: string; value: string; onDone: () => void }) {
  return (
    <div className="secret-once" role="status">
      <b>{title}</b>
      <code>{value}</code>
      <span className="hint">Kopioi talteen nyt. Sitä ei näytetä uudelleen.</span>
      <div className="hub-actions">
        <button type="button" className="primary-button" onClick={() => void copyText(value)}>Kopioi</button>
        <button type="button" className="ghost-button" onClick={onDone}>Valmis</button>
      </div>
    </div>
  );
}

export function DeveloperView() {
  const keys = useData<Key[]>("/developer/keys");
  const hooks = useData<Hooks>("/developer/webhooks");
  const [secret, setSecret] = useState<{ title: string; value: string } | null>(null);
  const [events, setEvents] = useState<string[]>(["invoice.paid", "job.completed"]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function run(work: () => Promise<void>) {
    setBusy(true);
    setError("");
    try {
      await work();
      await Promise.all([keys.reload(), hooks.reload()]);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Toiminto epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  function createKey(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    void run(async () => {
      const created = await request<{ secret: string }>("POST", "/developer/keys", { name: data.get("name"), access: data.get("access"), expiresOn: data.get("expiresOn") || null });
      setSecret({ title: "Uusi API-avain", value: created.secret });
      form.reset();
    });
  }

  function createHook(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    void run(async () => {
      const created = await request<{ secret: string }>("POST", "/developer/webhooks", { url: data.get("url"), events });
      setSecret({ title: "Webhookin allekirjoitusavain", value: created.secret });
      form.reset();
    });
  }

  const apiAddress = (typeof window !== "undefined" && API_BASE.startsWith("/") ? window.location.origin : "") + API_BASE;
  const liveKeys = (keys.data ?? []).filter((k) => !k.revokedAt);
  return (
    <div className="stack">
      <PlanNotice feature="INTEGRATIONS" />
      {currentSession()?.mode !== "api" && <p className="plan-notice" role="note">Demossa avaimet ja webhookit ovat esimerkkejä: mitään ei lähetetä eikä avaimilla pääse oikeaan rajapintaan.</p>}
      <section className="panel">
        <h2>Rajapinta muille järjestelmille</h2>
        <p className="hint">
          Kentän tietoja voi lukea ja muuttaa REST-rajapinnan kautta osoitteessa <code>{apiAddress}</code>. Lähetä avain otsakkeessa <code>X-Api-Key</code>.
          Rajapinnan kuvaus: <a href={`${API_BASE}/openapi.json`} target="_blank" rel="noreferrer">openapi.json</a>.
        </p>
      </section>
      {secret && <Secret title={secret.title} value={secret.value} onDone={() => setSecret(null)} />}
      {error && <p className="form-error" role="alert">{error}</p>}

      <section className="panel" aria-labelledby="dev-keys">
        <h2 id="dev-keys"><KeyRound size={18} aria-hidden="true" /> API-avaimet</h2>
        <p className="hint">Lukuavain näkee tiedot kuten lukuoikeuksinen käyttäjä. Kirjoitusavain toimii kuten toimistokäyttäjä. Avain ei voi hallita käyttäjiä, pakettia eikä avaimia.</p>
        <form className="field-editor-row" onSubmit={createKey}>
          <div className="grow"><Field label="Avaimen nimi"><input name="name" required maxLength={120} placeholder="esim. Raportointi" /></Field></div>
          <Field label="Oikeus">
            <select name="access" defaultValue="READ">
              <option value="READ">Vain luku</option>
              <option value="WRITE">Luku ja kirjoitus</option>
            </select>
          </Field>
          <Field label="Voimassa asti (valinnainen)"><input name="expiresOn" type="date" /></Field>
          <button type="submit" className="primary-button" disabled={busy}>Luo avain</button>
        </form>
        <StateMessage loading={keys.loading && !keys.data} error={keys.error} onRetry={() => void keys.reload()} />
        {keys.data && liveKeys.length === 0 && <p className="hint">Ei API-avaimia.</p>}
        {liveKeys.length > 0 && (
          <div className="table-scroll">
            <table className="platform-table">
              <thead><tr><th>Nimi</th><th>Avain</th><th>Oikeus</th><th>Luonut</th><th>Käytetty viimeksi</th><th>Voimassa asti</th><th><span className="sr-only">Toiminnot</span></th></tr></thead>
              <tbody>
                {liveKeys.map((k) => (
                  <tr key={k.id}>
                    <td>{k.name}</td><td><code>{k.prefix}…</code></td><td>{k.access === "WRITE" ? "Luku ja kirjoitus" : "Vain luku"}</td>
                    <td>{k.createdByName} {when(k.createdAt)}</td><td>{when(k.lastUsedAt)}</td><td>{k.expiresAt ? new Date(k.expiresAt).toLocaleDateString("fi-FI") : "–"}</td>
                    <td><button type="button" className="ghost-button" disabled={busy}
                      onClick={() => { if (window.confirm(`Poistetaanko avain ${k.name} käytöstä? Sitä käyttävät järjestelmät lakkaavat toimimasta.`)) void run(() => request("DELETE", `/developer/keys/${k.id}`)); }}>Poista käytöstä</button></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section className="panel" aria-labelledby="dev-hooks">
        <h2 id="dev-hooks"><Webhook size={18} aria-hidden="true" /> Webhookit</h2>
        <p className="hint">
          Kenttä lähettää tapahtumasta viestin (POST, JSON) antamaasi https-osoitteeseen. Viesti on allekirjoitettu: otsake <code>X-Kentta-Signature</code> sisältää
          <code> t=aikaleima,v1=</code>HMAC-SHA256 tekstistä <code>aikaleima.viesti</code>. Epäonnistunut toimitus yritetään uudelleen viisi kertaa vuorokauden aikana.
        </p>
        <form onSubmit={createHook} className="stack">
          <Field label="Osoite (https://)"><input name="url" type="url" required maxLength={500} placeholder="https://esimerkki.fi/kentta-webhook" /></Field>
          <fieldset className="event-checks">
            <legend>Tapahtumat</legend>
            {(hooks.data?.events ?? Object.keys(EVENT_LABEL).filter((e) => e !== "ping")).map((e) => (
              <label key={e}>
                <input type="checkbox" checked={events.includes(e)} onChange={(change) => setEvents(change.target.checked ? [...events, e] : events.filter((x) => x !== e))} />
                {EVENT_LABEL[e] ?? e} <code>{e}</code>
              </label>
            ))}
          </fieldset>
          <div><button type="submit" className="primary-button" disabled={busy || events.length === 0}>Lisää webhook</button></div>
        </form>
        {(hooks.data?.webhooks ?? []).length > 0 && (
          <ul className="message-list">
            {hooks.data!.webhooks.map((h) => (
              <li key={h.id}>
                <b>{h.url}</b>
                <p className="hint">{h.events.map((e) => EVENT_LABEL[e] ?? e).join(", ")} · lisännyt {h.createdByName} {when(h.createdAt)}</p>
                <div className="hub-actions">
                  <button type="button" className="ghost-button" disabled={busy} onClick={() => void run(() => request("POST", `/developer/webhooks/${h.id}/test`))}>Lähetä testiviesti</button>
                  <button type="button" className="ghost-button" disabled={busy}
                    onClick={() => { if (window.confirm("Poistetaanko webhook?")) void run(() => request("DELETE", `/developer/webhooks/${h.id}`)); }}>Poista</button>
                </div>
              </li>
            ))}
          </ul>
        )}
      </section>

      <section className="panel" aria-labelledby="dev-log">
        <h2 id="dev-log">Toimitukset</h2>
        <StateMessage loading={hooks.loading && !hooks.data} error={hooks.error} onRetry={() => void hooks.reload()} />
        {hooks.data && hooks.data.deliveries.length === 0 && <p className="hint">Ei vielä toimituksia.</p>}
        {(hooks.data?.deliveries ?? []).length > 0 && (
          <div className="table-scroll">
            <table className="platform-table">
              <thead><tr><th>Aika</th><th>Tapahtuma</th><th>Tila</th><th>Yrityksiä</th><th>Huomio</th></tr></thead>
              <tbody>
                {hooks.data!.deliveries.map((d) => (
                  <tr key={d.id}>
                    <td>{when(d.createdAt)}</td><td>{EVENT_LABEL[d.event] ?? d.event}</td>
                    <td><span className={`state-pill ${d.status === "DELIVERED" ? "good" : d.status === "FAILED" ? "bad" : ""}`}>{STATUS_LABEL[d.status]}</span></td>
                    <td>{d.attempts}</td>
                    <td>{d.lastError ?? (d.status === "PENDING" && d.attempts > 0 ? `Uusi yritys ${when(d.nextAttemptAt)}` : "")}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
