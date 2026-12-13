"use client";

import { useState } from "react";
import { CalendarCheck, Copy, Link2, RefreshCw, Unplug } from "lucide-react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { StateMessage } from "./ui";
import { PlanNotice } from "./plan-notice";

/** Calendar feed link and Google / Outlook connections for the signed-in user. */

type Feed = { url: string; webcalUrl: string; googleUrl: string; outlookUrl: string; scope: "MINE" | "ALL" };
type Provider = {
  provider: "GOOGLE" | "MICROSOFT"; name: string; configured: boolean; connected: boolean; accountEmail: string | null;
  status: string | null; lastSyncAt: string | null; lastError: string | null;
};
type Overview = { feed: Feed | null; providers: Provider[] };

const RESULT: Record<string, { text: string; error?: boolean }> = {
  ok: { text: "Kalenteri on yhdistetty. Käyntisi näkyvät siellä hetken kuluttua." },
  peruttu: { text: "Kalenterin yhdistäminen peruttiin.", error: true },
  virhe: { text: "Kalenteria ei voitu yhdistää. Yritä uudelleen.", error: true },
};

function when(iso: string | null) {
  if (!iso) return "ei vielä";
  return new Date(iso).toLocaleString("fi-FI", { day: "numeric", month: "numeric", hour: "2-digit", minute: "2-digit" });
}

export function CalendarView({ office, result }: { office: boolean; result: string | null }) {
  const overview = useData<Overview>("/calendar");
  const [message, setMessage] = useState<{ text: string; error?: boolean } | null>(result ? RESULT[result] ?? null : null);
  const [busy, setBusy] = useState("");
  const [copied, setCopied] = useState(false);

  async function run(label: string, work: () => Promise<unknown>, done?: string) {
    setBusy(label);
    setMessage(null);
    try {
      await work();
      if (done) setMessage({ text: done });
    } catch (failure) {
      setMessage({ text: failure instanceof Error ? failure.message : "Toiminto epäonnistui", error: true });
    } finally {
      setBusy("");
      await overview.reload();
    }
  }

  async function connect(provider: Provider) {
    setBusy(provider.provider);
    setMessage(null);
    try {
      const { url } = await request<{ url: string }>("POST", `/calendar/connections/${provider.provider.toLowerCase()}/start`);
      window.location.assign(url);
    } catch (failure) {
      setMessage({ text: failure instanceof Error ? failure.message : "Yhdistäminen epäonnistui", error: true });
      setBusy("");
    }
  }

  const feed = overview.data?.feed ?? null;
  return (
    <div className="page-content">
      <div className="welcome-row">
        <div>
          <p className="eyebrow">Asetukset</p>
          <h1>Kalenteri</h1>
          <p className="subheading">Näe Kentän käynnit omassa kalenterissasi puhelimessa ja tietokoneella.</p>
        </div>
      </div>
      {message && <p className={message.error ? "form-error" : "form-success"} role="status">{message.text}</p>}
      <StateMessage loading={overview.loading && !overview.data} error={overview.error} onRetry={() => void overview.reload()} />

      {overview.data && (
        <>
          <section className="panel calendar-section" aria-labelledby="connect-title">
            <h2 id="connect-title">Yhdistä oma kalenteri</h2>
            <PlanNotice feature="CALENDAR_SYNC" />
            <p className="subheading">Suositeltu. Käynnit siirtyvät kalenteriisi muutamassa minuutissa ja päivittyvät, kun aikataulu muuttuu.
              Kalenterisi varatut ajat näkyvät aikataulussa, jotta toimisto ei varaa päällekkäistä käyntiä. Tapahtumien nimiä ei näytetä.</p>
            <div className="provider-grid">
              {overview.data.providers.map((provider) => (
                <article className="provider-card" key={provider.provider}>
                  <div className="provider-head">
                    <CalendarCheck size={22} aria-hidden="true" />
                    <div><b>{provider.name}</b>
                      <small>{!provider.configured ? "Ei vielä käytössä" : provider.connected
                        ? `${provider.accountEmail ?? "Yhdistetty"}${provider.status === "ERROR" ? "" : ` · päivitetty ${when(provider.lastSyncAt)}`}`
                        : "Ei yhdistetty"}</small>
                    </div>
                    {provider.connected && provider.status !== "ERROR" && <span className="badge">Yhdistetty</span>}
                  </div>
                  {provider.lastError && <p className="form-error">{provider.lastError}</p>}
                  {!provider.configured ? (
                    <p className="hint">Palvelun ylläpitäjä ottaa tämän käyttöön. Siihen asti voit käyttää kalenterilinkkiä alla.</p>
                  ) : provider.connected && provider.status !== "ERROR" ? (
                    <div className="provider-actions">
                      <button className="ghost-button" type="button" disabled={busy !== ""}
                        onClick={() => void run(`sync-${provider.provider}`, async () => {
                          const result = await request<{ created: number; updated: number; deleted: number }>("POST", `/calendar/connections/${provider.provider.toLowerCase()}/sync`);
                          setMessage({ text: `Kalenteri päivitetty: ${result.created} uutta, ${result.updated} muutettua, ${result.deleted} poistettua käyntiä.` });
                        })}>
                        <RefreshCw size={15} aria-hidden="true" /> {busy === `sync-${provider.provider}` ? "Päivitetään…" : "Päivitä nyt"}
                      </button>
                      <button className="ghost-button danger" type="button" disabled={busy !== ""}
                        onClick={() => {
                          if (!window.confirm(`Katkaistaanko yhteys? Tulevat käynnit poistetaan kalenteristasi ${provider.name}.`)) return;
                          void run(`off-${provider.provider}`, () => request("DELETE", `/calendar/connections/${provider.provider.toLowerCase()}`), "Yhteys katkaistu.");
                        }}>
                        <Unplug size={15} aria-hidden="true" /> Katkaise yhteys
                      </button>
                    </div>
                  ) : (
                    <button className="primary-button" type="button" disabled={busy !== ""} onClick={() => void connect(provider)}>
                      {busy === provider.provider ? "Avataan…" : provider.status === "ERROR" ? "Yhdistä uudelleen" : `Yhdistä ${provider.provider === "GOOGLE" ? "Google" : "Outlook"}`}
                    </button>
                  )}
                </article>
              ))}
            </div>
          </section>

          <section className="panel calendar-section" aria-labelledby="feed-title">
            <h2 id="feed-title">Kalenterilinkki</h2>
            <p className="subheading">Toimii missä tahansa kalenterissa (Google, Outlook, iPhone) ilman kirjautumista. Kalenteri hakee muutokset itse:
              Outlook ja iPhone noin puolen tunnin välein, Google harvemmin, jopa kerran vuorokaudessa.</p>
            {feed ? (
              <>
                <div className="feed-url">
                  <label htmlFor="feed-url" className="sr-only">Kalenterilinkki</label>
                  <input id="feed-url" readOnly value={feed.url} onFocus={(event) => event.currentTarget.select()} />
                  <button className="ghost-button" type="button" onClick={() => {
                    void navigator.clipboard?.writeText(feed.url).then(() => { setCopied(true); setTimeout(() => setCopied(false), 2000); });
                  }}><Copy size={15} aria-hidden="true" /> {copied ? "Kopioitu" : "Kopioi"}</button>
                </div>
                <p className="hint">{feed.scope === "ALL" ? "Linkissä ovat kaikkien käynnit." : "Linkissä ovat omat käyntisi ja taulun korttien määräpäivät."}
                  {" "}Älä jaa linkkiä: kuka tahansa linkin saanut näkee käynnit.</p>
                <div className="provider-actions">
                  <a className="primary-button" href={feed.googleUrl} target="_blank" rel="noopener noreferrer"><Link2 size={15} aria-hidden="true" /> Lisää Google-kalenteriin</a>
                  <a className="ghost-button" href={feed.outlookUrl} target="_blank" rel="noopener noreferrer">Lisää Outlookiin</a>
                  <a className="ghost-button" href={feed.webcalUrl}>iPhone / Mac</a>
                </div>
                <div className="provider-actions secondary">
                  <button className="link-button" type="button" disabled={busy !== ""} onClick={() => {
                    if (!window.confirm("Tehdäänkö uusi linkki? Vanha linkki lakkaa toimimasta, ja kalenteri pitää lisätä uudelleen.")) return;
                    void run("feed", () => request("POST", "/calendar/feed", { scope: feed.scope }), "Uusi linkki tehty. Lisää se kalenteriisi uudelleen.");
                  }}>Tee uusi linkki</button>
                  <button className="link-button danger" type="button" disabled={busy !== ""} onClick={() => {
                    if (!window.confirm("Poistetaanko linkki? Kalenteri lakkaa päivittymästä.")) return;
                    void run("feed", () => request("DELETE", "/calendar/feed"), "Linkki poistettu.");
                  }}>Poista linkki</button>
                </div>
              </>
            ) : (
              <div className="provider-actions">
                <button className="primary-button" type="button" disabled={busy !== ""} onClick={() => void run("feed", () => request("POST", "/calendar/feed", { scope: "MINE" }))}>
                  Luo kalenterilinkki omista käynneistä
                </button>
                {office && (
                  <button className="ghost-button" type="button" disabled={busy !== ""} onClick={() => void run("feed", () => request("POST", "/calendar/feed", { scope: "ALL" }))}>
                    Koko yrityksen käynnit
                  </button>
                )}
              </div>
            )}
          </section>
        </>
      )}
    </div>
  );
}
