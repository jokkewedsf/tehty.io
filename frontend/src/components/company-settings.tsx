"use client";

import { FLEX_PERIOD_LABELS, PAY_PERIOD_LABELS, flexPeriodOf, payPeriodOf } from "@/lib/periods";
import { todayIso } from "@/lib/money";

import { FormEvent, useState } from "react";
import { request } from "@/lib/api";
import { nextOwnCode, type CompanySettings, type Kind } from "@/lib/company-settings";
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
    <section className="panel" aria-label="Laskutus">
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

const STATUS_KEYS: [string, string][] = [["LEAD", "Liidi"], ["PLANNING", "Suunnittelu"], ["ACTIVE", "Aktiivinen"], ["ON_HOLD", "Pidossa"], ["COMPLETED", "Valmis"], ["CANCELLED", "Peruttu"]];

/** Asetukset: time-entry rules, the work calendar and its colour categories, job statuses and divisions (owner edits). */
const WORK_TITLES: Record<WorkPart, string> = { time: "Työaika", calendar: "Työkalenteri", jobs: "Töiden tilat ja toimialat", messages: "Asiakasviestit",
  permissions: "Käyttöoikeudet", payroll: "Palkanmaksu ja liukuma", kinds: "Poissaolo- ja kulukorvauslajit" };

export type WorkPart = "time" | "calendar" | "jobs" | "messages" | "permissions" | "payroll" | "kinds";

/** One topic of the company's work settings per page; each saves only its own fields. */
export function WorkSettings({ canEdit, only }: { canEdit: boolean; only: WorkPart }) {
  const settings = useData<CompanySettings>("/company/settings");
  const [categories, setCategories] = useState<{ name: string; color: string }[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const s = settings.data;
  const cats = categories ?? s?.calendar.categories ?? [];
  const [kindLists, setKindLists] = useState<CompanySettings["kinds"] | null>(null);
  const kinds = kindLists ?? s?.kinds ?? { absences: [], expenses: [] };
  const editKind = (list: "absences" | "expenses", index: number, change: Partial<Kind>) =>
    setKindLists({ ...kinds, [list]: kinds[list].map((kind, i) => (i === index ? { ...kind, ...change } : kind)) });

  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!s) return;
    const data = new FormData(event.currentTarget);
    const text = (k: string) => String(data.get(k) ?? "").trim();
    const labels: Record<string, string> = {};
    STATUS_KEYS.forEach(([key]) => { const v = text(`label-${key}`); if (v) labels[key] = v; });
    const next: CompanySettings = { ...s,
      time: only !== "time" ? s.time : { roundingMinutes: Number(text("roundingMinutes") || 0), defaultStart: text("defaultStart"), defaultEnd: text("defaultEnd"),
        lunchMinutes: Number(text("lunchMinutes") || 0), autoLunch: data.get("autoLunch") === "on", preventOverlap: data.get("preventOverlap") === "on",
        requireDescription: data.get("requireDescription") === "on", kmExtras: lines(String(data.get("kmExtras") ?? "")) },
      calendar: only !== "calendar" ? s.calendar : { dayStart: text("dayStart"), dayEnd: text("dayEnd"), categories: cats.filter((c) => c.name.trim()) },
      jobs: only !== "jobs" ? s.jobs : { ...s.jobs, statusLabels: labels, hiddenFromTechnicians: STATUS_KEYS.map(([k]) => k).filter((k) => data.get(`hide-${k}`) === "on"),
        divisions: lines(String(data.get("divisions") ?? "")) },
      sms: only !== "messages" ? s.sms : { dayBeforeReminder: data.get("dayBeforeReminder") === "on", sender: text("smsSender") || null },
      permissions: only !== "permissions" ? s.permissions : { techCreateJobs: data.get("techCreateJobs") === "on", techSeeAllJobs: data.get("techSeeAllJobs") === "on",
        techAddMaterials: data.get("techAddMaterials") === "on" },
      payroll: only !== "payroll" ? s.payroll : { payPeriod: text("payPeriod") as CompanySettings["payroll"]["payPeriod"], payPeriodStart: text("payPeriodStart") || null,
        flexPeriod: text("flexPeriod") as CompanySettings["payroll"]["flexPeriod"] },
      kinds: only !== "kinds" ? s.kinds : kinds,
      reviews: only !== "messages" ? s.reviews : { reviewUrl: text("reviewUrl") || null },
    };
    setBusy(true);
    setError("");
    setNotice("");
    request<CompanySettings>("PUT", "/admin/company/settings", next)
      .then(() => { setNotice("Asetukset tallennettu."); setCategories(null); setKindLists(null); return settings.reload(); })
      .catch((failure) => setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui"))
      .finally(() => setBusy(false));
  }

  return (
    <section className="panel" aria-label={WORK_TITLES[only]}>
      <StateMessage loading={settings.loading && !s} error={settings.error} onRetry={() => void settings.reload()} />
      {s && (
        <form className="settings-form" key={JSON.stringify([s.time, s.calendar, s.jobs, s.sms, s.reviews, s.permissions, s.payroll, s.kinds])} onSubmit={save}>
          {only === "kinds" && (["absences", "expenses"] as const).map((list) => (
            <fieldset disabled={!canEdit} className="form-section" key={list}>
              <legend>{list === "absences" ? "Poissaolot" : "Kulukorvaukset"}</legend>
              <p className="hint">{list === "absences"
                ? "Nimi näkyy poissaolon syynä. Palkkalaji on palkanlaskennan koodi palkka-aineistossa (tyhjä = Kentän tunnus)."
                : "Kilometrikorvaus ja päivärahat lasketaan taksoista. Omat lajit kirjataan kuin kuitti: summa ja selite."}</p>
              <table className="kind-table">
                <thead><tr><th scope="col">Käytössä</th><th scope="col">Nimi</th><th scope="col">Palkkalaji</th><th scope="col">Tunnus</th></tr></thead>
                <tbody>
                  {kinds[list].map((kind, i) => (
                    <tr key={kind.code}>
                      <td><input type="checkbox" checked={kind.enabled} aria-label={`${kind.label} käytössä`} onChange={(e) => editKind(list, i, { enabled: e.target.checked })} /></td>
                      <td><input value={kind.label} maxLength={40} aria-label={`Lajin ${kind.code} nimi`} onChange={(e) => editKind(list, i, { label: e.target.value })} /></td>
                      <td><input value={kind.payrollCode ?? ""} maxLength={20} aria-label={`Lajin ${kind.code} palkkalaji`} placeholder="esim. 2010" onChange={(e) => editKind(list, i, { payrollCode: e.target.value || null })} /></td>
                      <td><code>{kind.code}</code></td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <button type="button" className="ghost-button" onClick={() => setKindLists({ ...kinds, [list]: [...kinds[list],
                { code: nextOwnCode([kinds.absences, kinds.expenses]), label: list === "absences" ? "Uusi poissaolo" : "Uusi korvaus", payrollCode: null, enabled: true }] })}>
                {list === "absences" ? "Lisää oma poissaololaji" : "Lisää oma korvauslaji"}
              </button>
            </fieldset>
          ))}
          {only === "permissions" && <fieldset disabled={!canEdit} className="form-section">
            <legend>Kenttätyöntekijät</legend>
            <p className="hint">Omistaja ja toimisto voivat aina kaiken. Nämä koskevat asentajia; palvelin valvoo jokaista valintaa.</p>
            <label className="check"><input type="checkbox" name="techCreateJobs" defaultChecked={s.permissions.techCreateJobs} /> Asentaja voi luoda uusia töitä</label>
            <label className="check"><input type="checkbox" name="techSeeAllJobs" defaultChecked={s.permissions.techSeeAllJobs} /> Asentaja näkee kaikki työt (pois päältä: vain hänelle ajoitetut)</label>
            <label className="check"><input type="checkbox" name="techAddMaterials" defaultChecked={s.permissions.techAddMaterials} /> Asentaja voi lisätä uusia materiaaleja rekisteriin (toimisto hyväksyy)</label>
            <p className="hint">Roolit: Omistaja (kaikki), Toimisto (myynti, laskutus, palkat), Asentaja (omat työt ja tunnit), Vain luku. Roolin vaihdat Käyttäjät ja oikeudet -sivulla.</p>
          </fieldset>}
          {only === "payroll" && <fieldset disabled={!canEdit} className="form-section">
            <legend>Palkanmaksukausi</legend>
            <div className="form-row">
              <Field label="Kauden pituus">
                <select name="payPeriod" defaultValue={s.payroll.payPeriod}>
                  {Object.entries(PAY_PERIOD_LABELS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                </select>
              </Field>
              <Field label="Ensimmäisen kauden alku (viikko ja kaksi viikkoa)"><input name="payPeriodStart" type="date" defaultValue={s.payroll.payPeriodStart ?? ""} /></Field>
            </div>
            <p className="hint">Palkka-aineisto ehdottaa edellistä päättynyttä kautta. Nyt: {payPeriodOf(s.payroll.payPeriod, s.payroll.payPeriodStart, todayIso()).label}.</p>
          </fieldset>}
          {only === "payroll" && <fieldset disabled={!canEdit} className="form-section">
            <legend>Liukuman seurantajakso</legend>
            <Field label="Jakso, jolta tuntisaldo lasketaan">
              <select name="flexPeriod" defaultValue={s.payroll.flexPeriod}>
                {Object.entries(FLEX_PERIOD_LABELS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
              </select>
            </Field>
            <p className="hint">Tunnit-sivun saldo näyttää tehdyt tunnit tavoitteeseen nähden tämän jakson alusta tähän päivään. Nyt: {flexPeriodOf(s.payroll.flexPeriod, todayIso()).label}.</p>
          </fieldset>}
          {only === "time" && <fieldset disabled={!canEdit} className="form-section">
            <legend>Työajan kirjaus</legend>
            <div className="form-row">
              <Field label="Työajan pyöristys">
                <select name="roundingMinutes" defaultValue={String(s.time.roundingMinutes)}>
                  <option value="0">Ei pyöristystä</option><option value="5">5 min</option><option value="15">15 min</option><option value="30">30 min</option><option value="60">1 h</option>
                </select>
              </Field>
              <Field label="Ruokatauko (min)"><input name="lunchMinutes" type="number" min={0} max={120} defaultValue={s.time.lunchMinutes} /></Field>
            </div>
            <div className="form-row">
              <Field label="Oletusaloitus"><input name="defaultStart" type="time" defaultValue={s.time.defaultStart} /></Field>
              <Field label="Oletuslopetus"><input name="defaultEnd" type="time" defaultValue={s.time.defaultEnd} /></Field>
            </div>
            <label className="check"><input type="checkbox" name="autoLunch" defaultChecked={s.time.autoLunch} /> Lisää ruokatauko automaattisesti yli 6 tunnin kirjaukseen, jos taukoa ei ole merkitty</label>
            <label className="check"><input type="checkbox" name="preventOverlap" defaultChecked={s.time.preventOverlap} /> Estä päällekkäiset kirjaukset samalla henkilöllä</label>
            <label className="check"><input type="checkbox" name="requireDescription" defaultChecked={s.time.requireDescription} /> Kuvaus on pakollinen</label>
            <Field label="Kilometrikorvauksen lisätiedot (yksi riville)"><textarea name="kmExtras" rows={3} defaultValue={s.time.kmExtras.join("\n")} /></Field>
          </fieldset>}
          {only === "calendar" && <fieldset disabled={!canEdit} className="form-section">
            <legend>Työkalenteri</legend>
            <div className="form-row">
              <Field label="Työpäivän aloitus"><input name="dayStart" type="time" defaultValue={s.calendar.dayStart} /></Field>
              <Field label="Työpäivän lopetus"><input name="dayEnd" type="time" defaultValue={s.calendar.dayEnd} /></Field>
            </div>
            <p className="hint">Luokat ja niiden värit näkyvät töissä ja aikataulussa.</p>
            <ul className="category-list">
              {cats.map((c, i) => (
                <li key={i}>
                  <input type="color" aria-label={`Luokan ${i + 1} väri`} value={c.color} onChange={(e) => setCategories(cats.map((x, j) => (j === i ? { ...x, color: e.target.value } : x)))} />
                  <input aria-label={`Luokan ${i + 1} nimi`} value={c.name} maxLength={40} onChange={(e) => setCategories(cats.map((x, j) => (j === i ? { ...x, name: e.target.value } : x)))} />
                  <button type="button" className="ghost-button small-button" onClick={() => setCategories(cats.filter((_, j) => j !== i))}>Poista</button>
                </li>
              ))}
            </ul>
            <button type="button" className="ghost-button" onClick={() => setCategories([...cats, { name: "Uusi luokka", color: "#64748b" }])}>Lisää luokka</button>
          </fieldset>}
          {only === "jobs" && <fieldset disabled={!canEdit} className="form-section">
            <legend>Töiden tilat</legend>
            <p className="hint">Oma nimi näkyy tilan tilalla. Piilotetut tilat eivät näy kenttätyöntekijöiden työlistalla.</p>
            {STATUS_KEYS.map(([key, label]) => (
              <div className="form-row status-setting" key={key}>
                <Field label={`${label}: oma nimi`}><input name={`label-${key}`} defaultValue={s.jobs.statusLabels[key] ?? ""} placeholder={label} maxLength={30} /></Field>
                <label className="check"><input type="checkbox" name={`hide-${key}`} defaultChecked={s.jobs.hiddenFromTechnicians.includes(key)} /> Piilota kenttätyöntekijöiltä</label>
              </div>
            ))}
          </fieldset>}
          {only === "jobs" && <fieldset disabled={!canEdit} className="form-section">
            <legend>Toimialat</legend>
            <Field label="Yksi toimiala riville (esim. Taloyhtiöt)"><textarea name="divisions" rows={3} defaultValue={s.jobs.divisions.join("\n")} /></Field>
            <p className="hint">Työlle voi valita toimialan, ja työlistaa voi suodattaa sillä.</p>
          </fieldset>}
          {only === "messages" && <fieldset disabled={!canEdit} className="form-section">
            <legend>Tekstiviestit ja arvostelut</legend>
            <label className="check"><input type="checkbox" name="dayBeforeReminder" defaultChecked={s.sms?.dayBeforeReminder ?? false} /> Muistuta asiakasta tekstiviestillä edellisenä iltana klo 17 (aika ja osoite)</label>
            <Field label="Lähettäjän nimi (enintään 11 merkkiä, ei ääkkösiä)"><input name="smsSender" maxLength={11} pattern="[A-Za-z0-9 ]{1,11}" defaultValue={s.sms?.sender ?? ""} placeholder="esim. Kattomestari" /></Field>
            <p className="hint">Asentaja voi lisäksi lähettää työkortilta viestin &quot;saapuu noin 20 minuutin kuluttua&quot;. Viestit menevät asiakaskortin matkapuhelinnumeroon.</p>
            <Field label="Arvostelulinkki (esim. Google-arvostelu)"><input name="reviewUrl" type="url" defaultValue={s.reviews?.reviewUrl ?? ""} placeholder="https://g.page/r/…/review" /></Field>
            <p className="hint">Kun asiakas antaa palautekyselyssä 4–5 tähteä, häntä pyydetään jättämään arvio tähän osoitteeseen.</p>
          </fieldset>}
          {canEdit ? <button type="submit" className="primary-button" disabled={busy}>Tallenna</button> : <p className="hint">Asetuksia muuttaa yrityksen omistaja.</p>}
          {notice && <p className="hint" role="status">{notice}</p>}
          {error && <p className="form-error" role="alert">{error}</p>}
        </form>
      )}
    </section>
  );
}
