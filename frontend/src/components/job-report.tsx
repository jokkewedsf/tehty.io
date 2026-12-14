"use client";

import { FormEvent, useState } from "react";
import { FileDown } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import { sellerFromCompany } from "@/lib/payments";
import { downloadJobReportPdf, type JobReportSheet } from "@/lib/pdf";
import type { Company, Project, WorkType } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { Field } from "./ui";

type Report = {
  jobCode: string; jobName: string; clientName: string | null; siteAddress: string | null; from: string | null; to: string | null; roundingMinutes: number;
  hours: { date: string; weekday: string; jobCode: string; person: string | null; workType: string | null; start: string | null; end: string | null; hours: number;
    description: string | null; salePrice: number | null; saleAmount: number | null; costAmount: number | null }[];
  materials: { date: string | null; jobCode: string; name: string; sku: string | null; quantity: number; unitCost: number | null; unitPrice: number | null; saleAmount: number | null; costAmount: number | null }[];
  expenses: { date: string; person: string | null; kind: string; quantity: number; detail: string | null; amount: number }[];
  purchases: { date: string; jobCode: string; supplier: string; invoiceNumber: string; description: string | null; amount: number | null }[];
  signoffs: { kind: string; description: string | null; signerName: string; date: string }[];
  totals: { hours: number; hoursSale: number | null; hoursCost: number | null; materialsSale: number | null; materialsCost: number | null; expenses: number; purchases: number | null };
};

const fi = (iso: string | null) => (iso ? `${Number(iso.slice(8, 10))}.${Number(iso.slice(5, 7))}.${iso.slice(0, 4)}` : "");
const num = (v: number) => v.toLocaleString("fi-FI", { maximumFractionDigits: 2 });

/** Projektiraportti: choose what goes in, preview the totals, download a PDF (for the customer or for the office). */
export function JobReportPanel({ project }: { project: Project }) {
  const workTypes = useData<WorkType[]>("/worktypes");
  const people = useData<{ userId: number; name: string }[]>("/workforce/pay");
  const company = useData<Company>("/company");
  const [report, setReport] = useState<Report | null>(null);
  const [options, setOptions] = useState<FormData | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function load(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const q = new URLSearchParams();
    for (const key of ["from", "to", "userId", "rounding"]) { const v = String(data.get(key) ?? ""); if (v) q.set(key, v); }
    data.getAll("workTypeIds").forEach((v) => q.append("workTypeIds", String(v)));
    q.set("include", ["hours", "materials", "expenses", "purchases"].filter((k) => data.get(k)).join(",") || "hours");
    for (const key of ["subJobs", "costPrices", "salePrices"]) q.set(key, data.get(key) ? "true" : "false");
    setBusy(true);
    setError("");
    try {
      setReport(await request<Report>("GET", `/projects/${project.id}/report?${q}`));
      setOptions(data);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Raporttia ei voitu tehdä");
    } finally {
      setBusy(false);
    }
  }

  function pdf() {
    if (!report || !options || !company.data) return;
    const flag = (k: string) => Boolean(options.get(k));
    const sale = flag("salePrices");
    const cost = flag("costPrices");
    const sections: JobReportSheet["sections"] = [];
    if (report.hours.length) {
      const cols: JobReportSheet["sections"][number]["columns"] = [{ label: "Päivä", width: 22 }];
      if (flag("showWeekday")) cols.push({ label: "Vk", width: 8 });
      if (flag("showNames")) cols.push({ label: "Henkilö", width: 30 });
      cols.push({ label: "Työlaji", width: 26 });
      if (flag("showTimes")) cols.push({ label: "Aika", width: 20 });
      cols.push({ label: "Kuvaus", width: 999 }, { label: "h", width: 12, align: "right" });
      if (sale) cols.push({ label: "Myynti", width: 22, align: "right" });
      if (cost) cols.push({ label: "Kustannus", width: 22, align: "right" });
      const fixed = cols.filter((c) => c.width !== 999).reduce((s, c) => s + c.width, 0);
      cols.forEach((c) => { if (c.width === 999) c.width = Math.max(24, 178 - fixed); });
      const row = (r: Report["hours"][number]) => {
        const out = [fi(r.date)];
        if (flag("showWeekday")) out.push(r.weekday);
        if (flag("showNames")) out.push(r.person ?? "");
        out.push(r.workType ?? "");
        if (flag("showTimes")) out.push(r.start && r.end ? `${r.start}–${r.end}` : "");
        out.push([r.jobCode !== report.jobCode ? r.jobCode : "", r.description ?? ""].filter(Boolean).join(" · "), num(r.hours));
        if (sale) out.push(r.saleAmount != null ? formatEuro(r.saleAmount) : "");
        if (cost) out.push(r.costAmount != null ? formatEuro(r.costAmount) : "");
        return out;
      };
      const total = cols.map(() => "");
      total[0] = "Yhteensä";
      total[cols.findIndex((c) => c.label === "h")] = num(report.totals.hours);
      if (sale) total[cols.findIndex((c) => c.label === "Myynti")] = formatEuro(report.totals.hoursSale ?? 0);
      if (cost) total[cols.findIndex((c) => c.label === "Kustannus")] = formatEuro(report.totals.hoursCost ?? 0);
      sections.push({ heading: `Tunnit${report.roundingMinutes ? ` (pyöristys ${report.roundingMinutes} min)` : ""}`, columns: cols, rows: report.hours.map(row), total });
    }
    if (report.materials.length) {
      const cols: JobReportSheet["sections"][number]["columns"] = [{ label: "Päivä", width: 22 }, { label: "Materiaali", width: 0 }, { label: "Määrä", width: 16, align: "right" }];
      if (sale) cols.push({ label: "À-hinta", width: 22, align: "right" }, { label: "Myynti", width: 24, align: "right" });
      if (cost) cols.push({ label: "Kustannus", width: 24, align: "right" });
      cols[1].width = 178 - cols.reduce((s, c) => s + c.width, 0);
      const total = cols.map(() => "");
      total[0] = "Yhteensä";
      if (sale) total[cols.findIndex((c) => c.label === "Myynti")] = formatEuro(report.totals.materialsSale ?? 0);
      if (cost) total[cols.findIndex((c) => c.label === "Kustannus")] = formatEuro(report.totals.materialsCost ?? 0);
      sections.push({ heading: "Materiaalit", columns: cols, total: sale || cost ? total : undefined, rows: report.materials.map((m) => {
        const out = [fi(m.date), [m.sku, m.name].filter(Boolean).join(" · "), num(m.quantity)];
        if (sale) out.push(m.unitPrice != null ? formatEuro(m.unitPrice) : "", m.saleAmount != null ? formatEuro(m.saleAmount) : "");
        if (cost) out.push(m.costAmount != null ? formatEuro(m.costAmount) : "");
        return out;
      }) });
    }
    if (report.expenses.length) {
      sections.push({ heading: "Kilometrit ja kuitit", columns: [{ label: "Päivä", width: 22 }, { label: "Henkilö", width: 34 }, { label: "Laji", width: 32 },
        { label: "Määrä", width: 16, align: "right" }, { label: "Lisätieto", width: 50 }, { label: "Summa", width: 24, align: "right" }],
      rows: report.expenses.map((x) => [fi(x.date), x.person ?? "", x.kind, num(x.quantity), x.detail ?? "", formatEuro(x.amount)]),
      total: ["Yhteensä", "", "", "", "", formatEuro(report.totals.expenses)] });
    }
    if (report.purchases.length) {
      sections.push({ heading: "Ostolaskurivit", columns: [{ label: "Päivä", width: 22 }, { label: "Toimittaja", width: 46 }, { label: "Lasku", width: 26 },
        { label: "Kuvaus", width: 60 }, { label: "Summa", width: 24, align: "right" }],
      rows: report.purchases.map((p) => [fi(p.date), p.supplier, p.invoiceNumber, p.description ?? "", p.amount != null ? formatEuro(p.amount) : ""]),
      total: cost ? ["Yhteensä", "", "", "", formatEuro(report.totals.purchases ?? 0)] : undefined });
    }
    const signoffs = flag("showSignoffs") ? report.signoffs.map((s) => `${fi(s.date)} ${s.signerName}${s.description ? `: ${s.description}` : ""}`) : [];
    const period = report.from || report.to ? `Aikaväli ${fi(report.from)}–${fi(report.to)}` : "Koko työ";
    void downloadJobReportPdf({ seller: sellerFromCompany(company.data), showCompany: flag("showCompany"), title: report.jobCode,
      subtitle: `${report.jobName}${report.clientName ? ` · ${report.clientName}` : ""}${report.siteAddress ? ` · ${report.siteAddress}` : ""}`,
      period, sections, signoffs }, `raportti-${report.jobCode}.pdf`).catch((failure) => setError(failure instanceof Error ? failure.message : "PDF:n teko epäonnistui"));
  }

  const check = (name: string, label: string, on = false) => <label className="check"><input type="checkbox" name={name} defaultChecked={on} /> {label}</label>;
  return (
    <section className="panel hub-card" aria-labelledby={`report-${project.id}`}>
      <div className="hub-card-head"><h2 id={`report-${project.id}`}>Projektiraportti</h2></div>
      <form onSubmit={(e) => void load(e)} className="report-form">
        <div className="form-row">
          <Field label="Aloitus"><input type="date" name="from" /></Field>
          <Field label="Lopetus"><input type="date" name="to" /></Field>
        </div>
        <div className="form-row">
          <Field label="Työntekijä">
            <select name="userId" defaultValue=""><option value="">Kaikki</option>{(people.data ?? []).map((p) => <option key={p.userId} value={p.userId}>{p.name}</option>)}</select>
          </Field>
          <Field label="Työajan pyöristys">
            <select name="rounding" defaultValue="0"><option value="0">Ei pyöristystä</option><option value="15">Lähimpään 15 min</option><option value="30">Lähimpään 30 min</option><option value="60">Lähimpään tuntiin</option></select>
          </Field>
        </div>
        <fieldset className="event-checks">
          <legend>Työlajit (tyhjä = kaikki)</legend>
          {(workTypes.data ?? []).map((w) => <label key={w.id}><input type="checkbox" name="workTypeIds" value={w.id} /> {w.name}</label>)}
        </fieldset>
        <fieldset className="event-checks">
          <legend>Raportille</legend>
          {check("hours", "Tunnit", true)}{check("materials", "Materiaalit", true)}{check("expenses", "Kilometrit ja kuitit")}{check("purchases", "Ostolaskurivit")}
          {!project.parentId && check("subJobs", "Sisällytä alatyöt")}
        </fieldset>
        <fieldset className="event-checks">
          <legend>Näytä</legend>
          {check("salePrices", "Myyntihinnat")}{check("costPrices", "Ostohinnat ja kustannukset")}{check("showTimes", "Aloitus- ja lopetusajat")}
          {check("showNames", "Työntekijän nimi", true)}{check("showWeekday", "Viikonpäivät")}{check("showSignoffs", "Tilaajan kuittaukset")}{check("showCompany", "Yrityksen tiedot")}
        </fieldset>
        <div className="hub-actions"><button type="submit" className="ghost-button" disabled={busy}>Näytä yhteenveto</button></div>
      </form>
      {report && (
        <>
          <p className="hint" role="status">
            {num(report.totals.hours)} h ({report.hours.length} kirjausta), {report.materials.length} materiaaliriviä, {report.expenses.length} korvausta,
            {" "}{report.purchases.length} ostolaskuriviä, {report.signoffs.length} kuittausta.
          </p>
          <div className="hub-actions"><button type="button" className="primary-button" onClick={pdf} disabled={!company.data}><FileDown size={16} aria-hidden="true" /> Lataa PDF</button></div>
        </>
      )}
      {error && <p className="form-error" role="alert">{error}</p>}
    </section>
  );
}
