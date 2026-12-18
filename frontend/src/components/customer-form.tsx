"use client";

import { MouseEvent, useState } from "react";
import { AtSign, Search } from "lucide-react";
import { currentSession, request } from "@/lib/api";
import type { Customer } from "@/lib/types";
import { Field } from "./ui";
import { CustomerContactsEditor } from "./customer-contacts";

/** The customer card's fields (inside the customer Editor), with "Hae yrityksen tiedot" by Y-tunnus. */
export function CustomerFields({ draft, canLookup }: { draft: Customer | null; canLookup: boolean }) {
  const [looking, setLooking] = useState(false);
  const [note, setNote] = useState("");
  const [sameDelivery, setSameDelivery] = useState(!draft?.deliveryAddress);
  const b = draft?.billing;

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
        <legend>Yhteyshenkilöt</legend>
        {draft ? <CustomerContactsEditor customerId={draft.id} /> : <p className="hint">Lisää yhteyshenkilöt, kun asiakas on tallennettu.</p>}
      </fieldset>

      <fieldset className="form-section">
        <legend>Laskutusosoite</legend>
        <Field label="Osoitteen tarkenne (esim. c/o tai osasto)"><input name="billingAttention" maxLength={120} defaultValue={b?.billingAttention ?? ""} /></Field>
        <Field label="Lähiosoite"><input name="address" defaultValue={draft?.address ?? ""} autoComplete="street-address" /></Field>
        <Field label="Lähiosoite (lisätiedot)"><input name="billingAddress2" maxLength={200} defaultValue={b?.billingAddress2 ?? ""} /></Field>
        <div className="form-row">
          <Field label="Postinumero"><input name="postalCode" inputMode="numeric" defaultValue={draft?.postalCode ?? ""} /></Field>
          <Field label="Postitoimipaikka"><input name="city" defaultValue={draft?.city ?? ""} /></Field>
          <Field label="Maa"><CountrySelect name="country" value={draft?.country} /></Field>
        </div>
      </fieldset>

      <fieldset className="form-section">
        <legend>Toimitusosoite (työmaa)</legend>
        <label className="check"><input type="checkbox" checked={sameDelivery} onChange={(e) => setSameDelivery(e.target.checked)} /> Toimitusosoite on sama kuin laskutusosoite</label>
        {!sameDelivery && <>
          <Field label="Osoitteen tarkenne"><input name="deliveryAttention" maxLength={120} defaultValue={b?.deliveryAttention ?? ""} /></Field>
          <Field label="Lähiosoite"><input name="deliveryAddress" defaultValue={draft?.deliveryAddress ?? ""} /></Field>
          <Field label="Lähiosoite (lisätiedot)"><input name="deliveryAddress2" maxLength={200} defaultValue={b?.deliveryAddress2 ?? ""} /></Field>
          <div className="form-row">
            <Field label="Postinumero"><input name="deliveryPostalCode" inputMode="numeric" defaultValue={draft?.deliveryPostalCode ?? ""} /></Field>
            <Field label="Postitoimipaikka"><input name="deliveryCity" defaultValue={draft?.deliveryCity ?? ""} /></Field>
            <Field label="Maa"><CountrySelect name="deliveryCountry" value={b?.deliveryCountry} /></Field>
          </div>
        </>}
      </fieldset>

      <details className="form-details" open={Boolean(draft?.einvoiceAddress || b?.invoiceEmail || b?.accountingId)}>
        <summary>Sähköinen laskutus</summary>
        <Field label="Laskutussähköposti (jos eri kuin yllä)"><input name="invoiceEmail" type="email" maxLength={200} defaultValue={b?.invoiceEmail ?? ""} /></Field>
        <div className="form-row">
          <Field label="Verkkolaskuosoite (OVT)"><input name="einvoiceAddress" defaultValue={draft?.einvoiceAddress ?? ""} placeholder="003712345678" /></Field>
          <Field label="Operaattoritunnus"><input name="einvoiceOperator" defaultValue={draft?.einvoiceOperator ?? ""} placeholder="E204503" /></Field>
        </div>
        <div className="form-row">
          <Field label="Välittäjä">
            <input name="einvoiceOperatorName" list="einvoice-operators" maxLength={100} defaultValue={b?.einvoiceOperatorName ?? ""} />
          </Field>
          <Field label="Kirjanpitojärjestelmän tunniste"><input name="accountingId" maxLength={60} defaultValue={b?.accountingId ?? ""} /></Field>
        </div>
        <Field label="Organisaatiotunnus"><input name="organisationId" maxLength={60} defaultValue={b?.organisationId ?? ""} /></Field>
        <datalist id="einvoice-operators">
          {["Apix Messaging", "Basware", "CGI", "Maventa", "Pagero", "Ropo Capital", "Tietoevry", "Netvisor", "Procountor"].map((name) => <option key={name} value={name} />)}
        </datalist>
        <button type="button" className="ghost-button small-button" onClick={(e) => suggestOvt(e.currentTarget.form)}><AtSign size={15} aria-hidden="true" /> Ehdota OVT Y-tunnuksesta</button>
        <p className="hint">Yrityksen OVT on yleensä 0037 ja Y-tunnus ilman väliviivaa. Tarkista osoite ja operaattori asiakkaalta tai verkkolaskuosoitteiston palvelusta.</p>
      </details>

      <details className="form-details" open={Boolean(b?.vatMode || draft?.invoiceDelivery || draft?.paymentTermDays != null)}>
        <summary>Laskutusasetukset</summary>
        <div className="form-row">
          <Field label="Lähetystapa">
            <select name="invoiceDelivery" defaultValue={draft?.invoiceDelivery ?? ""}>
              <option value="">Yrityksen oletus</option><option value="EMAIL">Sähköposti</option><option value="EINVOICE">Verkkolasku</option><option value="PAPER">Paperilasku</option>
            </select>
          </Field>
          <Field label="ALV">
            <select name="vatMode" defaultValue={b?.vatMode ?? ""}>
              <option value="">Normaali (25,5 %)</option><option value="REVERSE_CHARGE">Käännetty verovelvollisuus (rakentamispalvelut)</option>
            </select>
          </Field>
        </div>
        <div className="form-row">
          <Field label="Maksuehto (päivää)"><input name="paymentTermDays" inputMode="numeric" defaultValue={draft?.paymentTermDays ?? ""} placeholder="Yrityksen oletus" /></Field>
          <Field label="Oletuskieli">
            <select name="invoiceLanguage" defaultValue={draft?.invoiceLanguage ?? ""}>
              <option value="">Suomi (oletus)</option><option value="sv">Ruotsi</option><option value="en">Englanti</option>
            </select>
          </Field>
        </div>
        <div className="form-row">
          <Field label="Yksikköhintojen verollisuus">
            <select name="unitPricesWithVat" defaultValue={b?.unitPricesWithVat ? "true" : "false"}>
              <option value="false">Verottomat yksikköhinnat</option><option value="true">Verolliset yksikköhinnat</option>
            </select>
          </Field>
          <Field label="Laskurivien hinnanmuutokset">
            <select name="priceAdjustment" defaultValue={b?.priceAdjustment ?? "DISCOUNT"}>
              <option value="DISCOUNT">Alennus</option><option value="SURCHARGE">Lisähinta</option>
            </select>
          </Field>
        </div>
        <div className="form-row">
          <Field label="Toimitustapa"><input name="deliveryMethod" list="delivery-methods" maxLength={60} defaultValue={b?.deliveryMethod ?? ""} /></Field>
          <Field label="Toimitusehto"><input name="deliveryTerms" list="delivery-terms" maxLength={60} defaultValue={b?.deliveryTerms ?? ""} /></Field>
        </div>
        <datalist id="delivery-methods">{["Nouto", "Toimitus työmaalle", "Posti", "Rahti", "Asennettuna"].map((v) => <option key={v} value={v} />)}</datalist>
        <datalist id="delivery-terms">{["Vapaasti varastosta", "Vapaasti työmaalla", "Toimitus sisältyy hintaan"].map((v) => <option key={v} value={v} />)}</datalist>
        <div className="form-row">
          <Field label="Ostolaskujen kate %"><input name="purchaseMarginPercent" inputMode="decimal" defaultValue={draft?.purchaseMarginPercent ?? ""} placeholder="Yrityksen oletus" /></Field>
          <Field label="Ostolaskujen katteen laskentatapa">
            <select name="marginMethod" defaultValue={b?.marginMethod ?? "MARKUP"}>
              <option value="MARKUP">Lisä ostohintaan (20 % → 100 € = 120 €)</option><option value="MARGIN">Kate myyntihinnasta (20 % → 100 € = 125 €)</option>
            </select>
          </Field>
        </div>
        <p className="hint">Tyhjä kenttä käyttää yrityksen oletusta. Työn oma kate menee asiakkaan katteen edelle. Asiakkaan omat hinnat ja alennukset asetetaan asiakaskortin Hinnoittelu-osiossa.</p>
      </details>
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
    country: text("country"),
    billing: {
      billingAttention: text("billingAttention"), billingAddress2: text("billingAddress2"),
      deliveryAttention: delivery ? text("deliveryAttention") : "", deliveryAddress2: delivery ? text("deliveryAddress2") : "",
      deliveryCountry: delivery ? text("deliveryCountry") : "",
      invoiceEmail: text("invoiceEmail"), einvoiceOperatorName: text("einvoiceOperatorName"), accountingId: text("accountingId"), organisationId: text("organisationId"),
      vatMode: text("vatMode") || "NORMAL", unitPricesWithVat: text("unitPricesWithVat") === "true", priceAdjustment: text("priceAdjustment") || "DISCOUNT",
      deliveryMethod: text("deliveryMethod"), deliveryTerms: text("deliveryTerms"), marginMethod: text("marginMethod") || "MARKUP",
    },
  };
}

const COUNTRIES: [string, string][] = [["FI", "Suomi"], ["SE", "Ruotsi"], ["EE", "Viro"], ["NO", "Norja"], ["DK", "Tanska"], ["DE", "Saksa"], ["LV", "Latvia"], ["LT", "Liettua"], ["PL", "Puola"]];

function CountrySelect({ name, value }: { name: string; value?: string | null }) {
  const known = COUNTRIES.some(([code]) => code === value);
  return (
    <select name={name} defaultValue={value ?? "FI"}>
      {COUNTRIES.map(([code, label]) => <option key={code} value={code}>{label}</option>)}
      {value && !known && <option value={value}>{value}</option>}
    </select>
  );
}

/** Fills the OVT from the Y-tunnus (0037 + digits) when the field is empty. */
function suggestOvt(form: HTMLFormElement | null) {
  if (!form) return;
  const id = (form.elements.namedItem("businessId") as HTMLInputElement | null)?.value.replace(/\D/g, "") ?? "";
  const ovt = form.elements.namedItem("einvoiceAddress") as HTMLInputElement | null;
  if (ovt && id.length === 8 && !ovt.value.trim()) ovt.value = `0037${id}`;
}
