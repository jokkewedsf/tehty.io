"use client";

import { useState } from "react";
import { CalendarClock, KeyRound, MapPin, Pencil, Plus, Repeat, Trash2 } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import { useData } from "@/lib/use-data";
import type { Customer, ServiceContract, Site } from "@/lib/types";
import { Editor, Field, StateMessage } from "./ui";

const day = (iso: string | null) => (iso ? new Date(`${iso}T00:00:00`).toLocaleDateString("fi-FI") : "–");
const text = (form: FormData, name: string) => String(form.get(name) ?? "").trim();
const num = (form: FormData, name: string) => (text(form, name) === "" ? null : Number(text(form, name).replace(",", ".").replace(/\s/g, "")));

function siteAddress(site: Site): string {
  return [site.address, [site.postalCode, site.city].filter(Boolean).join(" ")].filter(Boolean).join(", ");
}

/** Kohteet on the customer card: the places where the customer's work is done. */
export function SitesCard({ customerId, canEdit }: { customerId: number; canEdit: boolean }) {
  const sites = useData<Site[]>(`/sites?customerId=${customerId}`);
  const [editing, setEditing] = useState<Site | "new" | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const draft = editing === "new" ? null : editing;
  const run = async (work: () => Promise<unknown>) => {
    setBusy(true);
    setError("");
    try {
      await work();
      await sites.reload();
      setEditing(null);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
    } finally {
      setBusy(false);
    }
  };
  return (
    <section className="sites-card" aria-labelledby={`sites-${customerId}`}>
      <div className="hub-card-head">
        <h3 id={`sites-${customerId}`}><MapPin size={16} aria-hidden="true" /> Kohteet</h3>
        {canEdit && <button type="button" className="ghost-button small-button" onClick={() => setEditing("new")}><Plus size={15} aria-hidden="true" /> Uusi kohde</button>}
      </div>
      <StateMessage loading={sites.loading && !sites.data} error={sites.error} onRetry={() => void sites.reload()} />
      {sites.data?.length === 0 && <p className="hint">Ei kohteita. Lisää esim. taloyhtiön rappu, asunto tai konehuone, niin työt ja huollot löytyvät kohteittain.</p>}
      <ul className="plain-list site-list">
        {(sites.data ?? []).map((site) => (
          <li key={site.id}>
            <div><b>{site.name}</b><small>{siteAddress(site) || "Osoite puuttuu"}</small>
              {site.accessInfo && <small className="site-access"><KeyRound size={13} aria-hidden="true" /> {site.accessInfo}</small>}</div>
            {canEdit && <span className="site-actions">
              <button type="button" className="icon-button" aria-label={`Muokkaa kohdetta ${site.name}`} onClick={() => setEditing(site)}><Pencil size={15} /></button>
              <button type="button" className="icon-button" aria-label={`Poista kohde ${site.name}`} disabled={busy}
                onClick={() => { if (window.confirm(`Poistetaanko kohde ${site.name}? Työt säilyvät.`)) void run(() => request("DELETE", `/sites/${site.id}`)); }}><Trash2 size={15} /></button>
            </span>}
          </li>
        ))}
      </ul>
      {editing && (
        <Editor title={draft ? "Muokkaa kohdetta" : "Uusi kohde"} kicker="Kohde" onClose={() => { setEditing(null); setError(""); }} saving={busy} error={error}
          submitLabel={draft ? "Tallenna" : "Lisää kohde"} onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            const body = { name: text(form, "name"), address: text(form, "address"), postalCode: text(form, "postalCode"), city: text(form, "city"),
              accessInfo: text(form, "accessInfo"), notes: text(form, "notes") };
            void run(() => request(draft ? "PUT" : "POST", draft ? `/sites/${draft.id}` : `/customers/${customerId}/sites`, body));
          }}>
          <Field label="Kohteen nimi"><input name="name" required maxLength={120} defaultValue={draft?.name ?? ""} placeholder="esim. A-rappu, IV-konehuone" /></Field>
          <Field label="Katuosoite"><input name="address" maxLength={200} defaultValue={draft?.address ?? ""} /></Field>
          <div className="form-row">
            <Field label="Postinumero"><input name="postalCode" inputMode="numeric" pattern="\d{5}" defaultValue={draft?.postalCode ?? ""} /></Field>
            <Field label="Postitoimipaikka"><input name="city" maxLength={80} defaultValue={draft?.city ?? ""} /></Field>
          </div>
          <Field label="Kulku ja avaimet"><input name="accessInfo" maxLength={500} defaultValue={draft?.accessInfo ?? ""} placeholder="esim. avain isännöitsijältä, ovikoodi 1234" /></Field>
          <Field label="Muistiinpanot"><textarea name="notes" rows={3} maxLength={2000} defaultValue={draft?.notes ?? ""} /></Field>
        </Editor>
      )}
    </section>
  );
}

/** Sopimukset: service contracts that make the next visit and the recurring fee by themselves. */
export function ContractsView({ onOpenJob }: { onOpenJob: (id: number) => void }) {
  const contracts = useData<ServiceContract[]>("/contracts");
  const customers = useData<Customer[]>("/customers");
  const [editing, setEditing] = useState<ServiceContract | "new" | null>(null);
  const [customerId, setCustomerId] = useState<number | null>(null);
  const sites = useData<Site[]>(customerId ? `/sites?customerId=${customerId}` : null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const draft = editing === "new" ? null : editing;
  const open = (contract: ServiceContract | "new") => { setEditing(contract); setCustomerId(contract === "new" ? null : contract.customerId); setError(""); };
  const run = async (work: () => Promise<unknown>, after?: (result: unknown) => void) => {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const result = await work();
      await contracts.reload();
      after?.(result);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Toiminto epäonnistui");
    } finally {
      setBusy(false);
    }
  };
  const rows = contracts.data ?? [];
  return (
    <div className="page-content module-page">
      <div className="module-heading">
        <div><p className="eyebrow">Toistuvat työt</p><h1>Sopimukset</h1>
          <p className="subheading">Huoltosopimus tekee seuraavan käynnin työksi itsestään ja laskun luonnoksen laskutuspäivänä. Uudet työt syntyvät joka aamu.</p></div>
        <div className="heading-actions">
          <button className="ghost-button" type="button" disabled={busy} onClick={() => void run(() => request<{ visits: number; fees: number; feesWaiting: number }>("POST", "/contracts/run"), (r) => {
            const x = r as { visits: number; fees: number; feesWaiting: number };
            setNotice(`Luotiin ${x.visits} käyntiä ja ${x.fees} laskuluonnosta.${x.feesWaiting ? ` ${x.feesWaiting} laskua odottaa tilinumeroa ja Y-tunnusta (Asetukset > Yrityksen tiedot).` : ""}`);
          })}><Repeat size={16} aria-hidden="true" /> Luo erääntyneet nyt</button>
          <button className="primary-button" type="button" onClick={() => open("new")}><Plus size={16} aria-hidden="true" /> Uusi sopimus</button>
        </div>
      </div>
      {notice && <p className="form-success" role="status">{notice}</p>}
      {error && !editing && <p className="form-error" role="alert">{error}</p>}
      <StateMessage loading={contracts.loading && !contracts.data} error={contracts.error} onRetry={() => void contracts.reload()} />
      {contracts.data && rows.length === 0 && (
        <div className="empty-state"><p>Ei sopimuksia vielä.</p><p className="hint">Esimerkiksi ilmanvaihdon kausihuolto kahdesti vuodessa ja vuosimaksu tammikuussa.</p></div>
      )}
      <ul className="contract-list">
        {rows.map((c) => (
          <li key={c.id} className={c.active ? "panel" : "panel is-paused"}>
            <div className="contract-main">
              <p className="section-kicker">{c.customerName}{c.siteName ? ` · ${c.siteName}` : ""}</p>
              <h2>{c.name}{!c.active && <span className="state-pill warn">Tauolla</span>}</h2>
              <dl className="contract-facts">
                {c.visitIntervalMonths && <div><dt><CalendarClock size={14} aria-hidden="true" /> Käynti</dt><dd>{c.visitIntervalMonths} kk välein · seuraava {day(c.nextVisitDate)}{c.visitBudget ? ` · ${formatEuro(c.visitBudget)}` : ""}</dd></div>}
                {c.feeIntervalMonths && <div><dt><Repeat size={14} aria-hidden="true" /> Lasku</dt><dd>{formatEuro(c.feeAmount ?? 0)} (alv 0 %) {c.feeIntervalMonths} kk välein · seuraava {day(c.nextFeeDate)}</dd></div>}
              </dl>
            </div>
            <div className="contract-actions">
              {c.visitIntervalMonths && <button className="ghost-button" type="button" disabled={busy}
                onClick={() => void run(() => request<{ projectId: number; code: string }>("POST", `/contracts/${c.id}/visit`), (r) => {
                  const x = r as { projectId: number; code: string };
                  setNotice(`Käynti luotu: ${x.code}.`);
                })}>Luo käynti nyt</button>}
              {c.lastVisitProjectId && <button className="ghost-button" type="button" onClick={() => onOpenJob(c.lastVisitProjectId!)}>Viimeisin työ</button>}
              <button className="ghost-button" type="button" onClick={() => open(c)}><Pencil size={15} aria-hidden="true" /> Muokkaa</button>
            </div>
          </li>
        ))}
      </ul>
      {editing && (
        <Editor title={draft ? "Muokkaa sopimusta" : "Uusi sopimus"} kicker="Sopimus" onClose={() => { setEditing(null); setError(""); }} saving={busy} error={error}
          submitLabel={draft ? "Tallenna" : "Luo sopimus"} onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            const visits = form.get("hasVisits") === "on";
            const fees = form.get("hasFees") === "on";
            const body = {
              customerId: Number(form.get("customerId")), siteId: num(form, "siteId"), name: text(form, "name"), description: text(form, "description"),
              visitIntervalMonths: visits ? num(form, "visitIntervalMonths") : null, nextVisitDate: visits ? text(form, "nextVisitDate") || null : null,
              visitBudget: visits ? num(form, "visitBudget") : null,
              feeAmount: fees ? num(form, "feeAmount") : null, feeIntervalMonths: fees ? num(form, "feeIntervalMonths") : null,
              nextFeeDate: fees ? text(form, "nextFeeDate") || null : null, feeText: fees ? text(form, "feeText") : null,
              leadDays: num(form, "leadDays") ?? 14, active: form.get("active") === "on",
            };
            void run(() => request(draft ? "PUT" : "POST", draft ? `/contracts/${draft.id}` : "/contracts", body), () => setEditing(null));
          }}>
          <Field label="Sopimuksen nimi"><input name="name" required maxLength={120} defaultValue={draft?.name ?? ""} placeholder="esim. Ilmanvaihdon kausihuolto" /></Field>
          <div className="form-row">
            <Field label="Asiakas">
              <select name="customerId" required value={customerId ?? ""} onChange={(e) => setCustomerId(e.target.value ? Number(e.target.value) : null)}>
                <option value="">Valitse asiakas</option>
                {(customers.data ?? []).map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </select>
            </Field>
            <Field label="Kohde (valinnainen)">
              <select name="siteId" defaultValue={draft?.siteId ?? ""} key={`${customerId}-${sites.data?.length ?? 0}`}>
                <option value="">Asiakkaan osoite</option>
                {(sites.data ?? []).map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
              </select>
            </Field>
          </div>
          <Field label="Työn kuvaus (tulee jokaiseen käyntiin)"><textarea name="description" rows={2} maxLength={2000} defaultValue={draft?.description ?? ""} /></Field>
          <fieldset className="form-section">
            <legend><label className="check"><input type="checkbox" name="hasVisits" defaultChecked={draft ? Boolean(draft.visitIntervalMonths) : true} /> Toistuva käynti</label></legend>
            <div className="form-row">
              <Field label="Väli (kk)"><input name="visitIntervalMonths" type="number" min={1} max={36} defaultValue={draft?.visitIntervalMonths ?? 6} /></Field>
              <Field label="Seuraava käynti"><input name="nextVisitDate" type="date" defaultValue={draft?.nextVisitDate ?? ""} /></Field>
            </div>
            <div className="form-row">
              <Field label="Käynnin budjetti (€)"><input name="visitBudget" inputMode="decimal" defaultValue={draft?.visitBudget ?? ""} /></Field>
              <Field label="Työ luodaan päivää ennen"><input name="leadDays" type="number" min={0} max={90} defaultValue={draft?.leadDays ?? 14} /></Field>
            </div>
          </fieldset>
          <fieldset className="form-section">
            <legend><label className="check"><input type="checkbox" name="hasFees" defaultChecked={draft ? Boolean(draft.feeIntervalMonths) : false} /> Toistuva laskutus (vuosimaksu, vuokra)</label></legend>
            <div className="form-row">
              <Field label="Summa, alv 0 % (€)"><input name="feeAmount" inputMode="decimal" defaultValue={draft?.feeAmount ?? ""} /></Field>
              <Field label="Väli (kk)"><input name="feeIntervalMonths" type="number" min={1} max={36} defaultValue={draft?.feeIntervalMonths ?? 12} /></Field>
            </div>
            <div className="form-row">
              <Field label="Seuraava lasku"><input name="nextFeeDate" type="date" defaultValue={draft?.nextFeeDate ?? ""} /></Field>
              <Field label="Laskurivin teksti"><input name="feeText" maxLength={200} defaultValue={draft?.feeText ?? ""} placeholder="esim. Huoltosopimus" /></Field>
            </div>
            <p className="hint">Laskusta tulee luonnos Laskut-sivulle. Tarkista ja lähetä se tavalliseen tapaan.</p>
          </fieldset>
          <label className="check"><input type="checkbox" name="active" defaultChecked={draft?.active ?? true} /> Sopimus on voimassa</label>
          {draft && <button type="button" className="link-button danger" disabled={busy}
            onClick={() => { if (window.confirm(`Poistetaanko sopimus ${draft.name}? Jo luodut työt ja laskut säilyvät.`)) void run(() => request("DELETE", `/contracts/${draft.id}`), () => setEditing(null)); }}>Poista sopimus</button>}
        </Editor>
      )}
    </div>
  );
}

/** The site of a job, with how to get in, on the job page. */
export function JobSiteLine({ siteId }: { siteId: number }) {
  const sites = useData<Site[]>("/sites");
  const site = sites.data?.find((s) => s.id === siteId);
  if (!site) return null;
  return <div><dt>Kohde</dt><dd>{site.name}{site.accessInfo ? ` · ${site.accessInfo}` : ""}</dd></div>;
}
