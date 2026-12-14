"use client";

import { MouseEvent, useState } from "react";
import { Search } from "lucide-react";
import { currentSession, request } from "@/lib/api";
import type { Customer } from "@/lib/types";
import { Field } from "./ui";

/** The customer card's fields (inside the customer Editor), with "Hae yrityksen tiedot" by Y-tunnus. */
export function CustomerFields({ draft, canLookup }: { draft: Customer | null; canLookup: boolean }) {
  const [looking, setLooking] = useState(false);
  const [note, setNote] = useState("");
  const [sameDelivery, setSameDelivery] = useState(!draft?.deliveryAddress);

  async function lookup(event: MouseEvent<HTMLButtonElement>) {
    const form = event.currentTarget.form;
    if (!form) return;
    const field = (name: string) => form.elements.namedItem(name) as HTMLInputElement | null;
    const id = field("businessId")?.value.trim() ?? "";
    setNote("");
    setLooking(true);
    try {
      const found = await request<{ name: string | null; address: string | null; postalCode: string | null; city: string | null }>(
        "GET", `/customers/lookup?businessId=${encodeURIComponent(id)}`);
      for (const [name, value] of [["name", found.name], ["address", found.address], ["postalCode", found.postalCode], ["city", found.city]] as const) {
        const input = field(name);
        if (input && value) input.value = value;
      }
      const type = form.elements.namedItem("type") as HTMLSelectElement | null;
      if (type) type.value = "COMPANY";
      setNote("Tiedot haettu kaupparekisteristä. Tarkista ja tallenna.");
    } catch (failure) {
      setNote(failure instanceof Error ? failure.message : "Haku epäonnistui");
    } finally {
      setLooking(false);
    }
  }

  return (
    <>
      <div className="form-row lookup-row">
        <Field label="Y-tunnus"><input name="businessId" defaultValue={draft?.businessId ?? ""} placeholder="1234567-8" /></Field>
        {canLookup && <button type="button" className="ghost-button" disabled={looking} onClick={(e) => void lookup(e)}><Search size={16} aria-hidden="true" /> Hae yrityksen tiedot</button>}
      </div>
      {note && <p className="hint" role="status">{note}</p>}
      {currentSession()?.mode !== "api" && <p className="hint">Demossa haku löytää esimerkkiyritykset 0112038-9, 2481563-4 ja 1234567-1.</p>}
      <Field label="Nimi"><input name="name" required defaultValue={draft?.name ?? ""} /></Field>
      <div className="form-row">
        <Field label="Tyyppi"><select name="type" defaultValue={draft?.type ?? "COMPANY"}><option value="COMPANY">Yritys</option><option value="PRIVATE">Yksityinen</option></select></Field>
        <Field label="Puhelin"><input name="phone" type="tel" defaultValue={draft?.phone ?? ""} /></Field>
      </div>
      <Field label="Sähköposti"><input name="email" type="email" defaultValue={draft?.email ?? ""} /></Field>

      <fieldset className="form-section">
        <legend>Laskutusosoite</legend>
        <Field label="Lähiosoite"><input name="address" defaultValue={draft?.address ?? ""} autoComplete="street-address" /></Field>
        <div className="form-row">
          <Field label="Postinumero"><input name="postalCode" inputMode="numeric" defaultValue={draft?.postalCode ?? ""} /></Field>
          <Field label="Postitoimipaikka"><input name="city" defaultValue={draft?.city ?? ""} /></Field>
        </div>
      </fieldset>

      <fieldset className="form-section">
        <legend>Toimitusosoite (työmaa)</legend>
        <label className="check"><input type="checkbox" checked={sameDelivery} onChange={(e) => setSameDelivery(e.target.checked)} /> Sama kuin laskutusosoite</label>
        {!sameDelivery && <>
          <Field label="Lähiosoite"><input name="deliveryAddress" defaultValue={draft?.deliveryAddress ?? ""} /></Field>
          <div className="form-row">
            <Field label="Postinumero"><input name="deliveryPostalCode" inputMode="numeric" defaultValue={draft?.deliveryPostalCode ?? ""} /></Field>
            <Field label="Postitoimipaikka"><input name="deliveryCity" defaultValue={draft?.deliveryCity ?? ""} /></Field>
          </div>
        </>}
      </fieldset>

      <fieldset className="form-section">
        <legend>Sähköinen laskutus</legend>
        <div className="form-row">
          <Field label="Verkkolaskuosoite (OVT)"><input name="einvoiceAddress" defaultValue={draft?.einvoiceAddress ?? ""} placeholder="003712345678" /></Field>
          <Field label="Välittäjän tunnus"><input name="einvoiceOperator" defaultValue={draft?.einvoiceOperator ?? ""} placeholder="E204503" /></Field>
        </div>
      </fieldset>

      <fieldset className="form-section">
        <legend>Laskutusasetukset</legend>
        <div className="form-row">
          <Field label="Lähetystapa">
            <select name="invoiceDelivery" defaultValue={draft?.invoiceDelivery ?? ""}>
              <option value="">Yrityksen oletus</option><option value="EMAIL">Sähköposti</option><option value="EINVOICE">Verkkolasku</option><option value="PAPER">Paperilasku</option>
            </select>
          </Field>
          <Field label="Maksuehto (päivää)"><input name="paymentTermDays" inputMode="numeric" defaultValue={draft?.paymentTermDays ?? ""} placeholder="Yrityksen oletus" /></Field>
        </div>
        <div className="form-row">
          <Field label="Laskun kieli">
            <select name="invoiceLanguage" defaultValue={draft?.invoiceLanguage ?? ""}>
              <option value="">Suomi (oletus)</option><option value="sv">Ruotsi</option><option value="en">Englanti</option>
            </select>
          </Field>
          <Field label="Ostolaskujen kate % (laskutettaessa asiakkaalta)"><input name="purchaseMarginPercent" inputMode="decimal" defaultValue={draft?.purchaseMarginPercent ?? ""} /></Field>
        </div>
        <p className="hint">Tyhjä kenttä käyttää yrityksen oletusta. Työn oma kate menee asiakkaan katteen edelle.</p>
      </fieldset>
      <Field label="Muistiinpanot"><textarea name="notes" rows={3} maxLength={2000} defaultValue={draft?.notes ?? ""} /></Field>
    </>
  );
}

/** The request body from the customer form; empty number fields clear the customer's own value. */
export function customerBody(form: FormData) {
  const text = (name: string) => String(form.get(name) ?? "");
  const number = (name: string, clear: number) => {
    const v = text(name).trim().replace(",", ".");
    return v ? Number(v) : clear;
  };
  const delivery = form.has("deliveryAddress");
  return {
    name: text("name"), email: text("email"), phone: text("phone"), city: text("city"), address: text("address"), businessId: text("businessId"),
    type: text("type") || "COMPANY", einvoiceAddress: text("einvoiceAddress"), einvoiceOperator: text("einvoiceOperator"),
    postalCode: text("postalCode"), deliveryAddress: delivery ? text("deliveryAddress") : "", deliveryPostalCode: delivery ? text("deliveryPostalCode") : "",
    deliveryCity: delivery ? text("deliveryCity") : "", invoiceDelivery: text("invoiceDelivery"), paymentTermDays: number("paymentTermDays", -1),
    invoiceLanguage: text("invoiceLanguage"), purchaseMarginPercent: number("purchaseMarginPercent", -1), notes: text("notes"),
  };
}
