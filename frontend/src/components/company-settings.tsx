"use client";

import { FormEvent, useState } from "react";
import { request } from "@/lib/api";
import type { CompanySettings } from "@/lib/company-settings";
import { useData } from "@/lib/use-data";
import { Field, StateMessage } from "./ui";

const lines = (text: string) => text.split("\n").map((v) => v.trim()).filter(Boolean);

/** Asetukset: invoicing defaults, second account, trade names and the payment reminder text (owner edits). */
export function InvoicingSettings({ canEdit }: { canEdit: boolean }) {
  const settings = useData<CompanySettings>("/company/settings");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const s = settings.data;

  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!s) return;
    const data = new FormData(event.currentTarget);
    const text = (k: string) => String(data.get(k) ?? "").trim();
    const num = (k: string) => Number(text(k).replace(",", ".") || 0);
    const next: CompanySettings = { ...s, invoicing: {
      secondIban: text("secondIban") || null, secondBic: text("secondBic") || null, website: text("website") || null,
      lateInterest: num("lateInterest"), purchaseMarginPercent: num("purchaseMarginPercent"), hideProductCodes: data.get("hideProductCodes") === "on",
      reminderText: text("reminderText"), tradeNames: lines(String(data.get("tradeNames") ?? "")),
    } };
    setBusy(true);
    setError("");
    setNotice("");
    request<CompanySettings>("PUT", "/admin/company/settings", next)
      .then(() => { setNotice("Laskutusasetukset tallennettu."); return settings.reload(); })
      .catch((failure) => setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui"))
      .finally(() => setBusy(false));
  }

  return (
    <section className="panel" aria-labelledby="invoicing-settings">
      <h2 id="invoicing-settings">Laskutusasetukset</h2>
      <StateMessage loading={settings.loading && !s} error={settings.error} onRetry={() => void settings.reload()} />
      {s && (
        <form className="settings-form" key={JSON.stringify(s.invoicing)} onSubmit={save}>
          <fieldset disabled={!canEdit} className="form-section">
            <legend>Tilit ja yhteystiedot laskulla</legend>
            <div className="form-row">
              <Field label="Tilinumero 2 (IBAN)"><input name="secondIban" defaultValue={s.invoicing.secondIban ?? ""} /></Field>
              <Field label="BIC 2"><input name="secondBic" defaultValue={s.invoicing.secondBic ?? ""} /></Field>
            </div>
            <Field label="Kotisivut"><input name="website" defaultValue={s.invoicing.website ?? ""} placeholder="https://www.yritys.fi" /></Field>
          </fieldset>
          <fieldset disabled={!canEdit} className="form-section">
            <legend>Oletukset</legend>
            <div className="form-row">
              <Field label="Viivästyskorko (%)"><input name="lateInterest" inputMode="decimal" defaultValue={String(s.invoicing.lateInterest).replace(".", ",")} /></Field>
              <Field label="Ostolaskujen oletuskate (%)"><input name="purchaseMarginPercent" inputMode="decimal" defaultValue={String(s.invoicing.purchaseMarginPercent).replace(".", ",")} /></Field>
            </div>
            <p className="hint">Kate lisätään asiakkaalta laskutettavaan ostolaskuun, kun työllä tai asiakkaalla ei ole omaa katetta.</p>
            <label className="check"><input type="checkbox" name="hideProductCodes" defaultChecked={s.invoicing.hideProductCodes} /> Piilota tuotekoodit laskulta</label>
          </fieldset>
          <fieldset disabled={!canEdit} className="form-section">
            <legend>Aputoiminimet</legend>
            <Field label="Yksi nimi riville"><textarea name="tradeNames" rows={3} defaultValue={s.invoicing.tradeNames.join("\n")} /></Field>
            <p className="hint">Laskuluonnoksella voi valita aputoiminimen. Laskulla näkyy aputoiminimi ja yrityksen oma nimi.</p>
          </fieldset>
          <fieldset disabled={!canEdit} className="form-section">
            <legend>Maksumuistutus</legend>
            <Field label="Muistutuksen teksti"><textarea name="reminderText" rows={3} maxLength={2000} defaultValue={s.invoicing.reminderText} /></Field>
            <p className="hint">Erääntyneen laskun voi muistuttaa Laskut-sivulta. Viestiin lisätään laskun numero, summa, viite ja tilinumero.</p>
          </fieldset>
          {canEdit ? <button type="submit" className="primary-button" disabled={busy}>Tallenna laskutusasetukset</button> : <p className="hint">Asetuksia muuttaa yrityksen omistaja.</p>}
          {notice && <p className="hint" role="status">{notice}</p>}
          {error && <p className="form-error" role="alert">{error}</p>}
        </form>
      )}
    </section>
  );
}
