"use client";

import { useState } from "react";
import { Mail, Phone, Plus, Trash2 } from "lucide-react";
import { currentSession, request } from "@/lib/api";
import type { CustomerContact } from "@/lib/types";
import { useData } from "@/lib/use-data";


/**
 * Yhteyshenkilöt of a customer: name, role, phone and e-mail, with call and mail links. Used inside the
 * customer form too, so it has no form of its own (its inputs have no names and its buttons do not submit).
 */
export function CustomerContactsEditor({ customerId }: { customerId: number }) {
  const contacts = useData<CustomerContact[]>(`/customers/${customerId}/contacts`);
  const session = currentSession();
  const canDelete = session?.role === "OWNER" || session?.role === "OFFICE";
  const [adding, setAdding] = useState(false);
  const [draft, setDraft] = useState({ name: "", role: "", phone: "", email: "" });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function run(work: () => Promise<unknown>) {
    setBusy(true);
    setError("");
    try {
      await work();
      await contacts.reload();
      return true;
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
      return false;
    } finally {
      setBusy(false);
    }
  }

  const list = contacts.data ?? [];
  return (
    <div className="customer-contacts">
      {list.length === 0 && !adding && <p className="hint">Ei yhteyshenkilöitä.</p>}
      <ul className="plain-list contact-list">
        {list.map((c) => (
          <li key={c.id}>
            <div><b>{c.name}</b><small>{[c.role, c.phone, c.email].filter(Boolean).join(" · ")}</small></div>
            {c.phone && <a className="icon-button" href={`tel:${c.phone.replace(/\s/g, "")}`} aria-label={`Soita: ${c.name}`}><Phone size={16} /></a>}
            {c.email && <a className="icon-button" href={`mailto:${c.email}`} aria-label={`Sähköposti: ${c.name}`}><Mail size={16} /></a>}
            {canDelete && <button type="button" className="icon-button" aria-label={`Poista: ${c.name}`} disabled={busy}
              onClick={() => { if (window.confirm(`Poistetaanko ${c.name}?`)) void run(() => request("DELETE", `/customers/${customerId}/contacts/${c.id}`)); }}><Trash2 size={16} /></button>}
          </li>
        ))}
      </ul>
      {adding ? (
        <div className="contact-add">
          <div className="form-row">
            <label>Nimi<input value={draft.name} maxLength={120} onChange={(e) => setDraft({ ...draft, name: e.target.value })} /></label>
            <label>Rooli<input value={draft.role} maxLength={80} placeholder="esim. Isännöitsijä" onChange={(e) => setDraft({ ...draft, role: e.target.value })} /></label>
          </div>
          <div className="form-row">
            <label>Puhelin<input type="tel" value={draft.phone} maxLength={40} onChange={(e) => setDraft({ ...draft, phone: e.target.value })} /></label>
            <label>Sähköposti<input type="email" value={draft.email} maxLength={200} onChange={(e) => setDraft({ ...draft, email: e.target.value })} /></label>
          </div>
          <div className="inline-actions">
            <button type="button" className="primary-button small-button" disabled={busy} onClick={() => void run(() => request("POST", `/customers/${customerId}/contacts`, draft))
              .then((ok) => { if (ok) { setDraft({ name: "", role: "", phone: "", email: "" }); setAdding(false); } })}>Lisää</button>
            <button type="button" className="ghost-button small-button" onClick={() => { setAdding(false); setError(""); }}>Peruuta</button>
          </div>
        </div>
      ) : (
        <button type="button" className="ghost-button small-button" onClick={() => setAdding(true)}><Plus size={15} aria-hidden="true" /> Uusi yhteyshenkilö</button>
      )}
      {error && <p className="form-error" role="alert">{error}</p>}
    </div>
  );
}
