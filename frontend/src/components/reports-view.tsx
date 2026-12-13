"use client";

import { formatEuro, money, todayIso } from "@/lib/money";
import type { Invoice, JobReport } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { StateMessage, StatusBadge } from "./ui";
import { SurveySummary } from "./survey-card";

/** Company figures: invoicing status and every job's costs against budget and invoicing. Admins only. */
export function ReportsView({ onOpenJob }: { onOpenJob: (projectId: number) => void }) {
  const invoices = useData<Invoice[]>("/invoices");
  const jobs = useData<JobReport[]>("/reports/jobs");

  const all = invoices.data ?? [];
  const sum = (items: Invoice[]) => money(items.reduce((total, invoice) => total + invoice.total, 0));
  const overdue = all.filter((invoice) => invoice.status === "OVERDUE");
  const open = all.filter((invoice) => invoice.status === "SENT" || invoice.status === "OVERDUE");
  const year = todayIso().slice(0, 4);
  const paidThisYear = all.filter((invoice) => invoice.status === "PAID" && invoice.issueDate.startsWith(year));

  const rows = jobs.data ?? [];
  const totals = rows.reduce((acc, job) => ({
    budget: acc.budget + job.budgetTotal,
    actual: acc.actual + job.actualTotal,
    invoiced: acc.invoiced + job.invoicedNet,
    margin: acc.margin + job.marginToDate,
  }), { budget: 0, actual: 0, invoiced: 0, margin: 0 });

  return (
    <div className="page-content module-page">
      <div className="module-heading">
        <div>
          <p className="eyebrow">Talous</p>
          <h1>Raportit</h1>
          <p className="subheading">Laskutuksen tila ja töiden kannattavuus. Työt ja kate ilman arvonlisäveroa, laskut verollisina.</p>
        </div>
      </div>
      <StateMessage loading={invoices.loading && !invoices.data} error={invoices.error} onRetry={() => void invoices.reload()} />
      <div className="jobber-summary">
        <div className="summary-card"><span>Avoimet laskut</span><strong>{formatEuro(sum(open))}</strong><small>{open.length} kpl, sis. ALV</small></div>
        <div className="summary-card"><span>Erääntyneet</span><strong className={overdue.length ? "over" : undefined}>{formatEuro(sum(overdue))}</strong><small>{overdue.length} kpl</small></div>
        <div className="summary-card"><span>Maksettu {year}</span><strong>{formatEuro(sum(paidThisYear))}</strong><small>{paidThisYear.length} kpl, sis. ALV</small></div>
        <div className="summary-card"><span>Kate tähän asti</span><strong className={totals.margin < 0 ? "over" : undefined}>{formatEuro(totals.margin)}</strong><small>Laskutettu miinus kustannukset</small></div>
      </div>

      <SurveySummary onOpenJob={onOpenJob} />
      <section className="panel">
        <div className="panel-heading"><div><p className="section-kicker">Kannattavuus</p><h2>Työt</h2></div></div>
        <StateMessage loading={jobs.loading && !jobs.data} error={jobs.error} empty={!!jobs.data && rows.length === 0} onRetry={() => void jobs.reload()} />
        {rows.length > 0 && (
          <div className="table-wrap">
            <table className="cost-table report-table">
              <thead><tr><th>Työ</th><th>Tila</th><th>Tunnit</th><th>Budjetti</th><th>Toteutunut</th><th>Laskutettu</th><th>Kate</th></tr></thead>
              <tbody>
                {rows.map((job) => (
                  <tr key={job.projectId} className="report-row" onClick={() => onOpenJob(job.projectId)} title="Avaa työ">
                    <td><b>{job.code} {job.name}</b><span>{job.clientName}</span></td>
                    <td><StatusBadge status={job.status} /></td>
                    <td>{job.hours.toLocaleString("fi-FI")} h</td>
                    <td>{job.budgetTotal > 0 ? formatEuro(job.budgetTotal) : "–"}{job.usedPercent != null && <span className={job.usedPercent > 100 ? "over" : undefined}>{job.usedPercent} % käytetty</span>}</td>
                    <td>{formatEuro(job.actualTotal)}</td>
                    <td>{formatEuro(job.invoicedNet)}</td>
                    <td className={job.marginToDate < 0 ? "over" : undefined}>{formatEuro(job.marginToDate)}</td>
                  </tr>
                ))}
              </tbody>
              <tfoot>
                <tr><td><b>Yhteensä</b></td><td /><td /><td>{formatEuro(totals.budget)}</td><td>{formatEuro(totals.actual)}</td><td>{formatEuro(totals.invoiced)}</td><td className={totals.margin < 0 ? "over" : undefined}>{formatEuro(totals.margin)}</td></tr>
              </tfoot>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
