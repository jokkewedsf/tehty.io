"use client";

import { FormEvent, useState } from "react";
import { Plus, X } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro, quoteTotals } from "@/lib/money";
import type { Customer, Material, Quote, WorkType } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { Editor, Field } from "./ui";

type Line = { key: number; materialId: number | null; quantity: string };

/**
 * New quote: labour at a work type's hourly rate plus materials from the company's own catalogue.
 * The server does the final calculation; the preview here uses the same formula.
 */
/** With {@code fromRequest}, prices that request (tarjouspyyntö) instead of making a new quote. */
export function QuoteEditor({ onClose, onCreated, fromRequest = null }: { onClose: () => void; onCreated: (quote: Quote) => void; fromRequest?: Quote | null }) {
  const customers = useData<Customer[]>("/customers");
  const materials = useData<Material[]>("/materials");
  const workTypes = useData<WorkType[]>("/worktypes");
  const [lines, setLines] = useState<Line[]>([]);
  const [hours, setHours] = useState("4");
  const [workTypeId, setWorkTypeId] = useState<number | null>(null);
  const [margin, setMargin] = useState("20");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");

  const catalog = materials.data ?? [];
  const types = workTypes.data ?? [];
  const workType = types.find((item) => item.id === workTypeId) ?? types[0] ?? null;
  const labour = (Number(hours) || 0) * (workType?.hourlyRate ?? 0);
  const material = lines.reduce((sum, line) => {
    const item = catalog.find((entry) => entry.id === line.materialId);
    return sum + (item ? item.salesPrice * (Number(line.quantity) || 0) : 0);
  }, 0);
  const preview = quoteTotals(labour, material, Number(margin) || 0);

  const setLine = (key: number, change: Partial<Line>) =>
    setLines((current) => current.map((line) => (line.key === key ? { ...line, ...change } : line)));

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const clientName = String(form.get("clientName") || "").trim();
    const existing = (customers.data ?? []).find((customer) => customer.name.toLowerCase() === clientName.toLowerCase());
    const body = {
      customerId: existing?.id ?? null,
      clientName,
      title: String(form.get("title") || ""),
      workTypeId: workType?.id ?? null,
      laborHours: Number(hours) || 0,
      lines: lines.filter((line) => line.materialId).map((line) => ({ materialId: line.materialId, quantity: Number(line.quantity) || 0 })),
      marginPercent: Number(margin) || 0,
    };
    setSaving(true);
    setError("");
    void (async () => {
      try {
        onCreated(await request<Quote>("POST", fromRequest ? `/quotes/${fromRequest.id}/price` : "/quotes/calculate", body));
      } catch (reason) {
        setError(reason instanceof Error ? reason.message : "Tarjouksen laskeminen epäonnistui");
        setSaving(false);
      }
    })();
  };

  return (
    <Editor title={fromRequest ? "Hinnoittele tarjouspyyntö" : "Laske tarjous"} kicker={fromRequest ? fromRequest.quoteNumber : "Uusi tarjous"} onClose={onClose} saving={saving} error={error} submitLabel="Laske tarjous" onSubmit={submit}>
      {fromRequest?.requestDescription && <p className="hint pre">{fromRequest.requestDescription}</p>}
      <Field label="Asiakas">
        <input name="clientName" required list="quote-customers" placeholder="Valitse tai kirjoita uusi" autoComplete="off" defaultValue={fromRequest?.customerName ?? ""} />
      </Field>
      <datalist id="quote-customers">
        {(customers.data ?? []).map((customer) => <option key={customer.id} value={customer.name} />)}
      </datalist>
      <Field label="Työn kuvaus"><input name="title" required placeholder="esim. Ilmalämpöpumpun asennus" defaultValue={fromRequest?.title ?? ""} /></Field>
      <Field label="Työlaji">
        {types.length === 0
          ? <p className="form-error">Lisää työlaji asetuksiin.</p>
          : (
            <select value={workType?.id ?? ""} onChange={(event) => setWorkTypeId(Number(event.target.value))}>
              {types.map((type) => <option key={type.id} value={type.id}>{type.name} · {formatEuro(type.hourlyRate)}/h</option>)}
            </select>
          )}
      </Field>
      <Field label="Työtunnit"><input type="number" min="0" step="0.5" value={hours} onChange={(event) => setHours(event.target.value)} required /></Field>

      <div className="quote-lines">
        <span className="quote-lines-label">Materiaalit</span>
        {lines.map((line) => (
          <div className="quote-line" key={line.key}>
            <select aria-label="Materiaali" value={line.materialId ?? ""} onChange={(event) => setLine(line.key, { materialId: Number(event.target.value) || null })}>
              <option value="">Valitse materiaali</option>
              {catalog.map((item) => <option key={item.id} value={item.id}>{item.name} · {formatEuro(item.salesPrice)}</option>)}
            </select>
            <input aria-label="Määrä" type="number" min="0.1" step="0.1" value={line.quantity} onChange={(event) => setLine(line.key, { quantity: event.target.value })} />
            <button type="button" className="icon-button" aria-label="Poista rivi" onClick={() => setLines((current) => current.filter((item) => item.key !== line.key))}><X size={16} /></button>
          </div>
        ))}
        {catalog.length === 0
          ? <p className="subheading">Materiaaliluettelo on tyhjä. Lisää materiaaleja Materiaalit-sivulla.</p>
          : <button type="button" className="ghost-button" onClick={() => setLines((current) => [...current, { key: Date.now(), materialId: catalog[0].id, quantity: "1" }])}><Plus size={15} /> Lisää materiaali</button>}
      </div>

      <Field label="Kate %"><input type="number" min="0" value={margin} onChange={(event) => setMargin(event.target.value)} required /></Field>
      <div className="quote-preview">
        <div className="kv"><span>Työ</span><b>{formatEuro(preview.labourAmount)}</b></div>
        <div className="kv"><span>Materiaalit</span><b>{formatEuro(preview.materialAmount)}</b></div>
        <div className="kv"><span>Kate</span><b>{formatEuro(preview.margin)}</b></div>
        <div className="kv"><span>ALV 25,5 %</span><b>{formatEuro(preview.vat)}</b></div>
        <div className="kv"><span>Yhteensä sis. ALV</span><b>{formatEuro(preview.totalAmount)}</b></div>
      </div>
    </Editor>
  );
}
