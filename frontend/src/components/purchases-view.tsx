"use client";

import { fiDate } from "@/lib/format";
import { FormEvent, useState } from "react";
import { Plus } from "lucide-react";
import { API_BASE, currentSession, request } from "@/lib/api";
import { formatEuro, money } from "@/lib/money";
import type { BudgetLineOption, Project, PurchaseInvoice } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { Editor, Field, StateMessage } from "./ui";
import { AiButton, useAi } from "./ai";
import { SupplierInvoiceDialog } from "./ai-features";
import { PlanNotice } from "./plan-notice";

/** VAT choices for a purchase invoice. "custom" lets the amount be typed, e.g. for mixed rates. */
const VAT_CHOICES = [
  { id: "25.5", label: "25,5 %", rate: 0.255 },
  { id: "13.5", label: "13,5 %", rate: 0.135 },
  { id: "10", label: "10 %", rate: 0.1 },
  { id: "0", label: "0 %", rate: 0 },
  { id: "reverse", label: "Käännetty verovelvollisuus (rakentaminen)", rate: 0 },
  { id: "custom", label: "Muu, syötä ALV", rate: null },
] as const;

type VatChoice = (typeof VAT_CHOICES)[number]["id"];

const STATUS_LABEL: Record<PurchaseInvoice["status"], string> = {
  OPEN: "Kohdistamatta",
  PARTIAL: "Osittain kohdistettu",
  ALLOCATED: "Kohdistettu",
};

/** Supplier invoices and their split over jobs and budget lines. Admins only. */
export function PurchasesView({ search }: { search: string }) {
  const invoices = useData<PurchaseInvoice[]>("/purchase-invoices");
  const projects = useData<Project[]>("/projects");
  const [filter, setFilter] = useState<"OPEN" | "PAY" | "ALL">("OPEN");
  const [payDate, setPayDate] = useState(new Date().toISOString().slice(0, 10));
  const [payNotice, setPayNotice] = useState("");
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [editing, setEditing] = useState<PurchaseInvoice | "new" | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const ai = useAi();
  const [reading, setReading] = useState(false);
  const [aiPrefill, setAiPrefill] = useState<{ invoice: Partial<PurchaseInvoice>; orderId: number | null; projectId: number | null } | null>(null);

  const all = invoices.data ?? [];
  const toPay = all.filter((invoice) => invoice.paymentStatus === "APPROVED");
  const toPayTotal = money(toPay.reduce((sum, invoice) => sum + invoice.total, 0));
  const rows = all.filter((invoice) => (filter === "ALL" || (filter === "PAY" ? invoice.paymentStatus === "APPROVED" : invoice.status !== "ALLOCATED"))
    && `${invoice.supplierName} ${invoice.invoiceNumber} ${invoice.description ?? ""}`.toLowerCase().includes(search.toLowerCase()));
  const selected = all.find((invoice) => invoice.id === selectedId) ?? rows[0] ?? null;
  const openTotal = money(all.reduce((sum, invoice) => sum + invoice.unallocatedAmount, 0));

  const run = async (action: () => Promise<void>) => {
    setSaving(true);
    setError("");
    try {
      await action();
      await invoices.reload();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Tallennus epäonnistui");
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="page-content invoice-page">
      <div className="module-heading">
        <div>
          <p className="eyebrow">Ostot</p>
          <h1>Ostolaskut</h1>
          <p className="subheading">Kirjaa toimittajien laskut ja kohdista niiden veroton summa töille. Kohdistetut summat näkyvät töiden kustannusseurannassa.</p>
        </div>
        <div className="hub-actions">
          {ai.can("SUPPLIER_INVOICE") && <AiButton label="Lue lasku PDF:stä" onClick={() => setReading(true)} />}
          <button className="primary-button" type="button" onClick={() => { setError(""); setAiPrefill(null); setEditing("new"); }}><Plus size={16} /> Uusi ostolasku</button>
        </div>
      </div>
      {reading && <SupplierInvoiceDialog onClose={() => setReading(false)} onUse={(draft, links) => {
        setAiPrefill({
          invoice: { supplierName: draft.supplierName, supplierBusinessId: draft.supplierBusinessId, invoiceNumber: draft.invoiceNumber,
            invoiceDate: draft.invoiceDate || undefined, dueDate: draft.dueDate || null, netAmount: draft.netAmount, vatAmount: draft.vatAmount,
            reverseCharge: draft.reverseCharge, description: draft.lines.slice(0, 3).map((line) => line.description).join(", ").slice(0, 250) },
          orderId: links.purchaseOrderId ?? null, projectId: links.projectId ?? null,
        });
        setError("");
        setEditing("new");
      }} />}
      <StateMessage loading={invoices.loading && !invoices.data} error={invoices.error} onRetry={() => void invoices.reload()} />
      <div className="invoice-filters">
        <button className={filter === "OPEN" ? "active" : ""} type="button" onClick={() => setFilter("OPEN")}>Kohdistamatta {openTotal > 0 ? `· ${formatEuro(openTotal)}` : ""}</button>
        <button className={filter === "PAY" ? "active" : ""} type="button" onClick={() => setFilter("PAY")}>Maksuun {toPay.length > 0 ? `· ${toPay.length}` : ""}</button>
        <button className={filter === "ALL" ? "active" : ""} type="button" onClick={() => setFilter("ALL")}>Kaikki</button>
      </div>
      {filter === "PAY" && (
        <div className="panel pay-bar">
          <div><b>{toPay.length} laskua maksuun · {formatEuro(toPayTotal)}</b>
            <span className="hint">Lataa maksuaineisto ja vie se pankin verkkopalveluun (SEPA-maksut). Laskut merkitään maksetuiksi maksupäivälle.</span></div>
          <label className="pay-date">Maksupäivä<input type="date" value={payDate} min={new Date().toISOString().slice(0, 10)} onChange={(event) => setPayDate(event.target.value)} /></label>
          <button className="primary-button" type="button" disabled={saving || toPay.length === 0} onClick={() => void run(async () => {
            const result = await downloadPaymentFile(toPay.map((invoice) => invoice.id), payDate);
            setPayNotice(`Maksuaineisto ${result.fileName}: ${result.count} laskua, ${formatEuro(result.total)}. Vie tiedosto pankkiin.`);
          })}>Lataa maksuaineisto</button>
        </div>
      )}
      {payNotice && <p className="form-success" role="status">{payNotice}</p>}
      <div className="invoice-layout">
        <section className="panel invoice-list-panel">
          <PlanNotice feature="PURCHASES" />
          {rows.map((invoice) => (
            <button className={selected?.id === invoice.id ? "invoice-row active" : "invoice-row"} type="button" key={invoice.id} onClick={() => setSelectedId(invoice.id)}>
              <div><b>{invoice.supplierName}</b><span>{invoice.invoiceNumber}{invoice.description ? ` · ${invoice.description}` : ""}</span></div>
              <div><span className={`purchase-status ${invoice.status.toLowerCase()}`}>{STATUS_LABEL[invoice.status]}</span></div>
              <span>{fiDate(invoice.invoiceDate)}</span>
              <strong>{formatEuro(invoice.netAmount)}</strong>
            </button>
          ))}
          {rows.length === 0 && !invoices.loading && (
            <div className="empty-state">{filter === "OPEN" ? "Kaikki ostolaskut on kohdistettu." : "Ei ostolaskuja."}</div>
          )}
        </section>
        <aside className="panel">
          {selected ? (
            <PurchaseDetail
              key={selected.id}
              invoice={selected}
              projects={projects.data ?? []}
              saving={saving}
              error={editing ? "" : error}
              onRun={(action) => {
                // Keep showing this invoice even if the action moves it out of the current filter.
                setSelectedId(selected.id);
                return run(action);
              }}
              onEdit={() => { setError(""); setEditing(selected); }}
            />
          ) : <div className="empty-state">Valitse ostolasku.</div>}
        </aside>
      </div>
      {editing && (
        <PurchaseEditor
          draft={editing === "new" ? null : editing}
          prefill={editing === "new" ? aiPrefill?.invoice ?? null : null}
          saving={saving}
          error={error}
          onClose={() => { setEditing(null); setAiPrefill(null); }}
          onSave={(body) => void run(async () => {
            const saved = editing === "new"
              ? await request<PurchaseInvoice>("POST", "/purchase-invoices", body)
              : await request<PurchaseInvoice>("PUT", `/purchase-invoices/${editing.id}`, body);
            if (editing === "new" && aiPrefill?.orderId && aiPrefill.projectId) {
              // The order the AI found on the invoice: link it so the job's purchases show the invoice.
              await request("PUT", `/projects/${aiPrefill.projectId}/purchase-orders/${aiPrefill.orderId}/invoice`, { purchaseInvoiceId: saved.id });
            }
            setAiPrefill(null);
            setSelectedId(saved.id);
            setFilter(saved.status === "ALLOCATED" ? "ALL" : filter);
            setEditing(null);
          })}
        />
      )}
    </div>
  );
}

function PurchaseDetail({ invoice, projects, saving, error, onRun, onEdit }: {
  invoice: PurchaseInvoice;
  projects: Project[];
  saving: boolean;
  error: string;
  onRun: (action: () => Promise<void>) => Promise<void>;
  onEdit: () => void;
}) {
  const active = projects.filter((project) => project.status !== "CANCELLED");
  const [projectId, setProjectId] = useState<number | null>(null);
  const project = projectId ?? active[0]?.id ?? null;
  const lines = useData<BudgetLineOption[]>(project ? `/projects/${project}/budget-lines` : null);

  const allocate = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const line = String(form.get("budgetLineId") || "");
    const body = {
      projectId: project,
      budgetLineId: line ? Number(line) : null,
      amount: Number(form.get("amount") || 0),
      description: String(form.get("description") || ""),
      billable: form.get("billable") === "on",
      markupPercent: Number(form.get("markupPercent") || 0),
    };
    void onRun(async () => { await request("POST", `/purchase-invoices/${invoice.id}/allocations`, body); });
  };

  return (
    <>
      <p className="section-kicker">{invoice.invoiceNumber}</p>
      <h2>{invoice.supplierName}</h2>
      <span className={`purchase-status ${invoice.status.toLowerCase()}`}>{STATUS_LABEL[invoice.status]}</span>
      {invoice.supplierBusinessId && <div className="kv"><span>Y-tunnus</span><b>{invoice.supplierBusinessId}</b></div>}
      <div className="kv"><span>Laskun päivä</span><b>{fiDate(invoice.invoiceDate)}</b></div>
      {invoice.dueDate && <div className="kv"><span>Eräpäivä</span><b>{fiDate(invoice.dueDate)}</b></div>}
      <div className="kv"><span>Veroton</span><b>{formatEuro(invoice.netAmount)}</b></div>
      <div className="kv"><span>ALV</span><b>{invoice.reverseCharge ? "Käännetty verovelvollisuus" : formatEuro(invoice.vatAmount)}</b></div>
      <div className="kv"><span>Yhteensä</span><b>{formatEuro(invoice.total)}</b></div>
      {invoice.description && <p className="subheading">{invoice.description}</p>}

      <h3 className="purchase-subhead">Maksu</h3>
      <div className="kv"><span>Tila</span><b><span className={`state-pill ${invoice.paymentStatus === "PAID" ? "good" : invoice.paymentStatus === "APPROVED" ? "warn" : ""}`}>
        {invoice.paymentStatus === "PAID" ? `Maksettu ${fiDate(invoice.paidOn ?? "")}` : invoice.paymentStatus === "APPROVED" ? "Hyväksytty maksuun" : "Maksamatta"}</span></b></div>
      <div className="kv"><span>Tilinumero</span><b>{invoice.supplierIban ? invoice.supplierIban.replace(/(.{4})/g, "$1 ").trim() : "Puuttuu"}</b></div>
      {invoice.paymentReference && <div className="kv"><span>Viite</span><b>{invoice.paymentReference}</b></div>}
      {invoice.approvedByName && invoice.paymentStatus !== "OPEN" && <div className="kv"><span>Hyväksyjä</span><b>{invoice.approvedByName}</b></div>}
      <div className="modal-actions">
        {invoice.paymentStatus !== "PAID" && invoice.paymentStatus !== "APPROVED" && (
          <button className="primary-button" type="button" disabled={saving || !invoice.supplierIban} title={invoice.supplierIban ? undefined : "Lisää ensin toimittajan tilinumero"}
            onClick={() => void onRun(async () => { await request("POST", `/purchase-invoices/${invoice.id}/approve`); })}>Hyväksy maksuun</button>
        )}
        {invoice.paymentStatus === "APPROVED" && <button className="ghost-button" type="button" disabled={saving}
          onClick={() => void onRun(async () => { await request("POST", `/purchase-invoices/${invoice.id}/reopen`); })}>Peru hyväksyntä</button>}
        {invoice.paymentStatus === "PAID" && <button className="ghost-button" type="button" disabled={saving}
          onClick={() => { if (window.confirm("Merkitäänkö lasku maksamattomaksi? Tee näin vain, jos pankki ei maksanut sitä.")) void onRun(async () => { await request("POST", `/purchase-invoices/${invoice.id}/reopen`); }); }}>Merkitse maksamattomaksi</button>}
      </div>
      {!invoice.supplierIban && invoice.paymentStatus !== "PAID" && <p className="hint">Lisää toimittajan tilinumero kohdasta Muokkaa, niin laskun voi hyväksyä maksuun.</p>}

      <h3 className="purchase-subhead">Kohdistukset</h3>
      {invoice.allocations.length === 0 && <p className="subheading">Ei vielä kohdistettu töille.</p>}
      {invoice.allocations.map((allocation) => (
        <div className="kv booked-row" key={allocation.id}>
          <span>
            {allocation.projectCode} {allocation.projectName}{allocation.budgetLineCode ? ` · ${allocation.budgetLineCode} ${allocation.budgetLineName}` : " · ei budjettiriviä"}{allocation.description ? ` · ${allocation.description}` : ""}
            <em className="billing-note">
              {allocation.billedOnInvoice
                ? `Laskutettu asiakkaalta ${allocation.billedOnInvoice}`
                : allocation.billable ? `Laskutetaan asiakkaalta${allocation.markupPercent ? ` +${allocation.markupPercent} %` : ""}` : "Ei laskuteta asiakkaalta"}
              {!allocation.billedOnInvoice && (
                <button type="button" className="link-button" disabled={saving}
                  onClick={() => void onRun(async () => {
                    await request("PATCH", `/purchase-invoices/${invoice.id}/allocations/${allocation.id}`, {
                      billable: !allocation.billable,
                      markupPercent: allocation.markupPercent ?? 0,
                    });
                  })}>{allocation.billable ? "Älä laskuta" : "Laskuta asiakkaalta"}</button>
              )}
            </em>
          </span>
          <b>{formatEuro(allocation.amount)}</b>
{!allocation.billedOnInvoice && (
          <button className="ghost-button small-button" type="button" disabled={saving} aria-label="Poista kohdistus"
            onClick={() => void onRun(async () => { await request("DELETE", `/purchase-invoices/${invoice.id}/allocations/${allocation.id}`); })}>Poista</button>
          )}
        </div>
      ))}
      <div className="kv"><span>Kohdistamatta</span><b>{formatEuro(invoice.unallocatedAmount)}</b></div>

      {invoice.unallocatedAmount > 0 && (
        <form className="inline-form" key={`${invoice.unallocatedAmount}-${project}-${lines.data?.length ?? 0}`} onSubmit={allocate}>
          <Field label="Työ">
            <select value={project ?? ""} onChange={(event) => setProjectId(Number(event.target.value))}>
              {active.map((item) => <option key={item.id} value={item.id}>{item.code} {item.name}</option>)}
            </select>
          </Field>
          <Field label="Budjettirivi">
            <select name="budgetLineId" defaultValue={(lines.data ?? []).find((line) => line.costType !== "LABOUR")?.id ?? ""}>
              <option value="">Ei budjettiriviä</option>
              {(lines.data ?? []).map((line) => <option key={line.id} value={line.id}>{line.code} {line.name}</option>)}
            </select>
          </Field>
          <Field label="Summa €, alv 0"><input name="amount" type="number" min="0.01" step="0.01" max={invoice.unallocatedAmount} defaultValue={invoice.unallocatedAmount} required /></Field>
          <Field label="Selite"><input name="description" placeholder="Valinnainen" /></Field>
          <label className="check-label"><input type="checkbox" name="billable" /> Laskutetaan asiakkaalta</label>
          <Field label="Kate laskutettaessa %"><input name="markupPercent" type="number" min="0" max="500" step="0.5" defaultValue="0" /></Field>
          <button className="primary-button" type="submit" disabled={saving || !project}>Kohdista</button>
        </form>
      )}
      {error && <p className="form-error">{error}</p>}
      <div className="modal-actions">
        <button className="ghost-button" type="button" onClick={onEdit}>Muokkaa</button>
        <button className="ghost-button" type="button" disabled={saving}
          onClick={() => { if (window.confirm(`Poistetaanko ${invoice.supplierName} ${invoice.invoiceNumber} ja sen kohdistukset?`)) void onRun(async () => { await request("DELETE", `/purchase-invoices/${invoice.id}`); }); }}>Poista lasku</button>
      </div>
    </>
  );
}

type PurchaseBody = {
  supplierName: string;
  supplierBusinessId: string;
  invoiceNumber: string;
  invoiceDate: string;
  dueDate: string | null;
  netAmount: number;
  vatAmount: number;
  reverseCharge: boolean;
  description: string;
  supplierIban: string | null;
  supplierBic: string | null;
  paymentReference: string | null;
};

function initialChoice(draft: PurchaseInvoice | null): VatChoice {
  if (!draft) return "25.5";
  if (draft.reverseCharge) return "reverse";
  const match = VAT_CHOICES.find((choice) => choice.rate !== null && money(draft.netAmount * choice.rate) === draft.vatAmount);
  return match?.id ?? "custom";
}

function PurchaseEditor({ draft: existing, prefill, saving, error, onClose, onSave }: {
  draft: PurchaseInvoice | null;
  prefill?: Partial<PurchaseInvoice> | null;
  saving: boolean;
  error: string;
  onClose: () => void;
  onSave: (body: PurchaseBody) => void;
}) {
  const today = new Date().toISOString().slice(0, 10);
  const fromAi = !existing && Boolean(prefill);
  const draft = (existing ?? (prefill ? { netAmount: 0, vatAmount: 0, reverseCharge: false, ...prefill } : null)) as PurchaseInvoice | null;
  const [net, setNet] = useState(draft ? String(draft.netAmount) : "");
  const [choice, setChoice] = useState<VatChoice>(initialChoice(draft));
  const [customVat, setCustomVat] = useState(draft ? String(draft.vatAmount) : "");
  const rate = VAT_CHOICES.find((item) => item.id === choice)?.rate ?? null;
  const netValue = Number(net) || 0;
  const vat = rate === null ? Number(customVat) || 0 : money(netValue * rate);

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const value = (name: string) => String(form.get(name) || "").trim();
    onSave({
      supplierName: value("supplierName"),
      supplierIban: value("supplierIban") || null,
      supplierBic: value("supplierBic") || null,
      paymentReference: value("paymentReference") || null,
      supplierBusinessId: value("supplierBusinessId"),
      invoiceNumber: value("invoiceNumber"),
      invoiceDate: value("invoiceDate"),
      dueDate: value("dueDate") || null,
      netAmount: netValue,
      vatAmount: vat,
      reverseCharge: choice === "reverse",
      description: value("description"),
    });
  };

  return (
    <Editor title={existing ? "Muokkaa ostolaskua" : "Uusi ostolasku"} kicker={fromAi ? "Tekoälyn luonnos – tarkista summat" : "Ostolaskut"} onClose={onClose} onSubmit={submit} saving={saving} error={error} submitLabel={existing ? "Tallenna" : "Kirjaa lasku"}>
      <Field label="Toimittaja"><input name="supplierName" required defaultValue={draft?.supplierName ?? ""} /></Field>
      <Field label="Toimittajan Y-tunnus"><input name="supplierBusinessId" defaultValue={draft?.supplierBusinessId ?? ""} placeholder="Valinnainen, esim. 1234567-8" /></Field>
      <Field label="Laskun numero"><input name="invoiceNumber" required maxLength={50} defaultValue={draft?.invoiceNumber ?? ""} /></Field>
      <Field label="Laskun päivä"><input name="invoiceDate" type="date" required defaultValue={draft?.invoiceDate ?? today} /></Field>
      <Field label="Eräpäivä"><input name="dueDate" type="date" defaultValue={draft?.dueDate ?? ""} /></Field>
      <Field label="Veroton summa €"><input type="number" min="0.01" step="0.01" required value={net} onChange={(event) => setNet(event.target.value)} /></Field>
      <Field label="ALV">
        <select value={choice} onChange={(event) => setChoice(event.target.value as VatChoice)}>
          {VAT_CHOICES.map((item) => <option key={item.id} value={item.id}>{item.label}</option>)}
        </select>
      </Field>
      {choice === "custom"
        ? <Field label="ALV €"><input type="number" min="0" step="0.01" value={customVat} onChange={(event) => setCustomVat(event.target.value)} /></Field>
        : <p className="subheading">ALV {formatEuro(vat)} · yhteensä {formatEuro(netValue + vat)}{choice === "reverse" ? " · ostaja tilittää arvonlisäveron" : ""}</p>}
      <Field label="Kuvaus"><input name="description" defaultValue={draft?.description ?? ""} placeholder="Mitä ostettiin?" /></Field>
      <fieldset className="form-section">
        <legend>Maksu</legend>
        <Field label="Toimittajan tilinumero (IBAN)"><input name="supplierIban" defaultValue={draft?.supplierIban ?? ""} placeholder="FI00 0000 0000 0000 00" /></Field>
        <div className="form-row">
          <Field label="BIC (valinnainen)"><input name="supplierBic" defaultValue={draft?.supplierBic ?? ""} /></Field>
          <Field label="Viitenumero"><input name="paymentReference" inputMode="numeric" defaultValue={draft?.paymentReference ?? ""} /></Field>
        </div>
      </fieldset>
    </Editor>
  );
}

/** The SEPA payment file for the bank: from the server, or built in the browser demo. */
async function downloadPaymentFile(invoiceIds: number[], paymentDate: string): Promise<{ fileName: string; count: number; total: number }> {
  const session = currentSession();
  let fileName = `maksut-${paymentDate}.xml`;
  let blob: Blob;
  let count = invoiceIds.length;
  let total = 0;
  if (session?.mode === "demo") {
    const result = await request<{ fileName: string; xml: string; count: number; total: number }>("POST", "/purchase-invoices/payment-file", { invoiceIds, paymentDate });
    fileName = result.fileName;
    count = result.count;
    total = result.total;
    blob = new Blob([result.xml], { type: "application/xml" });
  } else {
    const response = await fetch(`${API_BASE}/purchase-invoices/payment-file`, {
      method: "POST", headers: { Authorization: `Bearer ${session?.token ?? ""}`, "Content-Type": "application/json" }, body: JSON.stringify({ invoiceIds, paymentDate }),
    });
    if (!response.ok) {
      const body = await response.json().catch(() => ({}));
      throw new Error((body as { message?: string }).message ?? "Maksuaineistoa ei voitu tehdä");
    }
    fileName = /filename="([^"]+)"/.exec(response.headers.get("Content-Disposition") ?? "")?.[1] ?? fileName;
    count = Number(response.headers.get("X-Payment-Count") ?? count);
    total = Number(response.headers.get("X-Payment-Total") ?? 0);
    blob = await response.blob();
  }
  const link = document.createElement("a");
  link.href = URL.createObjectURL(blob);
  link.download = fileName;
  link.click();
  return { fileName, count, total };
}
