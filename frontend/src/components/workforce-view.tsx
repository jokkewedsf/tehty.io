"use client";

import { flexPeriodOf, type FlexPeriod } from "@/lib/periods";

import { FormEvent, useState } from "react";
import { CalendarX, Car, Scale } from "lucide-react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { Editor, Field, StateMessage } from "./ui";
import { AgreementCards } from "./agreement-view";

/** Absences, expense claims and the hour balance (Tunnit), and pay details (Asetukset > Palkat). */

type Kinds = { absences: Record<string, string>; expenses: Record<string, string>; rates: Rates };
type Rates = { kmRate: number; dailyFull: number; dailyPartial: number; meal: number };
type Absence = { id: number; userId: number; userName: string; kind: string; kindLabel: string; startDate: string; endDate: string; workdays: number;
  hours: number; note: string | null; status: Status; createdByName: string | null; decidedByName: string | null };
type Expense = { id: number; userId: number; userName: string; projectName: string | null; date: string; kind: string; kindLabel: string; quantity: number;
  unitPrice: number; amount: number; description: string | null; route: string | null; status: Status };
type Status = "PENDING" | "APPROVED" | "REJECTED";
type Balance = { workdays: number; absenceDays: number; dailyHours: number; target: number; worked: number; balance: number; expenses: number };
type Pay = { userId: number; name: string; email: string; role: string; employeeNumber: string | null; hourlyWage: number | null; hourlyCost: number | null;
  dailyHours: number; wageGroup: string | null; taxNumber?: string | null; employmentStart?: string | null };
type Job = { id: number; code: string; name: string };

const STATUS: Record<Status, [string, string]> = { PENDING: ["Odottaa", ""], APPROVED: ["Hyväksytty", "good"], REJECTED: ["Hylätty", "bad"] };
const euro = (v: number) => v.toLocaleString("fi-FI", { style: "currency", currency: "EUR" });
const hours = (v: number) => `${v.toLocaleString("fi-FI", { maximumFractionDigits: 2 })} h`;
const day = (iso: string) => `${Number(iso.slice(8, 10))}.${Number(iso.slice(5, 7))}.`;

function monthOf(iso: string): [string, string] {
  const first = `${iso.slice(0, 7)}-01`;
  const d = new Date(`${first}T12:00:00Z`);
  d.setUTCMonth(d.getUTCMonth() + 1);
  d.setUTCDate(0);
  return [first, d.toISOString().slice(0, 10)];
}

/** On the hours page: balance for the month, absences and claims for the week, add buttons, office approval. */
export function WorkforcePanel({ isAdmin, isOffice, canWrite, from, to, person }: {
  isAdmin: boolean; isOffice: boolean; canWrite: boolean; from: string; to: string; person: number | "all";
}) {
  const [monthFrom, monthTo] = monthOf(from);
  const who = person === "all" ? "" : `&userId=${person}`;
  const kinds = useData<Kinds>("/workforce/kinds");
  const absences = useData<Absence[]>(`/workforce/absences?from=${from}&to=${to}${who}`);
  const expenses = useData<Expense[]>(`/workforce/expenses?from=${from}&to=${to}${who}`);
  // The balance covers the company's flex-time period (Asetukset > Palkanmaksu ja liukuma) that the
  // month shown falls in; in the current period the target runs to today, not to the period's end.
  const today = new Date().toISOString().slice(0, 10);
  const flexKind = useData<{ payroll?: { flexPeriod: FlexPeriod } }>("/company/settings").data?.payroll?.flexPeriod ?? "MONTH";
  const flex = flexPeriodOf(flexKind, monthTo < today ? monthTo : today < monthFrom ? monthFrom : today);
  const balanceFrom = flex.from;
  const balanceTo = flex.from <= today && flex.to > today ? today : flex.to;
  const soFar = balanceTo !== flex.to;
  // The office looks at people one at a time; "all" would show only their own (often empty) balance.
  const showBalance = !(person === "all" && isAdmin);
  const balance = useData<Balance>(showBalance ? `/workforce/balance?from=${balanceFrom}&to=${balanceTo}${who}` : null);
  const people = useData<Pay[]>(isOffice ? "/workforce/pay" : null);
  const jobs = useData<Job[]>("/projects");
  const companySettings = useData<{ time: { kmExtras: string[] } }>("/company/settings");
  const [form, setForm] = useState<"absence" | "expense" | null>(null);
  const [chosenKind, setKind] = useState<string | null>(null);
  // The company's own kinds (Asetukset > Poissaolo- ja kulukorvauslajit); KM first when it is in use.
  const expenseCodes = Object.keys(kinds.data?.expenses ?? {});
  const kind = chosenKind && expenseCodes.includes(chosenKind) ? chosenKind : expenseCodes.includes("KM") ? "KM" : expenseCodes[0] ?? "KM";
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function run(work: () => Promise<unknown>) {
    setBusy(true);
    setError("");
    try {
      await work();
      await Promise.all([absences.reload(), expenses.reload(), balance.reload()]);
      return true;
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Toiminto epäonnistui");
      return false;
    } finally {
      setBusy(false);
    }
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const text = (name: string) => (String(data.get(name) ?? "").trim() || null);
    const num = (name: string) => (text(name) ? Number(String(text(name)).replace(",", ".")) : null);
    const userId = num("userId");
    void run(() => form === "absence"
      ? request("POST", "/workforce/absences", { userId, kind: text("kind"), startDate: text("startDate"), endDate: text("endDate") ?? text("startDate"),
        hoursPerDay: num("hoursPerDay"), note: text("note") })
      : request("POST", "/workforce/expenses", { userId, kind, date: text("date"), quantity: num("quantity"), amount: num("amount"),
        description: text("description"),
        route: [text("route"), ...data.getAll("kmExtra").map(String)].filter(Boolean).join(" · ") || null, projectId: num("projectId") })).then((ok) => { if (ok) setForm(null); });
  }

  const rates = kinds.data?.rates;
  const unit: Record<string, string> = rates ? { KM: `${rates.kmRate.toLocaleString("fi-FI")} €/km`, DAILY_FULL: `${euro(rates.dailyFull)} / päivä`,
    DAILY_PARTIAL: `${euro(rates.dailyPartial)} / päivä`, MEAL: `${euro(rates.meal)} / ateria`, RECEIPT: "kuitin summa" } : {};
  const b = balance.data;
  const decide = (path: string, approve: boolean) => void run(() => request("POST", `${path}/decision`, { approve }));
  const remove = (path: string) => { if (window.confirm("Poistetaanko kirjaus?")) void run(() => request("DELETE", path)); };

  return (
    <>
      <section className="panel workforce-panel" aria-labelledby="balance-title">
        <div className="panel-heading">
          <div><h2 id="balance-title"><Scale size={18} aria-hidden="true" /> Tuntisaldo · {flex.label}</h2>
            {!showBalance && <p className="hint">Valitse yläpuolelta henkilö nähdäksesi hänen tuntisaldonsa.</p>}</div>
          {canWrite && (
            <div className="hub-actions">
              <button type="button" className="ghost-button" onClick={() => { setError(""); setForm("absence"); }}><CalendarX size={16} aria-hidden="true" /> Lisää poissaolo</button>
              <button type="button" className="ghost-button" onClick={() => { setError(""); setForm("expense"); }}><Car size={16} aria-hidden="true" /> Lisää kulukorvaus</button>
            </div>
          )}
        </div>
        {showBalance && <StateMessage loading={balance.loading && !b} error={balance.error} onRetry={() => void balance.reload()} />}
        {showBalance && b && (
          <div className="summary-grid">
            <div className="summary-card"><span>Tehty</span><strong>{hours(b.worked)}</strong></div>
            <div className="summary-card"><span>{soFar ? "Tavoite tähän mennessä" : "Tavoite"}</span><strong>{hours(b.target)}</strong><small>{b.workdays - b.absenceDays} työpäivää × {hours(b.dailyHours)}{b.absenceDays ? `, ${b.absenceDays} pv poissa` : ""}</small></div>
            <div className="summary-card"><span>Saldo</span><strong className={b.balance < 0 ? "negative" : "positive"}>{b.balance > 0 ? "+" : ""}{hours(b.balance)}</strong></div>
            <div className="summary-card"><span>Kulukorvaukset</span><strong>{euro(b.expenses)}</strong></div>
          </div>
        )}
        {error && !form && <p className="form-error" role="alert">{error}</p>}
        {(absences.data?.length ?? 0) > 0 && (
          <div className="table-wrap">
            <table>
              <caption className="sr-only">Poissaolot</caption>
              <thead><tr><th>Poissaolo</th><th>Henkilö</th><th>Päivät</th><th>Tunnit</th><th>Tila</th><th><span className="sr-only">Toiminnot</span></th></tr></thead>
              <tbody>
                {absences.data!.map((a) => (
                  <tr key={a.id}>
                    <td><b>{a.kindLabel}</b>{a.note && <span>{a.note}</span>}</td><td>{a.userName}</td>
                    <td>{day(a.startDate)}{a.endDate !== a.startDate ? `–${day(a.endDate)}` : ""} ({a.workdays} pv)</td><td>{hours(a.hours)}</td>
                    <td><span className={`state-pill ${STATUS[a.status][1]}`}>{STATUS[a.status][0]}</span></td>
                    <td className="row-actions">
                      {isOffice && a.status === "PENDING" && <>
                        <button type="button" className="ghost-button small-button" disabled={busy} onClick={() => decide(`/workforce/absences/${a.id}`, true)}>Hyväksy</button>
                        <button type="button" className="ghost-button small-button" disabled={busy} onClick={() => decide(`/workforce/absences/${a.id}`, false)}>Hylkää</button></>}
                      {canWrite && (isOffice || a.status === "PENDING") && <button type="button" className="ghost-button small-button" disabled={busy} onClick={() => remove(`/workforce/absences/${a.id}`)}>Poista</button>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {(expenses.data?.length ?? 0) > 0 && (
          <div className="table-wrap">
            <table>
              <caption className="sr-only">Kulukorvaukset</caption>
              <thead><tr><th>Korvaus</th><th>Henkilö</th><th>Päivä</th><th>Määrä</th><th>Summa</th><th>Tila</th><th><span className="sr-only">Toiminnot</span></th></tr></thead>
              <tbody>
                {expenses.data!.map((x) => (
                  <tr key={x.id}>
                    <td><b>{x.kindLabel}</b>{(x.route || x.description) && <span>{x.route ?? x.description}</span>}{x.projectName && <span>{x.projectName}</span>}</td>
                    <td>{x.userName}</td><td>{day(x.date)}</td><td>{x.kind === "KM" ? `${x.quantity.toLocaleString("fi-FI")} km` : isReceipt(x.kind) ? "–" : `${x.quantity.toLocaleString("fi-FI")} kpl`}</td>
                    <td>{euro(x.amount)}</td>
                    <td><span className={`state-pill ${STATUS[x.status][1]}`}>{STATUS[x.status][0]}</span></td>
                    <td className="row-actions">
                      {isOffice && x.status === "PENDING" && <>
                        <button type="button" className="ghost-button small-button" disabled={busy} onClick={() => decide(`/workforce/expenses/${x.id}`, true)}>Hyväksy</button>
                        <button type="button" className="ghost-button small-button" disabled={busy} onClick={() => decide(`/workforce/expenses/${x.id}`, false)}>Hylkää</button></>}
                      {canWrite && (isOffice || x.status === "PENDING") && <button type="button" className="ghost-button small-button" disabled={busy} onClick={() => remove(`/workforce/expenses/${x.id}`)}>Poista</button>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {form && (
        <Editor title={form === "absence" ? "Lisää poissaolo" : "Lisää kulukorvaus"} kicker="Työaika" onClose={() => setForm(null)} onSubmit={submit}
          saving={busy} error={error} submitLabel="Tallenna">
          {isOffice && (
            <Field label="Henkilö">
              <select name="userId" defaultValue="">
                <option value="">Minä</option>
                {(people.data ?? []).map((p) => <option key={p.userId} value={p.userId}>{p.name}</option>)}
              </select>
            </Field>
          )}
          {form === "absence" ? (
            <>
              <Field label="Syy">
                <select name="kind" required defaultValue="SICK">
                  {Object.entries(kinds.data?.absences ?? {}).map(([k, label]) => <option key={k} value={k}>{label}</option>)}
                </select>
              </Field>
              <div className="form-row">
                <Field label="Alkaa"><input name="startDate" type="date" required defaultValue={from} /></Field>
                <Field label="Päättyy"><input name="endDate" type="date" /></Field>
              </div>
              <Field label="Tunteja päivässä (tyhjä = oma työaika)"><input name="hoursPerDay" inputMode="decimal" /></Field>
              <Field label="Lisätieto"><input name="note" maxLength={500} /></Field>
              {!isOffice && <p className="hint">Poissaolo odottaa toimiston hyväksyntää.</p>}
            </>
          ) : (
            <>
              <Field label="Laji">
                <select value={kind} onChange={(e) => setKind(e.target.value)}>
                  {Object.entries(kinds.data?.expenses ?? {}).map(([k, label]) => <option key={k} value={k}>{label}</option>)}
                </select>
              </Field>
              <p className="hint">Taksa: {unit[kind] ?? unit.RECEIPT}</p>
              <Field label="Päivä"><input name="date" type="date" required defaultValue={from} /></Field>
              {kind === "KM" && <>
                <Field label="Kilometrit"><input name="quantity" inputMode="decimal" required /></Field>
                <Field label="Reitti"><input name="route" required maxLength={240} placeholder="Tampere – Nokia – Tampere" /></Field>
                {(companySettings.data?.time.kmExtras ?? []).length > 0 && (
                  <fieldset className="event-checks"><legend>Lisätiedot</legend>
                    {companySettings.data!.time.kmExtras.map((x) => <label key={x}><input type="checkbox" name="kmExtra" value={x} /> {x}</label>)}
                  </fieldset>
                )}
              </>}
              {(kind === "DAILY_FULL" || kind === "DAILY_PARTIAL" || kind === "MEAL") && <Field label="Määrä"><input name="quantity" inputMode="decimal" defaultValue="1" /></Field>}
              {isReceipt(kind) && <>
                <Field label="Summa (€)"><input name="amount" inputMode="decimal" required /></Field>
                <Field label="Mitä ostit"><input name="description" required maxLength={500} /></Field>
              </>}
              <Field label="Työ (valinnainen)">
                <select name="projectId" defaultValue="">
                  <option value="">–</option>
                  {(jobs.data ?? []).map((j) => <option key={j.id} value={j.id}>{j.code} {j.name}</option>)}
                </select>
              </Field>
            </>
          )}
        </Editor>
      )}
    </>
  );
}

/** Asetukset > Palkat: payroll number, hourly wage, hourly cost with overheads, daily hours, wage group; expense rates. */
export function PayView({ isOwner }: { isOwner: boolean }) {
  const pay = useData<Pay[]>("/workforce/pay");
  const kinds = useData<Kinds>("/workforce/kinds");
  const [editing, setEditing] = useState<Pay | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  async function save(work: () => Promise<unknown>, done: string) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await work();
      await Promise.all([pay.reload(), kinds.reload()]);
      setNotice(done);
      return true;
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
      return false;
    } finally {
      setBusy(false);
    }
  }
  const num = (data: FormData, name: string) => {
    const v = String(data.get(name) ?? "").trim().replace(",", ".");
    return v ? Number(v) : null;
  };

  return (
    <div className="stack">
      <section className="panel">
        <h2>Palkat</h2>
        <p className="hint">Tuntipalkka ja palkkaryhmä menevät palkka-aineistoon. Tuntihinta sivukuluineen on työn kustannus kannattavuudessa (muuten käytetään työlajin kustannusta). Päivittäinen työaika on tuntisaldon tavoite.</p>
        <StateMessage loading={pay.loading && !pay.data} error={pay.error} onRetry={() => void pay.reload()} />
        {pay.data && (
          <div className="table-scroll">
            <table className="platform-table">
              <thead><tr><th>Nimi</th><th>Palkkanumero</th><th>Tuntipalkka</th><th>Sivukuluineen</th><th>Työaika / pv</th><th>Palkkaryhmä</th><th><span className="sr-only">Toiminnot</span></th></tr></thead>
              <tbody>
                {pay.data.map((p) => (
                  <tr key={p.userId}>
                    <td>{p.name}</td><td>{p.employeeNumber ?? "–"}</td><td>{p.hourlyWage != null ? euro(p.hourlyWage) : "–"}</td>
                    <td>{p.hourlyCost != null ? euro(p.hourlyCost) : "–"}</td><td>{hours(p.dailyHours)}</td><td>{p.wageGroup ?? "–"}</td>
                    <td><button type="button" className="ghost-button small-button" onClick={() => { setError(""); setEditing(p); }}>Muokkaa</button></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {notice && <p className="hint" role="status">{notice}</p>}
        {error && !editing && <p className="form-error" role="alert">{error}</p>}
      </section>

      <AgreementCards />

      {kinds.data && (
        <section className="panel">
          <h2>Kulukorvausten taksat</h2>
          <p className="hint">Oletuksena Verohallinnon vuoden 2025 verovapaat määrät. Tarkista ja päivitä ne vuosittain.</p>
          <form className="field-editor-row" onSubmit={(event) => {
            event.preventDefault();
            const data = new FormData(event.currentTarget);
            void save(() => request("PUT", "/workforce/rates", { kmRate: num(data, "kmRate"), dailyFull: num(data, "dailyFull"), dailyPartial: num(data, "dailyPartial"), meal: num(data, "meal") }), "Taksat tallennettu.");
          }}>
            <Field label="Km-korvaus (€/km)"><input name="kmRate" inputMode="decimal" defaultValue={kinds.data.rates.kmRate} disabled={!isOwner} /></Field>
            <Field label="Kokopäiväraha (€)"><input name="dailyFull" inputMode="decimal" defaultValue={kinds.data.rates.dailyFull} disabled={!isOwner} /></Field>
            <Field label="Osapäiväraha (€)"><input name="dailyPartial" inputMode="decimal" defaultValue={kinds.data.rates.dailyPartial} disabled={!isOwner} /></Field>
            <Field label="Ateriakorvaus (€)"><input name="meal" inputMode="decimal" defaultValue={kinds.data.rates.meal} disabled={!isOwner} /></Field>
            {isOwner && <button type="submit" className="primary-button" disabled={busy}>Tallenna taksat</button>}
          </form>
        </section>
      )}

      {editing && (
        <Editor title={`Palkka: ${editing.name}`} kicker="Palkat" onClose={() => setEditing(null)} saving={busy} error={error} submitLabel="Tallenna"
          onSubmit={(event) => {
            event.preventDefault();
            const data = new FormData(event.currentTarget);
            void save(() => request("PUT", `/workforce/pay/${editing.userId}`, { employeeNumber: String(data.get("employeeNumber") ?? ""), hourlyWage: num(data, "hourlyWage"),
              hourlyCost: num(data, "hourlyCost"), dailyHours: num(data, "dailyHours"), wageGroup: String(data.get("wageGroup") ?? ""),
              taxNumber: String(data.get("taxNumber") ?? ""), employmentStart: String(data.get("employmentStart") ?? "") || null }), "Palkkatiedot tallennettu.")
              .then((ok) => { if (ok) setEditing(null); });
          }}>
          <Field label="Palkkanumero (palkanlaskennan henkilönumero)"><input name="employeeNumber" defaultValue={editing.employeeNumber ?? ""} maxLength={40} /></Field>
          <Field label="Veronumero (12 numeroa, Valtti-kortista; rakentamisilmoitukseen)"><input name="taxNumber" inputMode="numeric" defaultValue={editing.taxNumber ?? ""} maxLength={14} /></Field>
          <div className="form-row">
            <Field label="Tuntipalkka (€)"><input name="hourlyWage" inputMode="decimal" defaultValue={editing.hourlyWage ?? ""} /></Field>
            <Field label="Tuntihinta sivukuluineen (€)"><input name="hourlyCost" inputMode="decimal" defaultValue={editing.hourlyCost ?? ""} /></Field>
          </div>
          <div className="form-row">
            <Field label="Päivittäinen työaika (h)"><input name="dailyHours" inputMode="decimal" defaultValue={editing.dailyHours} /></Field>
            <Field label="Palkkaryhmä"><input name="wageGroup" defaultValue={editing.wageGroup ?? ""} maxLength={60} placeholder="esim. Tuntipalkka" /></Field>
          </div>
          <Field label="Työsuhteen alkupäivä (lomakertymään)"><input name="employmentStart" type="date" defaultValue={editing.employmentStart ?? ""} /></Field>
        </Editor>
      )}
    </div>
  );
}

/** The company's own expense kinds (C1, C2 …) are entered like a receipt: an amount and what it was. */
function isReceipt(kind: string): boolean {
  return kind === "RECEIPT" || /^C\d+$/.test(kind);
}
