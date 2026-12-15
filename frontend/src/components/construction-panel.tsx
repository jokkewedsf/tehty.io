"use client";

import { useEffect, useState } from "react";
import { Download, Plus, Trash2 } from "lucide-react";
import { fileBlobUrl, request } from "@/lib/api";
import { fiDate, fiNumber } from "@/lib/format";
import { formatEuro } from "@/lib/money";
import type { Project } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { Field, StateMessage } from "./ui";

type Contract = { name: string; businessId: string | null; contractValue: number | null; start: string | null; end: string | null; invoicedByMonth: Record<string, number> };
type Worker = { name: string; taxNumber: string | null; employerName: string | null; employerBusinessId: string | null; start: string | null; end: string | null };
type Site = { siteKey: string | null; address: string | null; builderName: string | null; builderBusinessId: string | null; mainContractor: boolean;
  mainContractorName: string | null; mainContractorBusinessId: string | null; totalValue: number | null; start: string | null; end: string | null;
  contracts: Contract[]; workers: Worker[] };
type Report = { month: string; dueDate: string; required: boolean; problems: string[];
  workers: { name: string; taxNumber: string | null; employerName: string | null; start: string | null; end: string | null; hoursThisMonth: number | null; ownStaff: boolean }[];
  contracts: { name: string; businessId: string | null; contractValue: number | null; invoicedThisMonth: number | null }[] };

const previousMonth = () => { const d = new Date(); d.setDate(1); d.setMonth(d.getMonth() - 1); return d.toISOString().slice(0, 7); };
const num = (v: string) => (v.trim() === "" ? null : Number(v.replace(",", ".")));
const txt = (v: string) => (v.trim() === "" ? null : v.trim());

/** Job page > Rakentamisilmoitus: the shared site's details and the month's report for the Tax Administration. */
export function ConstructionPanel({ project }: { project: Project }) {
  const loaded = useData<Site>(`/projects/${project.id}/construction-site`);
  const [site, setSite] = useState<Site | null>(null);
  const [month, setMonth] = useState(previousMonth);
  const [report, setReport] = useState<Report | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  useEffect(() => { if (loaded.data) setSite(loaded.data); }, [loaded.data]);
  const set = (patch: Partial<Site>) => setSite((s) => (s ? { ...s, ...patch } : s));

  async function save() {
    if (!site) return;
    setBusy(true); setError(""); setNotice("");
    try {
      setSite(await request<Site>("PUT", `/projects/${project.id}/construction-site`, site));
      setNotice("Työmaan tiedot tallennettu.");
      setReport(await request<Report>("GET", `/projects/${project.id}/construction-report?month=${month}`));
    } catch (e) {
      setError(e instanceof Error ? e.message : "Tallennus epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  async function preview() {
    setBusy(true); setError("");
    try {
      setReport(await request<Report>("GET", `/projects/${project.id}/construction-report?month=${month}`));
    } catch (e) {
      setError(e instanceof Error ? e.message : "Ilmoitusta ei voitu koota");
    } finally {
      setBusy(false);
    }
  }

  async function csv() {
    const url = await fileBlobUrl(`/projects/${project.id}/construction-report.csv?month=${month}`);
    const a = document.createElement("a");
    a.href = url; a.download = `rakentamisilmoitus-${month}.csv`;
    document.body.appendChild(a); a.click(); a.remove();
  }

  if (!site) return <StateMessage loading={loaded.loading} error={loaded.error} onRetry={() => void loaded.reload()} />;
  return (
    <div className="construction">
      <p className="hint">Yhteisellä rakennustyömaalla pääurakoitsija ilmoittaa Verohallinnolle kuukausittain aliurakat ja työmaalla työskennelleet. Omat työntekijät tulevat
        työlle kirjatuista tunneista; lisää muiden yritysten työntekijät ja aliurakat alle. Kenttä kokoaa ilmoituksen ja tarkistaa puuttuvat tiedot.</p>

      <fieldset className="form-section settings-form">
        <legend>Työmaa</legend>
        <div className="form-row">
          <Field label="Työmaan tunniste"><input value={site.siteKey ?? ""} onChange={(e) => set({ siteKey: txt(e.target.value) })} maxLength={60} /></Field>
          <Field label="Työmaan osoite"><input value={site.address ?? ""} onChange={(e) => set({ address: txt(e.target.value) })} /></Field>
        </div>
        <div className="form-row">
          <Field label="Rakennuttaja"><input value={site.builderName ?? ""} onChange={(e) => set({ builderName: txt(e.target.value) })} /></Field>
          <Field label="Rakennuttajan Y-tunnus"><input value={site.builderBusinessId ?? ""} onChange={(e) => set({ builderBusinessId: txt(e.target.value) })} placeholder="1234567-8" /></Field>
          <Field label="Hankkeen arvo € (alv 0)"><input inputMode="decimal" value={site.totalValue ?? ""} onChange={(e) => set({ totalValue: num(e.target.value) })} /></Field>
        </div>
        <label className="check"><input type="checkbox" checked={site.mainContractor} onChange={(e) => set({ mainContractor: e.target.checked })} /> Olemme tämän työmaan pääurakoitsija</label>
        {!site.mainContractor && (
          <div className="form-row">
            <Field label="Pääurakoitsija"><input value={site.mainContractorName ?? ""} onChange={(e) => set({ mainContractorName: txt(e.target.value) })} /></Field>
            <Field label="Pääurakoitsijan Y-tunnus"><input value={site.mainContractorBusinessId ?? ""} onChange={(e) => set({ mainContractorBusinessId: txt(e.target.value) })} /></Field>
          </div>
        )}
      </fieldset>

      <fieldset className="form-section settings-form">
        <legend>Aliurakat</legend>
        {site.contracts.map((c, i) => {
          const upd = (patch: Partial<Contract>) => set({ contracts: site.contracts.map((x, j) => (j === i ? { ...x, ...patch } : x)) });
          return (
            <div className="construction-row" key={i}>
              <Field label="Aliurakoitsija"><input value={c.name} onChange={(e) => upd({ name: e.target.value })} /></Field>
              <Field label="Y-tunnus"><input value={c.businessId ?? ""} onChange={(e) => upd({ businessId: txt(e.target.value) })} /></Field>
              <Field label="Urakan arvo €"><input inputMode="decimal" value={c.contractValue ?? ""} onChange={(e) => upd({ contractValue: num(e.target.value) })} /></Field>
              <Field label={`Laskutettu ${month}`}><input inputMode="decimal" value={c.invoicedByMonth?.[month] ?? ""}
                onChange={(e) => { const v = num(e.target.value); const next = { ...(c.invoicedByMonth ?? {}) }; if (v == null) delete next[month]; else next[month] = v; upd({ invoicedByMonth: next }); }} /></Field>
              <button className="icon-button" type="button" aria-label={`Poista ${c.name || "aliurakka"}`} onClick={() => set({ contracts: site.contracts.filter((_, j) => j !== i) })}><Trash2 size={16} /></button>
            </div>
          );
        })}
        <button className="ghost-button" type="button" onClick={() => set({ contracts: [...site.contracts, { name: "", businessId: null, contractValue: null, start: null, end: null, invoicedByMonth: {} }] })}><Plus size={16} aria-hidden="true" /> Lisää aliurakka</button>
      </fieldset>

      <fieldset className="form-section settings-form">
        <legend>Muiden yritysten työntekijät</legend>
        {site.workers.map((w, i) => {
          const upd = (patch: Partial<Worker>) => set({ workers: site.workers.map((x, j) => (j === i ? { ...x, ...patch } : x)) });
          return (
            <div className="construction-row" key={i}>
              <Field label="Nimi"><input value={w.name} onChange={(e) => upd({ name: e.target.value })} /></Field>
              <Field label="Veronumero"><input inputMode="numeric" value={w.taxNumber ?? ""} onChange={(e) => upd({ taxNumber: txt(e.target.value) })} /></Field>
              <Field label="Työnantaja"><input value={w.employerName ?? ""} onChange={(e) => upd({ employerName: txt(e.target.value) })} /></Field>
              <Field label="Työnantajan Y-tunnus"><input value={w.employerBusinessId ?? ""} onChange={(e) => upd({ employerBusinessId: txt(e.target.value) })} /></Field>
              <Field label="Alkoi"><input type="date" value={w.start ?? ""} onChange={(e) => upd({ start: txt(e.target.value) })} /></Field>
              <Field label="Päättyi"><input type="date" value={w.end ?? ""} onChange={(e) => upd({ end: txt(e.target.value) })} /></Field>
              <button className="icon-button" type="button" aria-label={`Poista ${w.name || "työntekijä"}`} onClick={() => set({ workers: site.workers.filter((_, j) => j !== i) })}><Trash2 size={16} /></button>
            </div>
          );
        })}
        <button className="ghost-button" type="button" onClick={() => set({ workers: [...site.workers, { name: "", taxNumber: null, employerName: null, employerBusinessId: null, start: null, end: null }] })}><Plus size={16} aria-hidden="true" /> Lisää työntekijä</button>
      </fieldset>

      <div className="construction-actions">
        <Field label="Ilmoituskuukausi"><input type="month" value={month} onChange={(e) => { setMonth(e.target.value); setReport(null); }} /></Field>
        <button className="primary-button" type="button" disabled={busy} onClick={() => void save()}>Tallenna ja tarkista</button>
        <button className="ghost-button" type="button" disabled={busy} onClick={() => void preview()}>Näytä ilmoitus</button>
      </div>
      {error && <p className="form-error" role="alert">{error}</p>}
      {notice && <p className="hint" role="status">{notice}</p>}

      {report && (
        <section className="construction-report" aria-label={`Ilmoitus ${report.month}`}>
          <h3>Ilmoitus {report.month} · eräpäivä {fiDate(report.dueDate)}</h3>
          {report.problems.length > 0 ? (
            <ul className="problem-list">{report.problems.map((p) => <li key={p}>{p}</li>)}</ul>
          ) : <p className="form-success">Tiedot ovat valmiit ilmoitettavaksi.</p>}
          <div className="table-scroll">
            <table>
              <thead><tr><th>Työntekijä</th><th>Veronumero</th><th>Työnantaja</th><th>Alkoi</th><th>Päättyi</th><th>Tunnit</th></tr></thead>
              <tbody>{report.workers.map((w, i) => (
                <tr key={i}><td>{w.name}{w.ownStaff && <span>oma</span>}</td><td>{w.taxNumber ?? "–"}</td><td>{w.employerName ?? "–"}</td>
                  <td>{fiDate(w.start)}</td><td>{fiDate(w.end)}</td><td>{w.hoursThisMonth != null ? `${fiNumber(w.hoursThisMonth)} h` : "–"}</td></tr>
              ))}</tbody>
            </table>
          </div>
          {report.contracts.length > 0 && (
            <div className="table-scroll">
              <table>
                <thead><tr><th>Aliurakoitsija</th><th>Y-tunnus</th><th>Urakan arvo</th><th>Laskutettu kuussa</th></tr></thead>
                <tbody>{report.contracts.map((c, i) => (
                  <tr key={i}><td>{c.name}</td><td>{c.businessId ?? "–"}</td><td>{c.contractValue != null ? formatEuro(c.contractValue) : "–"}</td>
                    <td>{c.invoicedThisMonth != null ? formatEuro(c.invoicedThisMonth) : "–"}</td></tr>
                ))}</tbody>
              </table>
            </div>
          )}
          <div className="modal-actions"><button className="ghost-button" type="button" onClick={() => void csv()}><Download size={16} aria-hidden="true" /> Lataa CSV</button></div>
          <p className="hint">Kenttä ei lähetä ilmoitusta. Ilmoita tiedot Verohallinnolle sen omassa palvelussa; suora lähetys tulee, kun Verohallinnon rajapinnan käyttöönotto on tehty.</p>
        </section>
      )}
    </div>
  );
}
