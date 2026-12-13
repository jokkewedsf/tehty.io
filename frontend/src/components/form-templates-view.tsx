"use client";

import { useState } from "react";
import { ArrowDown, ArrowUp, Copy, Plus, Trash2 } from "lucide-react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import type { FormField, FormTemplate } from "@/lib/types";
import { Modal, StateMessage } from "./ui";
import { PlanNotice } from "./plan-notice";

/** Asetukset > Lomakepohjat: the company's own forms, made from scratch or from a built-in one. */

const TYPES: [FormField["type"], string][] = [
  ["text", "Lyhyt teksti"], ["textarea", "Pitkä teksti"], ["number", "Luku"], ["yesno", "Kyllä / ei"], ["choice", "Valinta"],
  ["date", "Päivämäärä"], ["photo", "Kuvat"], ["signature", "Allekirjoitus"], ["heading", "Väliotsikko"],
];
const INDUSTRY: Record<string, string> = { OMA: "Oma", LVI: "LVI", SAHKO: "Sähkö", RAKENNUS: "Rakentaminen", KIINTEISTO: "Kiinteistöhuolto", YLEINEN: "Yleinen" };

type Draft = { id: number | null; name: string; description: string; fields: (FormField & { optionsText?: string })[] };

export function FormTemplatesView({ canEdit }: { canEdit: boolean }) {
  const templates = useData<FormTemplate[]>("/form-templates");
  const [draft, setDraft] = useState<Draft | null>(null);
  const [error, setError] = useState("");

  function edit(template: FormTemplate | null, copy = false) {
    setError("");
    setDraft({
      id: template && !template.builtIn && !copy ? Number(template.key.slice(8)) : null,
      name: template ? (copy ? `${template.name} (oma)` : template.name) : "",
      description: template?.description ?? "",
      fields: template ? template.fields.map((field) => ({ ...field, optionsText: (field.options ?? []).join(", ") })) : [{ key: "", type: "text", label: "", required: false }],
    });
  }

  return (
    <div className="page-content">
      <div className="welcome-row">
        <div>
          <p className="eyebrow">Asetukset</p>
          <h1>Lomakepohjat</h1>
          <PlanNotice feature="OWN_FORMS" />
          <p className="subheading">Pöytäkirjat ja raportit, jotka täytetään töillä. Valmiit pohjat voi kopioida omiksi ja muokata.</p>
        </div>
        {canEdit && <div className="quick-create"><button className="primary-button" type="button" onClick={() => edit(null)}><Plus size={16} aria-hidden="true" /> Uusi lomakepohja</button></div>}
      </div>
      <StateMessage loading={templates.loading && !templates.data} error={templates.error || error} onRetry={() => void templates.reload()} />
      <div className="module-list panel">
        {(templates.data ?? []).map((template) => (
          <div className="module-row template-row" key={template.key}>
            <div><b>{template.name}</b><span>{INDUSTRY[template.industry] ?? template.industry} · {template.fields.filter((field) => field.type !== "heading").length} kenttää{template.description ? ` · ${template.description}` : ""}</span></div>
            {canEdit && (template.builtIn
              ? <button className="ghost-button" type="button" onClick={() => edit(template, true)}><Copy size={15} aria-hidden="true" /> Kopioi omaksi</button>
              : <div className="hub-actions">
                  <button className="ghost-button" type="button" onClick={() => edit(template)}>Muokkaa</button>
                  <button className="icon-button" type="button" aria-label={`Poista ${template.name} käytöstä`} onClick={() => {
                    if (!window.confirm(`Poistetaanko ${template.name} käytöstä? Jo täytetyt lomakkeet säilyvät.`)) return;
                    request("DELETE", `/form-templates/${template.key.slice(8)}`).then(() => templates.reload(), (failure) => setError(failure instanceof Error ? failure.message : "Poisto epäonnistui"));
                  }}><Trash2 size={16} aria-hidden="true" /></button>
                </div>)}
          </div>
        ))}
      </div>
      {draft && <TemplateEditor draft={draft} onClose={() => setDraft(null)} onSaved={() => { setDraft(null); void templates.reload(); }} />}
    </div>
  );
}

function TemplateEditor({ draft: initial, onClose, onSaved }: { draft: Draft; onClose: () => void; onSaved: () => void }) {
  const [draft, setDraft] = useState(initial);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const setField = (index: number, patch: Partial<Draft["fields"][number]>) =>
    setDraft((current) => ({ ...current, fields: current.fields.map((field, at) => (at === index ? { ...field, ...patch } : field)) }));
  const move = (index: number, by: number) => setDraft((current) => {
    const fields = [...current.fields];
    const [item] = fields.splice(index, 1);
    fields.splice(Math.max(0, Math.min(fields.length, index + by)), 0, item);
    return { ...current, fields };
  });

  async function save() {
    setSaving(true);
    setError("");
    const body = {
      name: draft.name, description: draft.description,
      fields: draft.fields.map(({ optionsText, ...field }) => ({
        ...field, key: field.key || "",
        options: field.type === "choice" ? (optionsText ?? "").split(",").map((option) => option.trim()).filter(Boolean) : null,
        unit: field.type === "number" ? field.unit || null : null,
      })),
    };
    try {
      await request(draft.id === null ? "POST" : "PUT", draft.id === null ? "/form-templates" : `/form-templates/${draft.id}`, body);
      onSaved();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal title={draft.id === null ? "Uusi lomakepohja" : "Muokkaa lomakepohjaa"} kicker="Lomakepohjat" onClose={onClose}>
      <div className="template-editor">
        <label>Nimi<input value={draft.name} maxLength={120} onChange={(event) => setDraft({ ...draft, name: event.target.value })} /></label>
        <label>Kuvaus<input value={draft.description} maxLength={500} onChange={(event) => setDraft({ ...draft, description: event.target.value })} /></label>
        <h3>Kentät</h3>
        <ol className="field-editor">
          {draft.fields.map((field, index) => (
            <li key={index}>
              <div className="field-editor-row">
                <label className="grow">Kentän nimi<input value={field.label} maxLength={200} onChange={(event) => setField(index, { label: event.target.value })} /></label>
                <label>Tyyppi<select value={field.type} onChange={(event) => setField(index, { type: event.target.value as FormField["type"] })}>{TYPES.map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select></label>
              </div>
              <div className="field-editor-row">
                {field.type === "number" && <label>Yksikkö<input value={field.unit ?? ""} maxLength={20} onChange={(event) => setField(index, { unit: event.target.value })} placeholder="esim. bar" /></label>}
                {field.type === "choice" && <label className="grow">Vaihtoehdot (pilkulla erotettuna)<input value={field.optionsText ?? ""} onChange={(event) => setField(index, { optionsText: event.target.value })} /></label>}
                {field.type !== "heading" && <label className="check-inline"><input type="checkbox" checked={field.required} onChange={(event) => setField(index, { required: event.target.checked })} /> Pakollinen</label>}
                <span className="field-editor-tools">
                  <button className="icon-button small" type="button" aria-label={`Siirrä ylös: ${field.label || "kenttä"}`} disabled={index === 0} onClick={() => move(index, -1)}><ArrowUp size={14} aria-hidden="true" /></button>
                  <button className="icon-button small" type="button" aria-label={`Siirrä alas: ${field.label || "kenttä"}`} disabled={index === draft.fields.length - 1} onClick={() => move(index, 1)}><ArrowDown size={14} aria-hidden="true" /></button>
                  <button className="icon-button small" type="button" aria-label={`Poista kenttä ${field.label}`} onClick={() => setDraft({ ...draft, fields: draft.fields.filter((_, at) => at !== index) })}><Trash2 size={14} aria-hidden="true" /></button>
                </span>
              </div>
            </li>
          ))}
        </ol>
        <button className="ghost-button" type="button" onClick={() => setDraft({ ...draft, fields: [...draft.fields, { key: "", type: "text", label: "", required: false }] })}><Plus size={15} aria-hidden="true" /> Lisää kenttä</button>
        {error && <p className="form-error" role="alert">{error}</p>}
        <div className="modal-actions">
          <button className="ghost-button" type="button" onClick={onClose}>Peruuta</button>
          <button className="primary-button" type="button" disabled={saving} onClick={() => void save()}>{saving ? "Tallennetaan…" : "Tallenna"}</button>
        </div>
      </div>
    </Modal>
  );
}
