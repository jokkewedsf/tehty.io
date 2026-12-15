"use client";

import { fiDate, fiNumber } from "@/lib/format";
import { FormEvent, useState } from "react";
import { Plus } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import type { BudgetLineOption, CostReport, CostReportLine, CostType, ProjectPurchase } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { Editor, Field, StateMessage } from "./ui";
import { PlanNotice } from "./plan-notice";

export const COST_TYPE_LABEL: Record<CostType, string> = {
  LABOUR: "Työ",
  MATERIAL: "Materiaalit",
  SUBCONTRACT: "Aliurakat",
  EQUIPMENT: "Kalusto",
  OTHER: "Muut",
};

/** The project's cost budget by Talo80 code against booked hours and materials. Admins only. */
export function CostPanel({ projectId, version, onChanged }: { projectId: number; version: number; onChanged: () => void }) {
  const report = useData<CostReport>(`/projects/${projectId}/cost-report?v=${version}`);
  const purchases = useData<ProjectPurchase[]>(`/projects/${projectId}/purchases?v=${version}`);
  const [editing, setEditing] = useState<CostReportLine | "new" | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const data = report.data;

  const run = async (action: () => Promise<void>) => {
    setSaving(true);
    setError("");
    try {
      await action();
      await report.reload();
      onChanged();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Tallennus epäonnistui");
    } finally {
      setSaving(false);
    }
  };

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const costType = String(form.get("costType")) as CostType;
    const hours = String(form.get("budgetHours") || "");
    const body = {
      code: String(form.get("code") || ""),
      name: String(form.get("name") || ""),
      costType,
      budgetAmount: Number(form.get("budgetAmount") || 0),
      budgetHours: costType === "LABOUR" && hours ? Number(hours) : null,
    };
    const line = editing;
    void run(async () => {
      if (line === "new") await request("POST", `/projects/${projectId}/budget-lines`, body);
      else if (line) await request("PUT", `/projects/${projectId}/budget-lines/${line.id}`, body);
      setEditing(null);
    });
  };

  const draft = editing && editing !== "new" ? editing : null;
  return (
    <section className="panel cost-panel">
      <div className="panel-heading">
        <div><p className="section-kicker">Talo80</p><h2>Kustannusseuranta</h2><PlanNotice feature="PURCHASES" /></div>
        <button className="ghost-button" type="button" onClick={() => { setError(""); setEditing("new"); }}><Plus size={15} /> Budjettirivi</button>
      </div>
      <StateMessage loading={report.loading && !data} error={report.error} onRetry={() => void report.reload()} />
      {data && (
        <>
          <div className="cost-summary">
            <div><span>Budjetti</span><b>{formatEuro(data.budgetTotal)}</b></div>
            <div><span>Toteutunut</span><b>{formatEuro(data.actualTotal)}</b></div>
            <div><span>Jäljellä</span><b className={data.remainingTotal < 0 ? "over" : undefined}>{formatEuro(data.remainingTotal)}</b></div>
            <div><span>Laskutettu, alv 0</span><b>{formatEuro(data.invoicedNet)}</b></div>
            <div><span>Kate tähän asti</span><b className={data.marginToDate < 0 ? "over" : undefined}>{formatEuro(data.marginToDate)}</b></div>
          </div>
          {data.lines.length === 0 ? (
            <div className="empty-state">Ei budjettia. Lisää työlle Talo80-rivit, niin tunnit ja materiaalit voi kohdistaa niille.</div>
          ) : (
            <div className="table-wrap">
              <table className="cost-table">
                <thead><tr><th>Koodi</th><th>Nimi</th><th>Budjetti</th><th>Toteutunut</th><th>Jäljellä</th><th>Käytetty</th><th /></tr></thead>
                <tbody>
                  {data.lines.map((line) => (
                    <tr key={line.id}>
                      <td><b>{line.code}</b></td>
                      <td>{line.name}<span>{COST_TYPE_LABEL[line.costType]}{line.budgetHours != null ? ` · ${fiNumber(line.actualHours)} / ${fiNumber(line.budgetHours)} h` : ""}</span></td>
                      <td>{formatEuro(line.budget)}</td>
                      <td>{formatEuro(line.actual)}</td>
                      <td className={line.remaining < 0 ? "over" : undefined}>{formatEuro(line.remaining)}</td>
                      <td><UsedBar percent={line.usedPercent} /></td>
                      <td className="row-actions">
                        <button className="ghost-button" type="button" onClick={() => { setError(""); setEditing(line); }}>Muokkaa</button>
                        <button className="ghost-button" type="button" disabled={saving} onClick={() => void run(async () => {
                          await request("DELETE", `/projects/${projectId}/budget-lines/${line.id}`);
                        })}>Poista</button>
                      </td>
                    </tr>
                  ))}
                  {data.unbookedActual > 0 && (
                    <tr className="unbooked">
                      <td>–</td>
                      <td>Kohdistamatta<span>{data.unbookedHours > 0 ? `${fiNumber(data.unbookedHours)} h · ` : ""}valitse rivi tunneille ja materiaaleille alla</span></td>
                      <td>–</td>
                      <td>{formatEuro(data.unbookedActual)}</td>
                      <td>–</td>
                      <td />
                      <td />
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
          )}
          {(purchases.data ?? []).length > 0 && (
            <div className="cost-purchases">
              <h3 className="purchase-subhead">Ostolaskuista kohdistettu</h3>
              {(purchases.data ?? []).map((purchase) => (
                <div className="kv" key={purchase.id}>
                  <span>{fiDate(purchase.invoiceDate)} · {purchase.supplierName} {purchase.invoiceNumber}{purchase.budgetLineCode ? ` · ${purchase.budgetLineCode}` : " · kohdistamatta riville"}{purchase.description ? ` · ${purchase.description}` : ""}</span>
                  <b>{formatEuro(purchase.amount)}</b>
                </div>
              ))}
            </div>
          )}
          <p className="subheading">Työ hinnoitellaan työlajin kustannushinnalla, materiaalit ostohinnalla käyttöhetkellä ja ostolaskut verottomana. Summat ilman arvonlisäveroa.</p>
        </>
      )}
      {error && !editing && <p className="form-error">{error}</p>}
      {editing && (
        <Editor title={draft ? "Muokkaa budjettiriviä" : "Uusi budjettirivi"} kicker="Kustannusseuranta" onClose={() => setEditing(null)} onSubmit={submit} saving={saving} error={error} submitLabel={draft ? "Tallenna" : "Lisää rivi"}>
          <Field label="Talo80-koodi"><input name="code" required maxLength={20} defaultValue={draft?.code ?? ""} placeholder="esim. 1610" /></Field>
          <Field label="Nimi"><input name="name" required defaultValue={draft?.name ?? ""} placeholder="esim. Vedeneristystyö" /></Field>
          <Field label="Kustannuslaji">
            <select name="costType" defaultValue={draft?.costType ?? "LABOUR"}>
              {(Object.keys(COST_TYPE_LABEL) as CostType[]).map((type) => <option key={type} value={type}>{COST_TYPE_LABEL[type]}</option>)}
            </select>
          </Field>
          <Field label="Budjetti €, alv 0"><input name="budgetAmount" type="number" min="0" step="0.01" required defaultValue={draft?.budget ?? 0} /></Field>
          <Field label="Tunnit (vain työ)"><input name="budgetHours" type="number" min="0" step="0.5" defaultValue={draft?.budgetHours ?? ""} /></Field>
        </Editor>
      )}
    </section>
  );
}

function UsedBar({ percent }: { percent: number | null }) {
  if (percent == null) return <span className="muted">–</span>;
  const width = Math.max(0, Math.min(percent, 100));
  return (
    <span className="cost-used" title={`${percent} % budjetista`}>
      <span className="track"><i className={percent > 100 ? "over" : percent >= 85 ? "near" : undefined} style={{ width: `${width}%` }} /></span>
      <em>{percent} %</em>
    </span>
  );
}

/** Choosing a budget line when logging hours or materials. */
export function BudgetLineSelect({ lines, name = "budgetLineId", defaultValue }: { lines: BudgetLineOption[]; name?: string; defaultValue?: number | null }) {
  return (
    <select name={name} defaultValue={defaultValue ?? ""}>
      <option value="">Ei kohdistettu</option>
      {lines.map((line) => <option key={line.id} value={line.id}>{line.code} {line.name}</option>)}
    </select>
  );
}

/** The line a booking form chose, or null for "not booked". */
export function readBudgetLine(form: FormData, name = "budgetLineId"): number | null {
  const value = String(form.get(name) || "");
  return value ? Number(value) : null;
}

/** Admins re-book a logged entry to another line straight from the list. */
export function RebookSelect({ lines, value, onChange, disabled }: { lines: BudgetLineOption[]; value: number | null | undefined; onChange: (lineId: number | null) => void; disabled?: boolean }) {
  return (
    <select className="rebook-select" aria-label="Budjettirivi" value={value ?? ""} disabled={disabled} onChange={(event) => onChange(event.target.value ? Number(event.target.value) : null)}>
      <option value="">Ei kohdistettu</option>
      {lines.map((line) => <option key={line.id} value={line.id}>{line.code} {line.name}</option>)}
    </select>
  );
}
