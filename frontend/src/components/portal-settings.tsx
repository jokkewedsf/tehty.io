"use client";

import { useState, type FormEvent } from "react";
import { Copy, ExternalLink, Link2, Mail, RefreshCw } from "lucide-react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { Field, StateMessage } from "./ui";

type FormSettings = { enabled: boolean; formKey: string; intro: string | null; services: string[]; thanks: string | null; formUrl: string; portalUrl: string };

/** Links point at this app's own address in the demo and on a computer; the server gives the company's address. */
function here(url: string) {
  if (typeof window === "undefined") return url;
  try {
    const u = new URL(url, window.location.origin);
    return `${window.location.origin}${window.location.pathname.replace(/\/[^/]*$/, "")}${u.pathname}${u.search}`.replace(/([^:])\/\//g, "$1/");
  } catch {
    return url;
  }
}

async function copy(text: string, done: (message: string) => void) {
  try {
    await navigator.clipboard.writeText(text);
    done("Kopioitu leikepöydälle.");
  } catch {
    done(text);
  }
}

/** Asetukset > Kotisivun lomake ja asiakasportaali. */
export function PortalSettings({ canEdit }: { canEdit: boolean }) {
  const settings = useData<FormSettings>("/request-form");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const s = settings.data;

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await request("PUT", "/request-form", {
        enabled: data.get("enabled") === "on", intro: String(data.get("intro") ?? ""), thanks: String(data.get("thanks") ?? ""),
        services: String(data.get("services") ?? "").split("\n").map((v) => v.trim()).filter(Boolean),
      });
      await settings.reload();
      setNotice("Tallennettu.");
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  if (!s) return <StateMessage loading={settings.loading} error={settings.error} onRetry={() => void settings.reload()} />;
  const formUrl = here(s.formUrl);
  const portalUrl = here(s.portalUrl);
  const snippet = `<iframe src="${formUrl}" title="Tarjouspyyntö" style="width:100%;max-width:640px;height:900px;border:0"></iframe>`;
  return (
    <form className="stack" onSubmit={(e) => void save(e)}>
      <fieldset disabled={!canEdit} className="form-section">
        <legend>Tarjouspyyntölomake kotisivulle</legend>
        <p className="hint">Asiakas täyttää lomakkeen kotisivuillasi. Pyyntö tulee Kenttään kohtaan Asiakkaat &gt; Tarjoukset &gt; Pyynnöt, ja saat siitä ilmoituksen ja sähköpostin. Asiakas saa vahvistuksen sähköpostiinsa.</p>
        <label className="check"><input type="checkbox" name="enabled" defaultChecked={s.enabled} /> Lomake ja asiakasportaali käytössä</label>
        <Field label="Esittelyteksti lomakkeen alussa"><textarea name="intro" rows={2} maxLength={1000} defaultValue={s.intro ?? ""} placeholder="Kerro, mitä tarvitset. Palaamme asiaan arkipäivän aikana." /></Field>
        <Field label="Palvelut (yksi per rivi)"><textarea name="services" rows={4} defaultValue={s.services.join("\n")} /></Field>
        <Field label="Kiitosteksti lähetyksen jälkeen"><textarea name="thanks" rows={2} maxLength={1000} defaultValue={s.thanks ?? ""} placeholder="Kiitos yhteydenotosta! Palaamme asiaan pian." /></Field>
      </fieldset>
      {error && <p className="form-error" role="alert">{error}</p>}
      {notice && <p className="hint" role="status">{notice}</p>}
      {canEdit && <div className="form-actions"><button className="primary-button" type="submit" disabled={busy}>Tallenna</button></div>}

      <section className="form-section link-box">
        <h3>Lomakkeen osoite</h3>
        <code className="link-code">{formUrl}</code>
        <div className="inline-actions">
          <button type="button" className="ghost-button small-button" onClick={() => void copy(formUrl, setNotice)}><Copy size={15} aria-hidden="true" /> Kopioi linkki</button>
          <a className="ghost-button small-button" href={formUrl} target="_blank" rel="noreferrer"><ExternalLink size={15} aria-hidden="true" /> Avaa lomake</a>
          <button type="button" className="ghost-button small-button" onClick={() => void copy(snippet, setNotice)}><Copy size={15} aria-hidden="true" /> Kopioi upotuskoodi</button>
        </div>
        <p className="hint">Laita linkki kotisivun &quot;Pyydä tarjous&quot; -napin taakse tai liitä upotuskoodi sivulle, niin lomake näkyy suoraan sivulla.</p>
        <h3>Asiakasportaalin kirjautumissivu</h3>
        <code className="link-code">{portalUrl}</code>
        <div className="inline-actions">
          <button type="button" className="ghost-button small-button" onClick={() => void copy(portalUrl, setNotice)}><Copy size={15} aria-hidden="true" /> Kopioi linkki</button>
        </div>
        <p className="hint">Asiakas antaa sähköpostinsa ja saa henkilökohtaisen linkin, jos osoite on asiakasrekisterissä. Voit myös lähettää linkin asiakaskortilta.</p>
        {canEdit && (
          <button type="button" className="ghost-button small-button" disabled={busy} onClick={() => {
            if (!window.confirm("Vaihdetaanko osoite? Vanha lomakkeen osoite lakkaa toimimasta, ja kotisivun linkki pitää päivittää.")) return;
            void request("POST", "/request-form/new-key").then(() => settings.reload()).then(() => setNotice("Uusi osoite luotu."));
          }}><RefreshCw size={15} aria-hidden="true" /> Vaihda osoite (esim. roskapostin takia)</button>
        )}
      </section>
    </form>
  );
}

/** On the customer card: send or copy the customer's portal link. */
export function CustomerPortalButtons({ customerId, hasEmail }: { customerId: number; hasEmail: boolean }) {
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  async function link(send: boolean) {
    setBusy(true);
    setMessage("");
    try {
      const result = await request<{ url: string; to: string }>("POST", `/customers/${customerId}/portal-link`, { send });
      if (send) setMessage(`Linkki lähetetty osoitteeseen ${result.to}.`);
      else await copy(here(result.url), setMessage);
    } catch (failure) {
      setMessage(failure instanceof Error ? failure.message : "Linkin luonti epäonnistui");
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="portal-buttons">
      <h3 className="detail-subhead"><Link2 size={15} aria-hidden="true" /> Asiakasportaali</h3>
      <div className="inline-actions">
        <button type="button" className="ghost-button small-button" disabled={busy || !hasEmail} onClick={() => void link(true)}><Mail size={15} aria-hidden="true" /> Lähetä linkki</button>
        <button type="button" className="ghost-button small-button" disabled={busy} onClick={() => void link(false)}><Copy size={15} aria-hidden="true" /> Kopioi linkki</button>
      </div>
      {message && <p className="hint" role="status">{message}</p>}
    </div>
  );
}
