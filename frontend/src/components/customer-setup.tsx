"use client";

import { useEffect, useState } from "react";
import { ExternalLink, Plus, Sparkles, Trash2 } from "lucide-react";
import { request } from "@/lib/api";
import { Field } from "./ui";

type Company = { name: string | null; businessId: string | null; streetAddress: string | null; postalCode: string | null; city: string | null;
  email: string | null; phone: string | null; iban: string | null; bic: string | null; website: string | null; paymentTermDays: number | null };
type Row = Record<string, string | number | null>;
type Setup = { company: Company; industry: string | null; starterSet: boolean; workTypes: Row[]; materials: Row[]; customers: Row[]; users: Row[]; notes: string | null };
type Result = { workTypesAdded: number; workTypesUpdated: number; materialsAdded: number; materialsUpdated: number; customersAdded: number;
  customersSkipped: number; invites: { name: string; email: string; role: string; link: string }[]; warnings: string[] };
type Column = { key: string; label: string; type?: "number" | "select"; options?: [string, string][]; width?: string };

const INDUSTRIES: [string, string][] = [["", "Ei valittu"], ["LVI", "LVI"], ["SAHKO", "Sähkö"], ["RAKENNUS", "Rakennus"], ["KIINTEISTO", "Kiinteistöhuolto"]];
const COMPANY_FIELDS: [keyof Company, string][] = [["name", "Yrityksen nimi"], ["streetAddress", "Katuosoite"], ["postalCode", "Postinumero"], ["city", "Postitoimipaikka"],
  ["email", "Sähköposti laskuille"], ["phone", "Puhelin"], ["iban", "Tilinumero (IBAN)"], ["bic", "BIC"]];

const WORK: Column[] = [{ key: "name", label: "Työlaji" }, { key: "hourlyRate", label: "Myyntihinta €/h (alv 0)", type: "number" }, { key: "costRate", label: "Kustannus €/h", type: "number" }];
const MATERIALS: Column[] = [{ key: "name", label: "Tuote" }, { key: "sku", label: "Tuotekoodi" }, { key: "salePrice", label: "Myyntihinta €", type: "number" }, { key: "purchasePrice", label: "Ostohinta €", type: "number" }];
const CUSTOMERS: Column[] = [{ key: "name", label: "Asiakas" }, { key: "businessId", label: "Y-tunnus" },
  { key: "type", label: "Tyyppi", type: "select", options: [["COMPANY", "Yritys / taloyhtiö"], ["PRIVATE", "Yksityinen"], ["GOVERNMENT", "Julkinen"]] },
  { key: "email", label: "Sähköposti" }, { key: "phone", label: "Puhelin" }, { key: "address", label: "Osoite" }, { key: "postalCode", label: "Postinro" }, { key: "city", label: "Kaupunki" }];
const USERS: Column[] = [{ key: "firstName", label: "Etunimi" }, { key: "lastName", label: "Sukunimi" }, { key: "email", label: "Sähköposti" },
  { key: "role", label: "Rooli", type: "select", options: [["TECHNICIAN", "Asentaja"], ["OFFICE", "Toimisto"], ["OWNER", "Omistaja"]] }];

/** Ylläpito > asiakas > Käyttöönotto: paste what you know about the client, check the draft, and fill their Kenttä. */
export function CustomerSetupWizard({ tenantId, tenantName, url, onClose }: { tenantId: number; tenantName: string; url: string | null; onClose: () => void }) {
  const base = `/platform/tenants/${tenantId}/setup`;
  const [step, setStep] = useState<"paste" | "review" | "done">("paste");
  const [text, setText] = useState("");
  const [setup, setSetup] = useState<Setup | null>(null);
  const [result, setResult] = useState<Result | null>(null);
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");

  useEffect(() => {
    void request<Setup>("GET", base).then(setSetup).catch((e: unknown) => setError(e instanceof Error ? e.message : "Tietoja ei voitu hakea"));
  }, [base]);

  async function run<T>(label: string, work: () => Promise<T>): Promise<T | null> {
    setBusy(label); setError("");
    try {
      return await work();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Toiminto epäonnistui");
      return null;
    } finally {
      setBusy("");
    }
  }

  async function extract() {
    const draft = await run("extract", () => request<Setup>("POST", `${base}/extract`, { text }));
    if (draft) { setSetup({ ...draft, company: { ...draft.company, paymentTermDays: setup?.company.paymentTermDays ?? 14 } }); setStep("review"); }
  }

  async function lookup() {
    if (!setup?.company.businessId) return;
    const c = await run("lookup", () => request<Company>("GET", `${base}/register?businessId=${encodeURIComponent(setup.company.businessId ?? "")}`));
    if (c) setSetup({ ...setup, company: { ...setup.company, name: c.name ?? setup.company.name, streetAddress: c.streetAddress ?? setup.company.streetAddress,
      postalCode: c.postalCode ?? setup.company.postalCode, city: c.city ?? setup.company.city, website: c.website ?? setup.company.website } });
  }

  async function apply() {
    if (!setup) return;
    const r = await run("apply", () => request<Result>("POST", base, setup));
    if (r) { setResult(r); setStep("done"); }
  }

  const company = setup?.company;
  const setCompany = (patch: Partial<Company>) => setup && setSetup({ ...setup, company: { ...setup.company, ...patch } });
  const setList = (key: "workTypes" | "materials" | "customers" | "users", rows: Row[]) => setup && setSetup({ ...setup, [key]: rows });

  return (
    <div className="modal-scrim">
      <div className="create-modal setup-wizard" role="dialog" aria-labelledby="setup-title">
        <div className="panel-heading">
          <div><p className="section-kicker">Käyttöönotto</p><h2 id="setup-title">{tenantName}</h2></div>
          <button className="ghost-button small-button" type="button" onClick={onClose}>Sulje</button>
        </div>
        <ol className="setup-steps">
          {[["paste", "1. Liitä tiedot"], ["review", "2. Tarkista"], ["done", "3. Valmis"]].map(([id, label]) => <li key={id} className={step === id ? "active" : ""}>{label}</li>)}
        </ol>
        {error && <p className="form-error" role="alert">{error}</p>}

        {step === "paste" && (
          <>
            <p className="hint">Liitä kaikki, mitä asiakkaasta on: verkkosivun teksti, sähköpostit, hinnasto, asiakaslista ja henkilöstö sähköposteineen. Tekoäly tekee
              niistä luonnoksen, jonka tarkistat ennen kuin mitään tallennetaan. Yrityksen virallinen nimi ja osoite haetaan Y-tunnuksella kaupparekisteristä.</p>
            <Field label="Asiakkaan tiedot">
              <textarea rows={14} value={text} onChange={(e) => setText(e.target.value)} placeholder={"Putki Oy, Y-tunnus 1234567-8\nAsennustyö 64 €/h, päivystys 95 €/h\nAsiakkaita: As Oy Kuusikko, …\nAsentajat: Matti Meikäläinen matti@putki.fi …"} />
            </Field>
            <div className="modal-actions">
              <button className="ghost-button" type="button" disabled={!setup} onClick={() => setStep("review")}>Täytä itse</button>
              <button className="primary-button" type="button" disabled={!text.trim() || busy !== ""} onClick={() => void extract()}>
                <Sparkles size={16} aria-hidden="true" /> {busy === "extract" ? "Luetaan…" : "Lue tiedot tekoälyllä"}
              </button>
            </div>
          </>
        )}

        {step === "review" && setup && company && (
          <>
            {setup.notes && <p className="hint setup-notes">Tekoälyn huomio: {setup.notes}</p>}
            <fieldset className="form-section settings-form">
              <legend>Yrityksen tiedot</legend>
              <div className="form-row">
                <Field label="Y-tunnus"><input value={company.businessId ?? ""} onChange={(e) => setCompany({ businessId: e.target.value || null })} /></Field>
                <div className="setup-lookup"><button className="ghost-button" type="button" disabled={!company.businessId || busy !== ""} onClick={() => void lookup()}>{busy === "lookup" ? "Haetaan…" : "Hae kaupparekisteristä"}</button></div>
              </div>
              <div className="form-row">
                {COMPANY_FIELDS.map(([key, label]) => (
                  <Field key={key} label={label}><input value={(company[key] as string | null) ?? ""} onChange={(e) => setCompany({ [key]: e.target.value || null } as Partial<Company>)} /></Field>
                ))}
                <Field label="Maksuehto, päivää"><input type="number" min={0} max={90} value={company.paymentTermDays ?? 14} onChange={(e) => setCompany({ paymentTermDays: Number(e.target.value) })} /></Field>
              </div>
            </fieldset>
            <fieldset className="form-section settings-form">
              <legend>Toimiala</legend>
              <div className="form-row">
                <Field label="Asiakkaan toimiala"><select value={setup.industry ?? ""} onChange={(e) => setSetup({ ...setup, industry: e.target.value || null })}>
                  {INDUSTRIES.map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></Field>
              </div>
              <label className="check"><input type="checkbox" checked={setup.starterSet} disabled={!setup.industry} onChange={(e) => setSetup({ ...setup, starterSet: e.target.checked })} />
                Lisää toimialan aloituspaketti: tyypilliset työlajit ja tarvikkeet hintoineen (voi muuttaa myöhemmin)</label>
            </fieldset>
            <RowsEditor title="Työlajit ja hinnat" columns={WORK} rows={setup.workTypes} onChange={(rows) => setList("workTypes", rows)} />
            <RowsEditor title="Tarvikkeet" columns={MATERIALS} rows={setup.materials} onChange={(rows) => setList("materials", rows)} />
            <RowsEditor title="Asiakkaat" columns={CUSTOMERS} rows={setup.customers} onChange={(rows) => setList("customers", rows)} />
            <RowsEditor title="Käyttäjät (saavat kutsun)" columns={USERS} rows={setup.users} onChange={(rows) => setList("users", rows)} />
            <div className="modal-actions">
              <button className="ghost-button" type="button" onClick={() => setStep("paste")}>Takaisin</button>
              <button className="primary-button" type="button" disabled={busy !== ""} onClick={() => void apply()}>{busy === "apply" ? "Viedään…" : "Vie asiakkaan Kenttään"}</button>
            </div>
          </>
        )}

        {step === "done" && result && (
          <>
            <p className="form-success" role="status">Tiedot viety asiakkaan Kenttään.</p>
            <div className="kv"><span>Työlajit</span><b>{result.workTypesAdded} uutta, {result.workTypesUpdated} päivitetty</b></div>
            <div className="kv"><span>Tarvikkeet</span><b>{result.materialsAdded} uutta, {result.materialsUpdated} päivitetty</b></div>
            <div className="kv"><span>Asiakkaat</span><b>{result.customersAdded} uutta{result.customersSkipped ? `, ${result.customersSkipped} oli jo` : ""}</b></div>
            {result.warnings.length > 0 && <ul className="problem-list">{result.warnings.map((w) => <li key={w}>{w}</li>)}</ul>}
            {result.invites.length > 0 && (
              <>
                <h3>Kutsulinkit (näytetään vain nyt)</h3>
                <p className="hint">Lähetä linkki henkilölle; hän valitsee sillä salasanan. Linkki on voimassa 7 päivää.</p>
                {result.invites.map((i) => (
                  <div className="invite-row" key={i.email}>
                    <span><b>{i.name}</b> {i.email}</span>
                    <input className="invite-link" readOnly value={i.link} aria-label={`Kutsulinkki: ${i.email}`} onFocus={(e) => e.currentTarget.select()} />
                    <button className="ghost-button" type="button" onClick={() => void navigator.clipboard?.writeText(i.link)}>Kopioi</button>
                  </div>
                ))}
              </>
            )}
            <div className="modal-actions">
              <button className="ghost-button" type="button" onClick={() => setStep("review")}>Muokkaa ja vie uudelleen</button>
              {url && <a className="primary-button" href={url} target="_blank" rel="noreferrer"><ExternalLink size={16} aria-hidden="true" /> Avaa asiakkaan Kenttä</a>}
            </div>
          </>
        )}
      </div>
    </div>
  );
}

function RowsEditor({ title, columns, rows, onChange }: { title: string; columns: Column[]; rows: Row[]; onChange: (rows: Row[]) => void }) {
  const empty = () => Object.fromEntries(columns.map((c) => [c.key, c.type === "number" ? 0 : c.type === "select" ? c.options?.[0][0] ?? "" : ""])) as Row;
  return (
    <fieldset className="form-section settings-form">
      <legend>{title} ({rows.length})</legend>
      {rows.length > 0 && (
        <div className="table-scroll">
          <table className="setup-table">
            <thead><tr>{columns.map((c) => <th key={c.key}>{c.label}</th>)}<th><span className="sr-only">Poista</span></th></tr></thead>
            <tbody>
              {rows.map((row, i) => (
                <tr key={i}>
                  {columns.map((c) => (
                    <td key={c.key}>
                      {c.type === "select"
                        ? <select aria-label={`${c.label} ${i + 1}`} value={String(row[c.key] ?? "")} onChange={(e) => onChange(rows.map((r, j) => (j === i ? { ...r, [c.key]: e.target.value } : r)))}>
                            {c.options?.map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select>
                        : <input aria-label={`${c.label} ${i + 1}`} inputMode={c.type === "number" ? "decimal" : undefined} value={row[c.key] ?? ""}
                            onChange={(e) => onChange(rows.map((r, j) => (j === i ? { ...r, [c.key]: c.type === "number" ? (e.target.value === "" ? null : Number(e.target.value.replace(",", "."))) : e.target.value } : r)))} />}
                    </td>
                  ))}
                  <td><button className="icon-button" type="button" aria-label={`Poista rivi ${i + 1}`} onClick={() => onChange(rows.filter((_, j) => j !== i))}><Trash2 size={15} /></button></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <button className="ghost-button" type="button" onClick={() => onChange([...rows, empty()])}><Plus size={16} aria-hidden="true" /> Lisää rivi</button>
    </fieldset>
  );
}
