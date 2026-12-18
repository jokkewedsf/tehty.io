"use client";

import { useState } from "react";
import { Plus, Trash2 } from "lucide-react";
import type { Project, WorkType } from "@/lib/types";
import type { Technician } from "@/lib/schedule";
import { Field } from "./ui";

/** "Oskarintie 4, 90440 Kempele" → street, postal code and town for the form; anything else stays as the street. */
export function splitAddress(value: string | null | undefined): { street: string; postalCode: string; city: string } {
  const match = /^(.*?),\s*(\d{5})\s+(.+)$/.exec((value ?? "").trim());
  return match ? { street: match[1], postalCode: match[2], city: match[3] } : { street: value ?? "", postalCode: "", city: "" };
}

export function joinAddress(street: string, postalCode: string, city: string): string {
  const town = [postalCode.trim(), city.trim()].filter(Boolean).join(" ");
  return [street.trim(), town].filter(Boolean).join(", ");
}

type Props = {
  project: Project;
  workTypes: WorkType[];
  people: Technician[];
  divisions: string[];
  categories: { name: string }[];
  isOffice: boolean;
  codes: { name: string; value: string }[];
  onCodes: (codes: { name: string; value: string }[]) => void;
};

/**
 * Muokkaa työtä, in the sections of Jobi's project form: basics, invoicing, work types, description,
 * tracking codes, project management, site address and on-site contact. Office-only parts (value,
 * billing basis, references, margin) are left out for field workers.
 */
export function JobEditFields({ project, workTypes, people, divisions, categories, isOffice, codes, onCodes }: Props) {
  const d = project.details;
  const address = splitAddress(project.siteAddress);
  const allowed = d?.allowedWorkTypes ?? [];
  const [limitTypes, setLimitTypes] = useState(allowed.length > 0);
  return (
    <>
      <Field label="Työn nimi"><input name="name" required defaultValue={project.name} /></Field>
      <div className="form-row">
        <Field label="Asiakas"><input name="clientName" required defaultValue={project.clientName} /></Field>
        <Field label="Tila">
          <select name="status" defaultValue={project.status}>
            <option value="LEAD">Liidi</option><option value="PLANNING">Suunnittelu</option><option value="ACTIVE">Aktiivinen</option>
            <option value="ON_HOLD">Pidossa</option><option value="COMPLETED">Valmis</option><option value="CANCELLED">Peruttu</option>
          </select>
        </Field>
      </div>
      <div className="form-row">
        <Field label="Projektinumero (oma tai asiakkaan)"><input name="projectNumber" maxLength={60} defaultValue={d?.projectNumber ?? ""} placeholder={project.code} /></Field>
        <Field label="Toimitusaika"><input name="deliveryDate" type="date" defaultValue={d?.deliveryDate ?? ""} /></Field>
      </div>
      <div className="form-row">
        <Field label="Alkaa"><input name="startDate" type="date" defaultValue={project.startDate} /></Field>
        <Field label="Päättyy"><input name="endDate" type="date" defaultValue={project.endDate} /></Field>
        <Field label="Eteneminen %"><input name="progress" type="number" min="0" max="100" defaultValue={project.progressPercent} /></Field>
      </div>
      {(divisions.length > 0 || categories.length > 0) && (
        <div className="form-row">
          {divisions.length > 0 && <Field label="Toimiala"><select name="division" defaultValue={project.division ?? ""}><option value="">–</option>{divisions.map((v) => <option key={v} value={v}>{v}</option>)}</select></Field>}
          {categories.length > 0 && <Field label="Luokka"><select name="category" defaultValue={project.category ?? ""}><option value="">–</option>{categories.map((c) => <option key={c.name} value={c.name}>{c.name}</option>)}</select></Field>}
        </div>
      )}
      <Field label="Kuvaus"><textarea name="description" rows={3} maxLength={2000} defaultValue={project.description ?? ""} /></Field>

      {isOffice && (
        <fieldset className="form-section">
          <legend>Laskutus</legend>
          <div className="form-row">
            <Field label="Arvo (€, alv 0 %)"><input name="contractValue" inputMode="decimal" defaultValue={d?.contractValue ?? ""} placeholder="esim. 15000" /></Field>
            <Field label="Kustannusbudjetti (€)"><input name="budget" inputMode="decimal" defaultValue={project.budget} /></Field>
          </div>
          <div className="form-row">
            <Field label="Laskutusperuste">
              <select name="billingMode" defaultValue={project.billingMode ?? "TIME_AND_MATERIAL"}>
                <option value="TIME_AND_MATERIAL">Laskutustyö (tunnit ja tarvikkeet)</option><option value="FIXED_PRICE">Urakka (maksuerät)</option>
              </select>
            </Field>
            <Field label="Laskutusviite (ostajan viite laskulle)"><input name="buyerReference" maxLength={70} defaultValue={d?.buyerReference ?? ""} /></Field>
          </div>
          <div className="form-row">
            <Field label="Ostolaskuviite (toimittajat merkitsevät laskuun)"><input name="purchaseReference" maxLength={70} defaultValue={d?.purchaseReference ?? ""} placeholder={project.code} /></Field>
          </div>
          <div className="form-row">
            <Field label="Ostolaskujen kate %"><input name="purchaseMarginPercent" inputMode="decimal" defaultValue={d?.purchaseMarginPercent ?? ""} placeholder="Asiakkaan tai yrityksen oletus" /></Field>
            <Field label="Katteen laskentatapa">
              <select name="marginMethod" defaultValue={d?.marginMethod ?? "MARKUP"}>
                <option value="MARKUP">Lisä ostohintaan</option><option value="MARGIN">Kate myyntihinnasta</option>
              </select>
            </Field>
          </div>
          <p className="hint">Verkko-ostolasku, jossa on ostolaskuviite tai työn numero {project.code}, kohdistuu tälle työlle automaattisesti.</p>
        </fieldset>
      )}

      <fieldset className="form-section">
        <legend>Työlajien rajaus</legend>
        <label className="check"><input type="checkbox" checked={limitTypes} onChange={(e) => setLimitTypes(e.target.checked)} /> Tunteja saa kirjata vain valituille työlajeille</label>
        {limitTypes && (
          <div className="check-grid">
            {workTypes.map((type) => (
              <label key={type.id} className="check"><input type="checkbox" name="allowedWorkType" value={type.id} defaultChecked={allowed.includes(type.id)} /> {type.name}</label>
            ))}
          </div>
        )}
      </fieldset>

      <fieldset className="form-section">
        <legend>Seurantakoodit / dimensiot</legend>
        {codes.map((code, index) => (
          <div className="form-row code-row" key={index}>
            <label>Nimi<input value={code.name} maxLength={40} placeholder="esim. Kustannuspaikka" onChange={(e) => onCodes(codes.map((c, i) => (i === index ? { ...c, name: e.target.value } : c)))} /></label>
            <label>Arvo<input value={code.value} maxLength={60} placeholder="esim. 120" onChange={(e) => onCodes(codes.map((c, i) => (i === index ? { ...c, value: e.target.value } : c)))} /></label>
            <button type="button" className="icon-button" aria-label={`Poista seurantakoodi ${code.name}`} onClick={() => onCodes(codes.filter((_, i) => i !== index))}><Trash2 size={16} /></button>
          </div>
        ))}
        {codes.length < 10 && <button type="button" className="ghost-button small-button" onClick={() => onCodes([...codes, { name: "", value: "" }])}><Plus size={15} aria-hidden="true" /> Lisää seurantakoodi</button>}
      </fieldset>

      <fieldset className="form-section">
        <legend>Projektinjohto</legend>
        <div className="form-row">
          <Field label="Työnjohtaja">
            <select name="foremanId" defaultValue={d?.foremanId ?? ""}><option value="">–</option>{people.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}</select>
          </Field>
          <Field label="Projektipäällikkö">
            <select name="projectManagerId" defaultValue={d?.projectManagerId ?? ""}><option value="">–</option>{people.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}</select>
          </Field>
        </div>
      </fieldset>

      <fieldset className="form-section">
        <legend>Toimitusosoite (työmaa)</legend>
        <Field label="Lähiosoite"><input name="siteStreet" defaultValue={address.street} /></Field>
        <div className="form-row">
          <Field label="Postinumero"><input name="sitePostalCode" inputMode="numeric" maxLength={10} defaultValue={address.postalCode} /></Field>
          <Field label="Postitoimipaikka"><input name="siteCity" defaultValue={address.city} /></Field>
        </div>
      </fieldset>

      <fieldset className="form-section">
        <legend>Yhteystiedot työmaalla</legend>
        <div className="form-row">
          <Field label="Puhelin"><input name="contactPhone" type="tel" maxLength={40} defaultValue={d?.contactPhone ?? ""} /></Field>
          <Field label="Sähköposti"><input name="contactEmail" type="email" maxLength={200} defaultValue={d?.contactEmail ?? ""} /></Field>
        </div>
        <p className="hint">Yhteyshenkilöt lisätään työn Tiedot-näkymän Yhteyshenkilöt-kortissa.</p>
      </fieldset>
    </>
  );
}

/** The request body from the job form; empty fields clear the job's own value. */
export function jobBody(form: FormData, codes: { name: string; value: string }[], isOffice: boolean) {
  const text = (name: string) => String(form.get(name) ?? "").trim();
  const number = (name: string) => {
    const v = text(name).replace(/\s/g, "").replace(",", ".");
    return v ? Number(v) : -1;
  };
  const id = (name: string) => (text(name) ? Number(text(name)) : 0);
  const limited = form.getAll("allowedWorkType").map(Number);
  return {
    name: text("name"), clientName: text("clientName"), status: text("status"), description: text("description"),
    siteAddress: joinAddress(text("siteStreet"), text("sitePostalCode"), text("siteCity")),
    progressPercent: Number(text("progress") || 0), startDate: text("startDate") || null, endDate: text("endDate") || null,
    division: form.has("division") ? text("division") : null, category: form.has("category") ? text("category") : null,
    ...(isOffice ? { budget: Number(text("budget").replace(",", ".") || 0) } : {}),
    details: {
      projectNumber: text("projectNumber"), deliveryDate: text("deliveryDate") || "1900-01-01",
      allowedWorkTypes: limited, trackingCodes: codes.filter((c) => c.name.trim() || c.value.trim()),
      projectManagerId: id("projectManagerId"), foremanId: id("foremanId"),
      contactPhone: text("contactPhone"), contactEmail: text("contactEmail"),
      ...(isOffice ? {
        contractValue: number("contractValue"), buyerReference: text("buyerReference"), purchaseReference: text("purchaseReference"),
        purchaseMarginPercent: number("purchaseMarginPercent"), marginMethod: text("marginMethod") || "MARKUP",
      } : {}),
    },
  };
}
