"use client";

import { useState } from "react";
import { Percent, Plus, Trash2 } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import { useData } from "@/lib/use-data";
import type { CustomerPrice, Material, PriceRule } from "@/lib/types";
import { Editor, Field, Modal } from "./ui";

/** Hinnoittelu on the customer card: discounts on all materials or a product group, agreed prices on one material. */
export function PriceRulesCard({ customerId }: { customerId: number }) {
  const rules = useData<PriceRule[]>(`/customers/${customerId}/price-rules`);
  const materials = useData<Material[]>("/materials");
  const [adding, setAdding] = useState(false);
  const [target, setTarget] = useState<"all" | "category" | "material">("all");
  const [kind, setKind] = useState<"discount" | "fixed">("discount");
  const [showPrices, setShowPrices] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const categories = [...new Set((materials.data ?? []).map((m) => m.category).filter((c): c is string => Boolean(c)))].sort();
  const describe = (r: PriceRule) => (r.materialId ? r.materialName ?? "Materiaali" : r.category ? `Tuoteryhmä ${r.category}` : "Kaikki materiaalit");
  const value = (r: PriceRule) => (r.fixedPrice != null ? `${formatEuro(r.fixedPrice)} (sovittu)` : `-${String(r.discountPercent).replace(".", ",")} %`);
  const run = async (work: () => Promise<unknown>) => {
    setBusy(true);
    setError("");
    try {
      await work();
      await rules.reload();
      setAdding(false);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
    } finally {
      setBusy(false);
    }
  };
  return (
    <section className="sites-card" aria-labelledby={`prices-${customerId}`}>
      <div className="hub-card-head">
        <h3 id={`prices-${customerId}`}><Percent size={16} aria-hidden="true" /> Hinnoittelu</h3>
        <span className="hub-card-actions">
          <button type="button" className="ghost-button small-button" onClick={() => setShowPrices(true)}>Asiakkaan hinnasto</button>
          <button type="button" className="ghost-button small-button" onClick={() => { setError(""); setTarget("all"); setKind("discount"); setAdding(true); }}><Plus size={15} aria-hidden="true" /> Uusi sääntö</button>
        </span>
      </div>
      {rules.data?.length === 0 && <p className="hint">Ei alennuksia: asiakas maksaa materiaalien listahinnat. Tarkin sääntö voittaa: materiaali, sitten tuoteryhmä, sitten kaikki.</p>}
      <ul className="plain-list site-list">
        {(rules.data ?? []).map((r) => (
          <li key={r.id}>
            <div><b>{describe(r)}</b><small>{value(r)}{r.note ? ` · ${r.note}` : ""}</small></div>
            <span className="site-actions"><button type="button" className="icon-button" aria-label={`Poista sääntö: ${describe(r)}`} disabled={busy}
              onClick={() => void run(() => request("DELETE", `/customers/${customerId}/price-rules/${r.id}`))}><Trash2 size={15} /></button></span>
          </li>
        ))}
      </ul>
      {error && !adding && <p className="form-error" role="alert">{error}</p>}
      {adding && (
        <Editor title="Uusi hinnoittelusääntö" kicker="Hinnoittelu" onClose={() => setAdding(false)} saving={busy} error={error} submitLabel="Tallenna" onSubmit={(event) => {
          event.preventDefault();
          const form = new FormData(event.currentTarget);
          const amount = Number(String(form.get("amount") ?? "").replace(",", "."));
          void run(() => request("POST", `/customers/${customerId}/price-rules`, {
            category: target === "category" ? form.get("category") : null, materialId: target === "material" ? Number(form.get("materialId")) : null,
            discountPercent: kind === "discount" ? amount : null, fixedPrice: kind === "fixed" ? amount : null, note: form.get("note") }));
        }}>
          <Field label="Koskee">
            <select value={target} onChange={(e) => { const t = e.target.value as typeof target; setTarget(t); if (t !== "material") setKind("discount"); }}>
              <option value="all">Kaikkia materiaaleja</option>
              <option value="category" disabled={categories.length === 0}>Tuoteryhmää</option>
              <option value="material">Yhtä materiaalia</option>
            </select>
          </Field>
          {target === "category" && <Field label="Tuoteryhmä"><select name="category">{categories.map((c) => <option key={c} value={c}>{c}</option>)}</select></Field>}
          {target === "material" && <Field label="Materiaali"><select name="materialId">{(materials.data ?? []).map((m) => <option key={m.id} value={m.id}>{m.name} · {formatEuro(m.salesPrice)}</option>)}</select></Field>}
          <div className="form-row">
            <Field label="Hinnoittelu">
              <select value={kind} onChange={(e) => setKind(e.target.value as typeof kind)}>
                <option value="discount">Alennus %</option>
                {target === "material" && <option value="fixed">Sovittu hinta (veroton €)</option>}
              </select>
            </Field>
            <Field label={kind === "discount" ? "Alennus %" : "Hinta €"}><input name="amount" inputMode="decimal" required /></Field>
          </div>
          <Field label="Huomio (valinnainen)"><input name="note" maxLength={200} placeholder="esim. puitesopimus 2027" /></Field>
        </Editor>
      )}
      {showPrices && <CustomerPrices customerId={customerId} onClose={() => setShowPrices(false)} />}
    </section>
  );
}

function CustomerPrices({ customerId, onClose }: { customerId: number; onClose: () => void }) {
  const prices = useData<CustomerPrice[]>(`/customers/${customerId}/prices`);
  return (
    <Modal title="Asiakkaan hinnasto" kicker="Veroton hinta" onClose={onClose}>
      <table className="economy-table">
        <thead><tr><th scope="col">Materiaali</th><th scope="col">Listahinta</th><th scope="col">Asiakkaalle</th></tr></thead>
        <tbody>
          {(prices.data ?? []).map((p) => (
            <tr key={p.materialId}><td>{p.name}{p.rule && <small className="price-rule"> {p.rule}</small>}</td><td>{formatEuro(p.listPrice)}</td><td><b>{formatEuro(p.price)}</b></td></tr>
          ))}
        </tbody>
      </table>
    </Modal>
  );
}
