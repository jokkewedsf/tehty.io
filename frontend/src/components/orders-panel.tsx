"use client";

import { useState } from "react";
import { CheckCircle2, FileDown, PackageCheck, Plus, Send, Trash2, X } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import { downloadPurchaseOrderPdf } from "@/lib/pdf";
import { sellerFromCompany } from "@/lib/payments";
import { useData } from "@/lib/use-data";
import type { Company, Material, Project, PurchaseInvoice, PurchaseOrder, PurchaseOrderLine } from "@/lib/types";
import { Modal, StateMessage } from "./ui";
import { PlanNotice } from "./plan-notice";

/** A job's purchase orders (Tilaukset tile): draft, send, confirm, receive onto the job, match the supplier's invoice. */

const STATUS: Record<PurchaseOrder["status"], { label: string; css: string }> = {
  DRAFT: { label: "Luonnos", css: "" }, SENT: { label: "Lähetetty", css: "warn" }, CONFIRMED: { label: "Vahvistettu", css: "warn" },
  RECEIVED: { label: "Vastaanotettu", css: "good" }, CANCELLED: { label: "Peruttu", css: "bad" },
};

function errorText(failure: unknown, fallback: string) {
  return failure instanceof Error ? failure.message : fallback;
}

function qty(value: number) {
  return String(value).replace(".", ",");
}

export function OrdersPanel({ project, onChanged }: { project: Project; onChanged: () => void }) {
  const orders = useData<PurchaseOrder[]>(`/projects/${project.id}/purchase-orders`);
  const company = useData<Company>("/company");
  const invoices = useData<PurchaseInvoice[]>("/purchase-invoices");
  const [editing, setEditing] = useState<PurchaseOrder | "new" | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const base = `/projects/${project.id}/purchase-orders`;

  async function act(work: () => Promise<unknown>) {
    setBusy(true);
    setError("");
    try {
      await work();
      await orders.reload();
      onChanged();
    } catch (failure) {
      setError(errorText(failure, "Toiminto epäonnistui"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="panel hub-card" aria-labelledby={`orders-${project.id}`}>
      <div className="hub-card-head">
        <h2 id={`orders-${project.id}`}>Tilaukset</h2>
        <PlanNotice feature="PURCHASE_ORDERS" />
        <button className="primary-button" type="button" onClick={() => setEditing("new")}><Plus size={15} aria-hidden="true" /> Uusi tilaus</button>
      </div>
      <p className="hint">Tilaa tavarat tukusta suoraan työlle. Vastaanotetut tuotteet kirjautuvat työn materiaaleiksi tilaushinnalla, ja toimittajan laskua verrataan tilaukseen.</p>
      {error && <p className="form-error" role="alert">{error}</p>}
      <StateMessage loading={orders.loading && !orders.data} error={orders.error} onRetry={() => void orders.reload()} />
      <ul className="order-list">
        {(orders.data ?? []).map((order) => (
          <li key={order.id}>
            <div className="order-head">
              <b>{order.number} · {order.supplierName}</b>
              <span className={`state-pill ${STATUS[order.status].css}`}>{STATUS[order.status].label}</span>
            </div>
            <small>{order.lines.length} riviä · {formatEuro(order.total)}{order.deliveryDate ? ` · toimitus ${new Date(`${order.deliveryDate}T12:00:00`).toLocaleDateString("fi-FI")}` : ""}{order.supplierEmail ? ` · ${order.supplierEmail}` : ""}</small>
            <ul className="order-lines">
              {order.lines.map((line) => <li key={line.id}><span>{line.description}</span><span>{qty(line.quantity)} {line.unit ?? ""}</span><span>{line.total === null || line.total === undefined ? "–" : formatEuro(line.total)}</span></li>)}
            </ul>
            {order.purchaseInvoiceId && (
              <p className={`hint ${order.difference && Math.abs(order.difference) > 0.5 ? "order-diff" : ""}`}>
                Ostolasku {order.purchaseInvoiceNumber}: {formatEuro(order.invoicedNet ?? 0)}
                {order.difference !== null && Math.abs(order.difference) > 0.005 ? ` · ero tilaukseen ${order.difference > 0 ? "+" : ""}${formatEuro(order.difference)}` : " · vastaa tilausta"}
              </p>
            )}
            <div className="hub-actions">
              {order.status === "DRAFT" && <>
                <button className="primary-button" type="button" disabled={busy} onClick={() => void act(() => request("POST", `${base}/${order.id}/send`))}><Send size={15} aria-hidden="true" /> {order.supplierEmail ? "Lähetä toimittajalle" : "Merkitse lähetetyksi"}</button>
                <button className="ghost-button" type="button" onClick={() => setEditing(order)}>Muokkaa</button>
                <button className="icon-button" type="button" aria-label={`Poista ${order.number}`} onClick={() => { if (window.confirm(`Poistetaanko ${order.number}?`)) void act(() => request("DELETE", `${base}/${order.id}`)); }}><Trash2 size={16} aria-hidden="true" /></button>
              </>}
              {order.status === "SENT" && <button className="ghost-button" type="button" disabled={busy} onClick={() => void act(() => request("POST", `${base}/${order.id}/status`, { status: "CONFIRMED" }))}><CheckCircle2 size={15} aria-hidden="true" /> Toimittaja vahvisti</button>}
              {(order.status === "SENT" || order.status === "CONFIRMED") && <>
                <button className="primary-button" type="button" disabled={busy} onClick={() => { if (window.confirm("Kirjataanko tilauksen tuotteet työlle?")) void act(() => request("POST", `${base}/${order.id}/receive`)); }}><PackageCheck size={15} aria-hidden="true" /> Vastaanota ja kirjaa työlle</button>
                <button className="ghost-button danger" type="button" disabled={busy} onClick={() => { if (window.confirm(`Perutaanko ${order.number}?`)) void act(() => request("POST", `${base}/${order.id}/status`, { status: "CANCELLED" })); }}>Peru</button>
              </>}
              {company.data && <button className="ghost-button" type="button" onClick={() => void downloadPurchaseOrderPdf({
                seller: sellerFromCompany(company.data!), number: order.number, supplierName: order.supplierName, supplierEmail: order.supplierEmail,
                jobCode: project.code, jobName: project.name, deliveryAddress: order.deliveryAddress,
                deliveryDate: order.deliveryDate ? new Date(`${order.deliveryDate}T12:00:00`).toLocaleDateString("fi-FI") : null, notes: order.notes,
                orderedBy: order.createdByName, total: order.total,
                rows: order.lines.map((line) => ({ description: line.description, quantity: `${qty(line.quantity)} ${line.unit ?? ""}`.trim(), unitPrice: line.unitPrice, total: line.total ?? null })),
              })}><FileDown size={15} aria-hidden="true" /> PDF</button>}
              {(order.status === "RECEIVED" || order.status === "CONFIRMED" || order.status === "SENT") && (
                <label className="invoice-link">Ostolasku
                  <select value={order.purchaseInvoiceId ?? ""} disabled={busy} onChange={(event) => void act(() => request("PUT", `${base}/${order.id}/invoice`, { purchaseInvoiceId: event.target.value ? Number(event.target.value) : null }))}>
                    <option value="">Ei liitetty</option>
                    {(invoices.data ?? []).filter((invoice) => invoice.supplierName.toLowerCase().includes(order.supplierName.toLowerCase().split(" ")[0]) || invoice.id === order.purchaseInvoiceId)
                      .map((invoice) => <option key={invoice.id} value={invoice.id}>{invoice.invoiceNumber} · {invoice.supplierName} · {formatEuro(invoice.netAmount)}</option>)}
                  </select>
                </label>
              )}
            </div>
          </li>
        ))}
      </ul>
      {orders.data?.length === 0 && <p className="hint">Ei tilauksia tällä työllä.</p>}
      {editing && <OrderEditor project={project} order={editing === "new" ? null : editing} onClose={() => setEditing(null)}
        onSaved={() => { setEditing(null); void orders.reload(); onChanged(); }} />}
    </section>
  );
}

type Row = PurchaseOrderLine & { key: number };

function OrderEditor({ project, order, onClose, onSaved }: { project: Project; order: PurchaseOrder | null; onClose: () => void; onSaved: () => void }) {
  const materials = useData<Material[]>("/materials");
  const catalog = materials.data ?? [];
  const suppliers = [...new Set(catalog.map((item) => item.supplier).filter(Boolean) as string[])];
  const [supplierName, setSupplierName] = useState(order?.supplierName ?? "");
  const [supplierEmail, setSupplierEmail] = useState(order?.supplierEmail ?? "");
  const [deliveryAddress, setDeliveryAddress] = useState(order?.deliveryAddress ?? project.siteAddress ?? "");
  const [deliveryDate, setDeliveryDate] = useState(order?.deliveryDate ?? "");
  const [notes, setNotes] = useState(order?.notes ?? "");
  const [rows, setRows] = useState<Row[]>(order ? order.lines.map((line, index) => ({ ...line, key: index })) : [{ key: 0, materialId: null, description: "", quantity: 1, unit: "kpl", unitPrice: null }]);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const set = (key: number, patch: Partial<Row>) => setRows((current) => current.map((row) => (row.key === key ? { ...row, ...patch } : row)));
  const total = rows.reduce((sum, row) => sum + (row.unitPrice ?? 0) * (row.quantity || 0), 0);

  async function save() {
    setSaving(true);
    setError("");
    try {
      const body = { supplierName, supplierEmail, deliveryAddress, deliveryDate: deliveryDate || null, notes,
        lines: rows.filter((row) => row.materialId || row.description.trim()).map((row) => ({ materialId: row.materialId, description: row.materialId ? null : row.description, quantity: row.quantity, unit: row.unit, unitPrice: row.unitPrice })) };
      await request(order ? "PUT" : "POST", order ? `/projects/${project.id}/purchase-orders/${order.id}` : `/projects/${project.id}/purchase-orders`, body);
      onSaved();
    } catch (failure) {
      setError(errorText(failure, "Tallennus epäonnistui"));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal title={order ? `Muokkaa ${order.number}` : "Uusi tilaus"} kicker={`${project.code} · ${project.name}`} onClose={onClose}>
      <div className="order-editor">
        <label>Toimittaja<input value={supplierName} list="order-suppliers" maxLength={160} onChange={(event) => setSupplierName(event.target.value)} /></label>
        <datalist id="order-suppliers">{suppliers.map((name) => <option key={name} value={name} />)}</datalist>
        <label>Toimittajan sähköposti (tilaus lähetetään tähän)<input type="email" value={supplierEmail} maxLength={320} onChange={(event) => setSupplierEmail(event.target.value)} /></label>
        <div className="form-grid two">
          <label>Toimitusosoite<input value={deliveryAddress} maxLength={300} onChange={(event) => setDeliveryAddress(event.target.value)} /></label>
          <label>Toivottu toimituspäivä<input type="date" value={deliveryDate} onChange={(event) => setDeliveryDate(event.target.value)} /></label>
        </div>
        <h3>Rivit</h3>
        <ol className="order-rows">
          {rows.map((row) => (
            <li key={row.key}>
              <label className="grow">Tuote
                <select value={row.materialId ?? ""} onChange={(event) => {
                  const material = catalog.find((item) => item.id === Number(event.target.value));
                  set(row.key, material ? { materialId: material.id, description: material.name, unitPrice: material.purchasePrice } : { materialId: null });
                }}>
                  <option value="">Vapaa teksti</option>
                  {catalog.map((item) => <option key={item.id} value={item.id}>{item.sku} {item.name}</option>)}
                </select>
              </label>
              {!row.materialId && <label className="grow">Kuvaus<input value={row.description} maxLength={300} onChange={(event) => set(row.key, { description: event.target.value })} /></label>}
              <label className="narrow">Määrä<input inputMode="decimal" value={qty(row.quantity)} onChange={(event) => set(row.key, { quantity: Number(event.target.value.replace(",", ".")) || 0 })} /></label>
              <label className="narrow">Yksikkö<input value={row.unit ?? ""} maxLength={20} onChange={(event) => set(row.key, { unit: event.target.value })} /></label>
              <label className="narrow">á-hinta €<input inputMode="decimal" value={row.unitPrice === null ? "" : qty(row.unitPrice)} onChange={(event) => set(row.key, { unitPrice: event.target.value.trim() ? Number(event.target.value.replace(",", ".")) || 0 : null })} /></label>
              <button className="icon-button small" type="button" aria-label="Poista rivi" onClick={() => setRows(rows.filter((item) => item.key !== row.key))}><X size={14} aria-hidden="true" /></button>
            </li>
          ))}
        </ol>
        <button className="ghost-button" type="button" onClick={() => setRows([...rows, { key: Date.now(), materialId: null, description: "", quantity: 1, unit: "kpl", unitPrice: null }])}><Plus size={15} aria-hidden="true" /> Lisää rivi</button>
        <label>Lisätiedot toimittajalle<textarea rows={2} maxLength={2000} value={notes} onChange={(event) => setNotes(event.target.value)} /></label>
        <p className="hint">Yhteensä {formatEuro(total)} alv 0 %</p>
        {error && <p className="form-error" role="alert">{error}</p>}
        <div className="modal-actions">
          <button className="ghost-button" type="button" onClick={onClose}>Peruuta</button>
          <button className="primary-button" type="button" disabled={saving} onClick={() => void save()}>{saving ? "Tallennetaan…" : "Tallenna luonnos"}</button>
        </div>
      </div>
    </Modal>
  );
}
