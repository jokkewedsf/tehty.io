"use client";

import { useState, type FormEvent } from "react";
import { request } from "@/lib/api";
import type { CompanySettings } from "@/lib/company-settings";
import { todayIso } from "@/lib/money";
import { payPeriodOf, previousPayPeriod } from "@/lib/periods";
import { AGREEMENT_TEMPLATES, SUPPLEMENT_LABELS, templateName, type Agreement, type AgreementTemplate, type Supplement } from "@/lib/tes";
import { useData } from "@/lib/use-data";
import { Field, StateMessage } from "./ui";

const hours = (v: number) => (v ? `${v.toLocaleString("fi-FI", { maximumFractionDigits: 2 })} h` : "–");
const euro = (v: number) => (v ? v.toLocaleString("fi-FI", { style: "currency", currency: "EUR" }) : "–");
const date = (iso: string) => `${Number(iso.slice(8))}.${Number(iso.slice(5, 7))}.${iso.slice(0, 4)}`;

/** Asetukset > Työehtosopimus: pick an agreement, adjust its rules, payroll codes for each supplement. */
export function AgreementSettings({ canEdit }: { canEdit: boolean }) {
  const settings = useData<CompanySettings>("/company/settings");
  const [draft, setDraft] = useState<Agreement | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const s = settings.data;
  const a = draft ?? s?.agreement ?? null;
  const set = (change: Partial<Agreement>) => a && setDraft({ ...a, ...change });
  const num = (key: keyof Agreement) => ({
    value: String(a?.[key] ?? ""),
    onChange: (event: { currentTarget: HTMLInputElement }) => set({ [key]: Number(event.currentTarget.value.replace(",", ".")) || 0 } as Partial<Agreement>),
    inputMode: "decimal" as const,
  });
  const pick = (template: AgreementTemplate) => {
    if (!a) return;
    const chosen = AGREEMENT_TEMPLATES.find((t) => t.id === template);
    // A template fills in its rules; the payroll codes the company already set stay.
    setDraft(chosen ? { ...chosen.values, template, payrollCodes: a.payrollCodes } : { ...a, template });
  };

  function save(event: FormEvent) {
    event.preventDefault();
    if (!s || !a) return;
    setBusy(true);
    setError("");
    setNotice("");
    request<CompanySettings>("PUT", "/admin/company/settings", { ...s, agreement: a })
      .then(() => { setNotice("Työehtosopimus tallennettu."); setDraft(null); return settings.reload(); })
      .catch((failure) => setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui"))
      .finally(() => setBusy(false));
  }

  if (!s || !a) return <StateMessage loading={settings.loading} error={settings.error} onRetry={() => void settings.reload()} />;
  const inUse = a.template !== "NONE";
  return (
    <form className="stack" onSubmit={save}>
      <fieldset disabled={!canEdit} className="form-section">
        <legend>Työehtosopimus</legend>
        <p className="hint">Valitse alasi työehtosopimus. Kenttä laskee hyväksytyistä tunneista ylityöt, ilta-, yö-, lauantai- ja sunnuntailisät sekä lomapäiväkertymän. Lisät näkyvät Palkat-sivulla ja menevät palkka-aineistoon omina riveinään.</p>
        <div className="template-grid" role="radiogroup" aria-label="Sopimuspohja">
          <label className={`template-card${a.template === "NONE" ? " active" : ""}`}>
            <input type="radio" name="template" checked={a.template === "NONE"} onChange={() => pick("NONE")} />
            <b>Ei käytössä</b><small>Lisiä ja lomakertymää ei lasketa.</small>
          </label>
          {AGREEMENT_TEMPLATES.map((t) => (
            <label key={t.id} className={`template-card${a.template === t.id ? " active" : ""}`}>
              <input type="radio" name="template" checked={a.template === t.id} onChange={() => pick(t.id)} />
              <b>{t.name}</b><small>{t.text}</small>
            </label>
          ))}
        </div>
      </fieldset>

      {inUse && <>
        <p className="notice-box">Pohja täyttää yleiset säännöt. Euromääräiset lisät muuttuvat vuosittain, joten tarkista ne ja muut arvot voimassa olevan sopimuksen palkkaliitteestä.</p>
        <fieldset disabled={!canEdit} className="form-section">
          <legend>Säännöllinen työaika ja ylityö</legend>
          <div className="form-row">
            <Field label="Työaika päivässä (h)"><input {...num("dailyHours")} /></Field>
            <Field label="Työaika viikossa (h)"><input {...num("weeklyHours")} /></Field>
          </div>
          <div className="form-row">
            <Field label="Ensimmäiset ylityötunnit (h)"><input {...num("overtimeFirstHours")} /></Field>
            <Field label="Niistä korotus (%)"><input {...num("overtimeFirstPercent")} /></Field>
            <Field label="Seuraavista korotus (%)"><input {...num("overtimeLaterPercent")} /></Field>
            <Field label="Viikkoylityön korotus (%)"><input {...num("weeklyOvertimePercent")} /></Field>
          </div>
          <p className="hint">Esimerkki: 12 tunnin päivä on {a.dailyHours} h normaalia, {Math.min(Math.max(12 - a.dailyHours, 0), a.overtimeFirstHours)} h ylityötä +{a.overtimeFirstPercent} % ja {Math.max(12 - a.dailyHours - a.overtimeFirstHours, 0)} h +{a.overtimeLaterPercent} %.</p>
        </fieldset>
        <fieldset disabled={!canEdit} className="form-section">
          <legend>Ilta-, yö- ja viikonlopputyö</legend>
          <div className="form-row">
            <Field label="Iltatyö alkaa"><input type="time" value={a.eveningStart} onChange={(e) => set({ eveningStart: e.currentTarget.value })} /></Field>
            <Field label="Iltatyö päättyy"><input type="time" value={a.eveningEnd} onChange={(e) => set({ eveningEnd: e.currentTarget.value })} /></Field>
            <Field label="Iltatyölisä (€/h)"><input {...num("eveningEuro")} /></Field>
          </div>
          <div className="form-row">
            <Field label="Yötyö alkaa"><input type="time" value={a.nightStart} onChange={(e) => set({ nightStart: e.currentTarget.value })} /></Field>
            <Field label="Yötyö päättyy"><input type="time" value={a.nightEnd} onChange={(e) => set({ nightEnd: e.currentTarget.value })} /></Field>
            <Field label="Yötyölisä (€/h)"><input {...num("nightEuro")} /></Field>
          </div>
          <div className="form-row">
            <Field label="Lauantailisä (€/h)"><input {...num("saturdayEuro")} /></Field>
            <Field label="Sunnuntai- ja pyhätyön korotus (%)"><input {...num("sundayPercent")} /></Field>
          </div>
          <p className="hint">Ilta- ja yötunnit lasketaan kirjauksen alku- ja loppuajasta. Sunnuntaityötä ovat myös kirkolliset juhlapyhät, vappu ja itsenäisyyspäivä.</p>
        </fieldset>
        <fieldset disabled={!canEdit} className="form-section">
          <legend>Vuosiloma</legend>
          <div className="form-row">
            <Field label="Lomapäiviä kuukaudessa"><input {...num("holidayDays")} /></Field>
            <Field label="Yli vuoden työsuhteessa"><input {...num("holidayDaysLong")} /></Field>
            <Field label="Lomaraha (% lomapalkasta)"><input {...num("holidayBonusPercent")} /></Field>
          </div>
          <p className="hint">Täysi kuukausi on vähintään 14 työpäivää tai 35 tuntia. Pidempi kertymä tulee, kun työsuhde on jatkunut vuoden 31.3. mennessä. Työsuhteen alkupäivä annetaan Palkat-sivulla.</p>
        </fieldset>
        <fieldset disabled={!canEdit} className="form-section">
          <legend>Palkkalajikoodit palkka-aineistoon</legend>
          <div className="form-grid-2">
            {(Object.keys(SUPPLEMENT_LABELS) as Supplement[]).map((key) => (
              <Field key={key} label={SUPPLEMENT_LABELS[key]}>
                <input value={a.payrollCodes[key] ?? ""} maxLength={20} placeholder={key}
                  onChange={(e) => set({ payrollCodes: { ...a.payrollCodes, [key]: e.currentTarget.value } })} />
              </Field>
            ))}
          </div>
        </fieldset>
      </>}
      {error && <p className="form-error" role="alert">{error}</p>}
      {notice && <p className="hint" role="status">{notice}</p>}
      {canEdit && <div className="form-actions"><button className="primary-button" type="submit" disabled={busy || !draft}>Tallenna</button></div>}
    </form>
  );
}

type SupplementRow = { userId: number; name: string; hours: number; normal: number; ot1: number; ot2: number; weeklyOt: number; evening: number; night: number;
  saturday: number; sunday: number; eveningEuro: number; nightEuro: number; saturdayEuro: number };
type HolidayRow = { userId: number; name: string; employmentStart: string | null; perMonth: number; previousYearEnd: string; previousEarned: number;
  taken: number; left: number; currentYearStart: string; currentFullMonths: number; currentEarned: number };

/** Palkat: supplements over a pay period and everyone's annual holidays, under the company's agreement. */
export function AgreementCards() {
  const settings = useData<CompanySettings>("/company/settings");
  const s = settings.data;
  const today = todayIso();
  const [range, setRange] = useState<{ from: string; to: string } | null>(null);
  const period = range ?? (s ? previousPayPeriod(s.payroll.payPeriod, s.payroll.payPeriodStart, today) : null);
  const inUse = Boolean(s && s.agreement.template !== "NONE");
  const supplements = useData<SupplementRow[]>(inUse && period ? `/workforce/supplements?from=${period.from}&to=${period.to}` : null);
  const holidays = useData<HolidayRow[]>(inUse ? "/workforce/holidays" : null);
  if (!s) return null;
  if (!inUse) {
    return (
      <section className="panel">
        <h2>Lisät ja lomat</h2>
        <p className="empty-hint">Valitse työehtosopimus kohdasta Asetukset &gt; Työehtosopimus. Sen jälkeen Kenttä laskee tästä ylityöt, ilta- ja yölisät sekä lomapäiväkertymän.</p>
      </section>
    );
  }
  const a = s.agreement;
  const current = payPeriodOf(s.payroll.payPeriod, s.payroll.payPeriodStart, today);
  return (
    <>
      <section className="panel">
        <div className="panel-heading-row">
          <div>
            <h2>Lisät</h2>
            <p className="hint">{templateName(a.template)} · hyväksytyt tunnit {period ? `${date(period.from)}–${date(period.to)}` : ""}</p>
          </div>
          <div className="form-row compact">
            <Field label="Alku"><input type="date" value={period?.from ?? ""} onChange={(e) => period && setRange({ from: e.currentTarget.value, to: period.to })} /></Field>
            <Field label="Loppu"><input type="date" value={period?.to ?? ""} onChange={(e) => period && setRange({ from: period.from, to: e.currentTarget.value })} /></Field>
            <button type="button" className="ghost-button small-button" onClick={() => setRange({ from: current.from, to: current.to })}>Kuluva kausi</button>
          </div>
        </div>
        <StateMessage loading={supplements.loading && !supplements.data} error={supplements.error} onRetry={() => void supplements.reload()} />
        {supplements.data && supplements.data.length === 0 && <p className="empty-hint">Jaksolla ei ole hyväksyttyjä tunteja.</p>}
        {supplements.data && supplements.data.length > 0 && (
          <div className="table-scroll">
            <table className="platform-table numeric">
              <thead><tr>
                <th>Nimi</th><th>Tunnit</th><th>Normaali</th><th>Ylityö {a.overtimeFirstPercent} %</th><th>Ylityö {a.overtimeLaterPercent} %</th>
                <th>Viikkoylityö</th><th>Ilta</th><th>Yö</th><th>Lauantai</th><th>Sunnuntai / pyhä</th><th>Lisät €</th>
              </tr></thead>
              <tbody>
                {supplements.data.map((r) => (
                  <tr key={r.userId}>
                    <td>{r.name}</td><td>{hours(r.hours)}</td><td>{hours(r.normal)}</td><td>{hours(r.ot1)}</td><td>{hours(r.ot2)}</td><td>{hours(r.weeklyOt)}</td>
                    <td>{hours(r.evening)}</td><td>{hours(r.night)}</td><td>{hours(r.saturday)}</td><td>{hours(r.sunday)}</td>
                    <td>{euro(r.eveningEuro + r.nightEuro + r.saturdayEuro)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <p className="hint">Prosenttikorotukset lasketaan palkanlaskennassa tuntipalkasta. Euromääräiset lisät on laskettu valmiiksi. Kaikki menevät palkka-aineistoon omina riveinään.</p>
      </section>

      <section className="panel">
        <h2>Vuosilomat</h2>
        <StateMessage loading={holidays.loading && !holidays.data} error={holidays.error} onRetry={() => void holidays.reload()} />
        {holidays.data && (
          <div className="table-scroll">
            <table className="platform-table numeric">
              <thead><tr>
                <th>Nimi</th><th>Työsuhde alkoi</th><th>Ansaittu {holidays.data[0] ? `31.3.${holidays.data[0].previousYearEnd.slice(0, 4)} mennessä` : ""}</th>
                <th>Pidetty</th><th>Jäljellä</th><th>Kertymä nyt</th>
              </tr></thead>
              <tbody>
                {holidays.data.map((h) => (
                  <tr key={h.userId}>
                    <td>{h.name}</td><td>{h.employmentStart ? date(h.employmentStart) : <span className="muted">puuttuu</span>}</td>
                    <td>{h.previousEarned} pv</td><td>{h.taken} pv</td><td><b>{h.left} pv</b></td>
                    <td>{h.currentEarned} pv <small className="muted">({h.currentFullMonths} kk × {h.perMonth.toLocaleString("fi-FI")})</small></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <p className="hint">Lomanmääräytymisvuosi on 1.4.–31.3. Pidetyt lomapäivät ovat hyväksyttyjä vuosilomapoissaoloja 1.4. alkaen, arkipäivinä maanantaista lauantaihin. Luvut ovat arvio palkanlaskennan tueksi.</p>
      </section>
    </>
  );
}
