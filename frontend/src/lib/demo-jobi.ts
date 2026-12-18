/**
 * Browser demo (GitHub Pages) for the Jobi-style features: absences, expense claims, hour balance,
 * pay details, Trade Register lookup (a small sample register), and API keys and webhooks (simulated:
 * nothing leaves the browser). Same rules and texts as the server, kept in the browser's storage.
 */
import { DEMO_USERS } from "./seed";
import { TECHNICIANS } from "./schedule";
import type { DemoDb } from "./types";
import { defaultSettings, type CompanySettings, type Kind } from "./company-settings";
import { AGREEMENT_TEMPLATES, accrual, creditYearStart, holidayDaysTaken, tesDays, tesTotal, type Agreement, type TesEntry } from "./tes";
import { addDaysIso } from "./schedule";

type Fail = (message: string, status?: number) => never;
type Absence = { id: number; userId: number; kind: string; startDate: string; endDate: string; hoursPerDay: number | null; note: string | null; status: string;
  createdByName: string | null; decidedByName: string | null };
type Expense = { id: number; userId: number; projectId: number | null; date: string; kind: string; quantity: number; unitPrice: number; amount: number;
  description: string | null; route: string | null; status: string; createdByName: string | null; decidedByName: string | null };
type Pay = { userId: number; employeeNumber: string | null; hourlyWage: number | null; hourlyCost: number | null; dailyHours: number; wageGroup: string | null; taxNumber?: string | null;
  employmentStart?: string | null };
type Rates = { kmRate: number; dailyFull: number; dailyPartial: number; meal: number };
type ApiKey = { id: number; name: string; prefix: string; access: string; createdByName: string; createdAt: string; lastUsedAt: string | null; revokedAt: string | null;
  expiresAt?: string | null };
type Hook = { id: number; url: string; events: string[]; active: boolean; createdByName: string; createdAt: string };
type Delivery = { id: number; webhookId: number; event: string; status: string; attempts: number; lastStatusCode: number | null; lastError: string | null;
  createdAt: string; deliveredAt: string | null; nextAttemptAt: string };
export type DemoJobi = { absences: Absence[]; expenses: Expense[]; pay: Pay[]; rates: Rates | null; apiKeys: ApiKey[]; webhooks: Hook[]; deliveries: Delivery[];
  settings?: CompanySettings };

/** The demo company's settings (Asetukset). */
export function demoSettings(db: DemoDb): CompanySettings {
  // Settings saved before a part existed (e.g. sms) get that part's defaults. The demo company is on the
  // building services agreement, with made-up euro supplements to show the arithmetic.
  return { ...defaultSettings(), agreement: DEMO_AGREEMENT, ...(state(db).settings ?? {}) };
}

const DEMO_AGREEMENT: Agreement = {
  ...AGREEMENT_TEMPLATES.find((t) => t.id === "BUILDING_SERVICES")!.values, template: "BUILDING_SERVICES",
  eveningEuro: 1.2, nightEuro: 2.4, payrollCodes: { OT1: "1050", OT2: "1100", SUNDAY: "1200" },
};

/** Demo technicians' employment start dates (Palkat > Työsuhteen alkupäivä) until the user sets one. */
const DEMO_EMPLOYMENT: Record<number, string> = { 2: "2019-03-01", 3: "2022-08-15", 4: "2026-01-12", 5: "2024-05-02" };

/**
 * Approved hours for the demo's payroll history, made up on the fly and used only for supplements and
 * holidays: a working day 7.00–15.00 for each technician since the previous holiday credit year began, now and then a long day
 * into the evening, some Saturdays, and three weeks of summer holiday. The demo's own hours come on top.
 */
function payrollHistory(today: string): { entries: Map<number, TesEntry[]>; vacations: Map<number, [string, string]> } {
  const entries = new Map<number, TesEntry[]>();
  const vacations = new Map<number, [string, string]>();
  // From the start of the previous holiday credit year, so both years' holidays can be shown.
  const start = `${Number(creditYearStart(today).slice(0, 4)) - 1}-04-01`;
  TECHNICIANS.forEach((tech, index) => {
    const year = Number(creditYearStart(today).slice(0, 4));
    const first = addDaysIso(`${year}-06-29`, index * 7);
    const vacation: [string, string] = [first, addDaysIso(first, 20)];
    // A newcomer (started this year) has no summer holiday yet.
    if ((DEMO_EMPLOYMENT[tech.id] ?? "") < first.slice(0, 4)) vacations.set(tech.id, vacation);
    const list: TesEntry[] = [];
    let n = 0;
    for (let d = start > (DEMO_EMPLOYMENT[tech.id] ?? start) ? start : DEMO_EMPLOYMENT[tech.id]; d < today; d = addDaysIso(d, 1)) {
      if (vacations.has(tech.id) && d >= vacation[0] && d <= vacation[1]) continue;
      const weekday = new Date(`${d}T00:00:00Z`).getUTCDay();
      if (weekday === 0) continue;
      n++;
      if (weekday === 6) {
        if ((n + index) % 9 === 0) list.push({ date: d, start: "08:00", end: "13:00", hours: 5 });
        continue;
      }
      if ((n + index) % 11 === 0) list.push({ date: d, start: "07:00", end: "19:30", hours: 12 });
      else if ((n + index) % 5 === 0) list.push({ date: d, start: "07:00", end: "17:00", hours: 9.5 });
      else list.push({ date: d, start: "07:00", end: "15:00", hours: 7.5 });
    }
    entries.set(tech.id, list);
  });
  return { entries, vacations };
}

const ABSENCE_KINDS: Record<string, string> = { SICK: "Sairauspoissaolo", CHILD_SICK: "Lapsen sairaus", HOLIDAY: "Vuosiloma", TIME_OFF: "Vapaa (pekkas/liukuma)", UNPAID: "Palkaton vapaa", OTHER: "Muu poissaolo" };
const EXPENSE_KINDS: Record<string, string> = { KM: "Kilometrikorvaus", DAILY_FULL: "Kokopäiväraha", DAILY_PARTIAL: "Osapäiväraha", MEAL: "Ateriakorvaus", RECEIPT: "Kuitti (oma osto)" };
/** The company's kinds in use, code to name (Asetukset > Poissaolo- ja kulukorvauslajit). */
function choosable(kinds: Kind[]): Record<string, string> {
  return Object.fromEntries(kinds.filter((kind) => kind.enabled).map((kind) => [kind.code, kind.label]));
}
function labelOf(kinds: Kind[], code: string, builtIn: Record<string, string>): string {
  return kinds.find((kind) => kind.code === code)?.label ?? builtIn[code] ?? code;
}
const DEFAULT_RATES: Rates = { kmRate: 0.52, dailyFull: 51, dailyPartial: 24, meal: 13.25 };
const EVENTS = ["invoice.created", "invoice.paid", "job.completed", "quote.accepted", "survey.answered"];

/** A few made-up companies, so "Hae yrityksen tiedot" can be tried in the demo. */
const SAMPLE_REGISTER: Record<string, { name: string; address: string; postalCode: string; city: string }> = {
  "0112038-9": { name: "Asunto Oy Kuusela", address: "Kuusikatu 4", postalCode: "33100", city: "Tampere" },
  "2481563-4": { name: "Rakennus Oy Kivi", address: "Teollisuuskatu 12", postalCode: "90130", city: "Oulu" },
  "1234567-1": { name: "Kiinteistöhuolto Lumi Oy", address: "Pakkasraitti 3", postalCode: "00510", city: "Helsinki" },
};

function session(): { userId: number; role: string; name: string } {
  try {
    const raw = typeof sessionStorage === "undefined" ? null : sessionStorage.getItem("kentta-session");
    const s = raw ? JSON.parse(raw) : null;
    if (s?.userId) return { userId: Number(s.userId), role: String(s.role ?? "OWNER"), name: String(s.name ?? "Demo") };
  } catch { /* fall through */ }
  return { userId: 1, role: "OWNER", name: "Emilia Laine" };
}

function people(): { id: number; name: string; role: string; email: string }[] {
  const out = DEMO_USERS.map((u) => ({ id: u.userId, name: u.name, role: u.role, email: u.email }));
  TECHNICIANS.forEach((t) => { if (!out.some((p) => p.id === t.id)) out.push({ id: t.id, name: t.name, role: "TECHNICIAN", email: "" }); });
  return out;
}

/** For the construction report in the demo: people and their tax numbers. */
export function demoPeople() {
  return people();
}

export function demoTaxNumber(db: DemoDb, userId: number): string | null {
  return state(db).pay.find((p) => p.userId === userId)?.taxNumber ?? null;
}

const nameOf = (id: number) => people().find((p) => p.id === id)?.name ?? "Käyttäjä";
const round = (v: number) => Math.round(v * 100) / 100;
const office = (role: string) => role === "OWNER" || role === "OFFICE";

function state(db: DemoDb): DemoJobi {
  const holder = db as DemoDb & { jobi?: DemoJobi };
  holder.jobi ??= { absences: [], expenses: [], pay: [], rates: null, apiKeys: [], webhooks: [], deliveries: [] };
  return holder.jobi;
}

function weekdays(from: string, to: string): string[] {
  const out: string[] = [];
  for (let d = new Date(`${from}T12:00:00Z`); d.toISOString().slice(0, 10) <= to; d.setUTCDate(d.getUTCDate() + 1)) {
    const day = d.getUTCDay();
    if (day !== 0 && day !== 6) out.push(d.toISOString().slice(0, 10));
  }
  return out;
}

function dailyHours(s: DemoJobi, userId: number) {
  return s.pay.find((p) => p.userId === userId)?.dailyHours ?? 7.5;
}

export function jobiRequest(db: DemoDb, method: string, path: string, query: URLSearchParams, body: unknown, nextId: () => number, fail: Fail):
  { handled: boolean; result?: unknown } {
  const record = (body ?? {}) as Record<string, unknown>;
  const me = session();
  const s = state(db);
  const num = (v: unknown) => (v === null || v === undefined || v === "" ? null : Number(v));
  const text = (v: unknown) => (typeof v === "string" && v.trim() ? v.trim() : null);

  if (path === "/company/settings" && method === "GET") return { handled: true, result: demoSettings(db) };
  if (path === "/admin/company/settings" && method === "PUT") {
    if (me.role !== "OWNER") fail("Asetuksia muuttaa yrityksen omistaja.", 403);
    const next = { ...defaultSettings(), ...(record as unknown as CompanySettings) };
    if (next.invoicing.lateInterest < 0 || next.invoicing.lateInterest > 50) fail("Viivästyskorko 0–50 %.");
    if (next.invoicing.purchaseMarginPercent < 0 || next.invoicing.purchaseMarginPercent > 500) fail("Ostolaskujen kate 0–500 %.");
    s.settings = next;
    return { handled: true, result: next };
  }

  const arrival = /^\/projects\/(\d+)\/sms\/arrival$/.exec(path);
  if (arrival && method === "POST") {
    const minutes = Number(record.minutes ?? 15);
    if (!(minutes >= 1 && minutes <= 240)) fail("Arvioitu aika 1–240 minuuttia.");
    // The browser demo sends nothing; it shows the message the customer would get.
    return { handled: true, result: { queued: true, message: `Hei! ${db.company?.name ?? "Yritys"}: asentaja saapuu kohteeseen noin ${minutes} minuutin kuluttua. (Demo: viestiä ei lähetetty.)` } };
  }
  if (/^\/projects\/\d+\/sms$/.test(path)) return { handled: true, result: [] };

  if (path === "/customers/lookup") {
    const id = (query.get("businessId") ?? "").trim();
    if (!/^\d{7}-\d$/.test(id)) fail("Y-tunnus ei ole kelvollinen.", 400);
    const found = SAMPLE_REGISTER[id];
    if (!found) fail("Y-tunnuksella ei löytynyt yritystä (demossa haetaan vain esimerkkiyrityksiä: 0112038-9, 2481563-4, 1234567-1).", 404);
    return { handled: true, result: { businessId: id, ...found, website: null } };
  }

  if (path.startsWith("/workforce")) {
    const scoped = (userId: number | null) => (office(me.role) || me.role === "READ_ONLY" ? userId : me.userId);
    const target = (userId: number | null) => {
      if (userId === null || userId === me.userId) return me.userId;
      if (!office(me.role)) fail("Voit kirjata vain omia poissaoloja ja korvauksia.", 403);
      return userId;
    };
    const rates = s.rates ?? DEFAULT_RATES;
    if (method === "GET" && path === "/workforce/kinds") return { handled: true, result: { absences: choosable(demoSettings(db).kinds.absences), expenses: choosable(demoSettings(db).kinds.expenses), rates } };
    const from = query.get("from");
    const to = query.get("to");
    const who = scoped(num(query.get("userId")));
    const absenceView = (a: Absence) => {
      const days = weekdays(a.startDate, a.endDate).length;
      return { ...a, userName: nameOf(a.userId), kindLabel: labelOf(demoSettings(db).kinds.absences, a.kind, ABSENCE_KINDS), workdays: days, hours: round(days * (a.hoursPerDay ?? dailyHours(s, a.userId))) };
    };
    const expenseView = (x: Expense) => ({ ...x, userName: nameOf(x.userId), kindLabel: labelOf(demoSettings(db).kinds.expenses, x.kind, EXPENSE_KINDS),
      projectName: x.projectId ? (db.projects.find((p) => p.id === x.projectId)?.name ?? null) : null });
    if (path === "/workforce/absences") {
      if (method === "GET") return { handled: true, result: s.absences.filter((a) => (who === null || a.userId === who) && (!to || a.startDate <= to) && (!from || a.endDate >= from)).map(absenceView) };
      if (me.role === "READ_ONLY") fail("Lukuoikeudella ei voi tehdä muutoksia.", 403);
      const kind = String(record.kind ?? "");
      const start = text(record.startDate);
      const end = text(record.endDate) ?? start;
      if (!choosable(demoSettings(db).kinds.absences)[kind]) fail("Valitse poissaolon syy.");
      if (!start || !end || end < start) fail("Tarkista poissaolon päivät.");
      const absence: Absence = { id: nextId(), userId: target(num(record.userId)), kind, startDate: start!, endDate: end!, hoursPerDay: num(record.hoursPerDay),
        note: text(record.note), status: office(me.role) ? "APPROVED" : "PENDING", createdByName: me.name, decidedByName: office(me.role) ? me.name : null };
      s.absences.push(absence);
      return { handled: true, result: absenceView(absence) };
    }
    if (path === "/workforce/expenses") {
      if (method === "GET") return { handled: true, result: s.expenses.filter((x) => (who === null || x.userId === who) && (!from || x.date >= from) && (!to || x.date <= to)).map(expenseView) };
      if (me.role === "READ_ONLY") fail("Lukuoikeudella ei voi tehdä muutoksia.", 403);
      const kind = String(record.kind ?? "");
      if (!choosable(demoSettings(db).kinds.expenses)[kind]) fail("Valitse korvauksen laji.");
      const date = text(record.date);
      if (!date) fail("Anna päivä.");
      let quantity = 1;
      let unit = 0;
      if (kind === "KM") {
        quantity = num(record.quantity) ?? 0;
        if (!(quantity > 0)) fail("Anna ajetut kilometrit.");
        if (!text(record.route)) fail("Kirjoita reitti, esim. Tampere – Nokia – Tampere.");
        unit = rates.kmRate;
      } else if (kind === "RECEIPT" || /^C\d+$/.test(kind)) {
        unit = num(record.amount) ?? 0;
        if (!(unit > 0)) fail("Anna kuitin summa.");
        if (!text(record.description)) fail("Kirjoita, mitä ostit.");
      } else {
        quantity = num(record.quantity) ?? 1;
        unit = kind === "DAILY_FULL" ? rates.dailyFull : kind === "DAILY_PARTIAL" ? rates.dailyPartial : rates.meal;
      }
      const expense: Expense = { id: nextId(), userId: target(num(record.userId)), projectId: num(record.projectId), date: date!, kind, quantity, unitPrice: round(unit),
        amount: round(quantity * unit), description: text(record.description), route: text(record.route), status: office(me.role) ? "APPROVED" : "PENDING",
        createdByName: me.name, decidedByName: office(me.role) ? me.name : null };
      s.expenses.push(expense);
      return { handled: true, result: expenseView(expense) };
    }
    const decision = path.match(/^\/workforce\/(absences|expenses)\/(\d+)\/decision$/);
    if (decision) {
      if (!office(me.role)) fail("Tämä kuuluu toimistolle.", 403);
      const list = decision[1] === "absences" ? s.absences : s.expenses;
      const row = list.find((r) => r.id === Number(decision[2])) ?? fail("Kirjausta ei löydy.", 404);
      row.status = record.approve ? "APPROVED" : "REJECTED";
      row.decidedByName = me.name;
      return { handled: true, result: decision[1] === "absences" ? absenceView(row as Absence) : expenseView(row as Expense) };
    }
    const removal = path.match(/^\/workforce\/(absences|expenses)\/(\d+)$/);
    if (removal && method === "DELETE") {
      const list = removal[1] === "absences" ? s.absences : s.expenses;
      const index = list.findIndex((r) => r.id === Number(removal[2]));
      if (index < 0) fail("Kirjausta ei löydy.", 404);
      const row = list[index];
      if (!office(me.role) && (row.userId !== me.userId || row.status !== "PENDING")) fail("Voit poistaa vain oman, hyväksymättömän kirjauksen.", 403);
      list.splice(index, 1);
      return { handled: true, result: undefined };
    }
    if (path === "/workforce/balance") {
      const person = num(query.get("userId")) ?? me.userId;
      const days = weekdays(from ?? "", to ?? "");
      const away = new Set(s.absences.filter((a) => a.userId === person && a.status === "APPROVED").flatMap((a) => weekdays(a.startDate, a.endDate)));
      const absent = days.filter((d) => away.has(d)).length;
      const daily = dailyHours(s, person);
      // The demo's own hours and its made-up payroll history (the same as Palkat uses), so the balance looks like a real month.
      const history = (payrollHistory(new Date().toISOString().slice(0, 10)).entries.get(person) ?? [])
        .filter((e) => e.date >= (from ?? "") && e.date <= (to ?? "")).reduce((sum, e) => sum + e.hours, 0);
      const worked = history + db.timesheets.filter((t) => (t.userId ?? 1) === person && t.workDate >= (from ?? "") && t.workDate <= (to ?? "") && t.status !== "REJECTED")
        .reduce((sum, t) => sum + t.totalHours, 0);
      const target = daily * (days.length - absent);
      const claimed = s.expenses.filter((x) => x.userId === person && x.status !== "REJECTED" && x.date >= (from ?? "") && x.date <= (to ?? "")).reduce((sum, x) => sum + x.amount, 0);
      return { handled: true, result: { userId: person, from, to, dailyHours: daily, workdays: days.length, absenceDays: absent, target: round(target), worked: round(worked),
        balance: round(worked - target), expenses: round(claimed) } };
    }
    if (path === "/workforce/pay" && method === "GET") {
      if (!office(me.role)) fail("Tämä kuuluu toimistolle.", 403);
      return { handled: true, result: people().map((p) => {
        const row = s.pay.find((x) => x.userId === p.id);
        return { userId: p.id, name: p.name, email: p.email, role: p.role, employeeNumber: row?.employeeNumber ?? null, hourlyWage: row?.hourlyWage ?? null,
          hourlyCost: row?.hourlyCost ?? null, dailyHours: row?.dailyHours ?? 7.5, wageGroup: row?.wageGroup ?? null, taxNumber: row?.taxNumber ?? null,
          employmentStart: row ? row.employmentStart ?? null : DEMO_EMPLOYMENT[p.id] ?? null };
      }) };
    }
    const payMatch = path.match(/^\/workforce\/pay\/(\d+)$/);
    if (payMatch && method === "PUT") {
      if (!office(me.role)) fail("Tämä kuuluu toimistolle.", 403);
      const userId = Number(payMatch[1]);
      const daily = num(record.dailyHours) ?? 7.5;
      if (daily < 0 || daily > 24) fail("Päivittäinen työaika 0–24 h.");
      const tax = text(record.taxNumber)?.replace(/\s/g, "") ?? null;
      if (tax && !/^\d{12}$/.test(tax)) fail("Veronumerossa on 12 numeroa.");
      const row: Pay = { userId, employeeNumber: text(record.employeeNumber), hourlyWage: num(record.hourlyWage), hourlyCost: num(record.hourlyCost), dailyHours: daily, wageGroup: text(record.wageGroup), taxNumber: tax,
        employmentStart: text(record.employmentStart) };
      s.pay = [...s.pay.filter((p) => p.userId !== userId), row];
      const person = people().find((p) => p.id === userId);
      return { handled: true, result: { ...row, name: person?.name ?? "", email: person?.email ?? "", role: person?.role ?? "TECHNICIAN" } };
    }
    if ((path === "/workforce/supplements" || path === "/workforce/holidays") && method === "GET") {
      if (!office(me.role)) fail("Tämä kuuluu toimistolle.", 403);
      const agreement = demoSettings(db).agreement;
      if (agreement.template === "NONE") fail("Valitse ensin työehtosopimus kohdasta Asetukset > Työehtosopimus.", 409);
      const today = new Date().toISOString().slice(0, 10);
      const history = payrollHistory(today);
      const own = (userId: number): TesEntry[] => [...(history.entries.get(userId) ?? []), ...db.timesheets
        .filter((t) => (t.userId ?? 1) === userId && t.status === "APPROVED")
        .map((t) => ({ date: t.workDate, start: t.startTime, end: t.endTime, hours: t.totalHours }))];
      if (path === "/workforce/supplements") {
        if (!from || !to || to < from) fail("Valitse jakso, enintään kaksi kuukautta.");
        const monday = addDaysIso(from!, -((new Date(`${from}T00:00:00Z`).getUTCDay() + 6) % 7));
        const rows = people().map((p) => {
          const days = tesDays(agreement, own(p.id).filter((e) => e.date >= monday && e.date <= to!)).filter((d) => d.date >= from!);
          if (days.length === 0) return null;
          const t = tesTotal(days);
          return { userId: p.id, name: p.name, ...t, eveningEuro: round(t.evening * agreement.eveningEuro), nightEuro: round(t.night * agreement.nightEuro),
            saturdayEuro: round(t.saturday * agreement.saturdayEuro) };
        }).filter((row) => row !== null);
        return { handled: true, result: rows.sort((a, b) => a!.name.localeCompare(b!.name, "fi")) };
      }
      const currentStart = creditYearStart(today);
      const previousStart = `${Number(currentStart.slice(0, 4)) - 1}-04-01`;
      const rows = people().filter((p) => p.role !== "READ_ONLY").map((p) => {
        const row = s.pay.find((x) => x.userId === p.id);
        const started = row ? row.employmentStart ?? null : DEMO_EMPLOYMENT[p.id] ?? null;
        const worked = new Map<string, number>();
        own(p.id).forEach((e) => worked.set(e.date, (worked.get(e.date) ?? 0) + e.hours));
        const leave: [string, string][] = s.absences.filter((a) => a.userId === p.id && a.status === "APPROVED" && a.kind === "HOLIDAY").map((a) => [a.startDate, a.endDate]);
        const vacation = history.vacations.get(p.id);
        if (vacation) leave.push(vacation);
        const equated = new Set(s.absences.filter((a) => a.userId === p.id && a.status === "APPROVED" && ["HOLIDAY", "SICK", "CHILD_SICK", "TIME_OFF"].includes(a.kind))
          .flatMap((a) => weekdays(a.startDate, a.endDate)));
        if (vacation) weekdays(vacation[0], vacation[1]).forEach((d) => equated.add(d));
        const daily = row?.dailyHours ?? agreement.dailyHours;
        const previous = accrual(agreement, previousStart, addDaysIso(currentStart, -1), worked, equated, daily, started);
        const current = accrual(agreement, currentStart, today, worked, equated, daily, started);
        const taken = leave.filter(([a, b]) => b >= currentStart && a <= today)
          .reduce((sum, [a, b]) => sum + holidayDaysTaken(a < currentStart ? currentStart : a, b > today ? today : b), 0);
        return { userId: p.id, name: p.name, employmentStart: started, perMonth: current.perMonth, previousYearEnd: previous.yearEnd, previousEarned: previous.earnedDays,
          taken, left: previous.earnedDays - taken, currentYearStart: currentStart, currentFullMonths: current.fullMonths, currentEarned: current.earnedDays };
      });
      return { handled: true, result: rows.sort((a, b) => a.name.localeCompare(b.name, "fi")) };
    }
    if (path === "/workforce/rates" && method === "PUT") {
      if (me.role !== "OWNER") fail("Korvaustaksat muuttaa yrityksen omistaja.", 403);
      const next = { kmRate: num(record.kmRate) ?? 0, dailyFull: num(record.dailyFull) ?? 0, dailyPartial: num(record.dailyPartial) ?? 0, meal: num(record.meal) ?? 0 };
      s.rates = next;
      return { handled: true, result: next };
    }
    fail("Toimintoa ei löydy", 404);
  }

  const reportMatch = path.match(/^\/projects\/(\d+)\/report$/);
  if (reportMatch && method === "GET") {
    if (!office(me.role) && me.role !== "READ_ONLY") fail("Raportit tekee toimisto.", 403);
    const job = db.projects.find((p) => p.id === Number(reportMatch[1])) ?? fail("Työtä ei löydy.", 404);
    const rounding = Number(query.get("rounding") ?? 0);
    if (![0, 15, 30, 60].includes(rounding)) fail("Pyöristys on 0, 15, 30 tai 60 minuuttia.");
    const from = query.get("from");
    const to = query.get("to");
    const inPeriod = (d: string | null | undefined) => !d || ((!from || d >= from) && (!to || d <= to));
    const include = new Set((query.get("include") ?? "hours,materials").split(","));
    const sale = query.get("salePrices") === "true";
    const cost = query.get("costPrices") === "true";
    const person = num(query.get("userId"));
    const types = query.getAll("workTypeIds").map(Number);
    const scope = [job, ...(query.get("subJobs") === "true" ? db.projects.filter((p) => p.parentId === job.id) : [])];
    const ids = new Set(scope.map((p) => p.id));
    const codeOf = (id: number) => db.projects.find((p) => p.id === id)?.code ?? "";
    const roundH = (h: number) => (rounding ? Math.round(h / (rounding / 60)) * (rounding / 60) : h);
    const weekday = (d: string) => ["su", "ma", "ti", "ke", "to", "pe", "la"][new Date(`${d}T12:00:00Z`).getUTCDay()];
    const hours = include.has("hours") ? db.timesheets.filter((t) => ids.has(t.projectId) && t.status !== "REJECTED" && inPeriod(t.workDate)
      && (person === null || (t.userId ?? 1) === person) && (!types.length || types.includes(t.workTypeId))).map((t) => {
      const type = db.workTypes.find((w) => w.id === t.workTypeId);
      const h = round(roundH(t.totalHours));
      return { date: t.workDate, weekday: weekday(t.workDate), jobCode: codeOf(t.projectId), person: nameOf(t.userId ?? 1), workType: type?.name ?? t.workTypeName,
        start: t.startTime?.slice(0, 5) ?? null, end: t.endTime?.slice(0, 5) ?? null, hours: h, description: t.description,
        salePrice: sale ? type?.hourlyRate ?? 0 : null, saleAmount: sale ? round(h * (type?.hourlyRate ?? 0)) : null,
        costAmount: cost ? round(h * (s.pay.find((p) => p.userId === (t.userId ?? 1))?.hourlyCost ?? type?.costRate ?? 0)) : null };
    }).sort((a, b) => a.date.localeCompare(b.date)) : [];
    const materials = include.has("materials") ? db.jobMaterials.filter((m) => ids.has(m.projectId)).map((m) => ({
      date: null, jobCode: codeOf(m.projectId), name: m.name, sku: m.sku, quantity: m.quantity, unitCost: cost ? m.unitCost ?? null : null,
      unitPrice: sale ? m.unitPrice : null, saleAmount: sale ? round(m.quantity * m.unitPrice) : null, costAmount: cost && m.unitCost != null ? round(m.quantity * m.unitCost) : null })) : [];
    const expenses = include.has("expenses") ? s.expenses.filter((x) => x.projectId !== null && ids.has(x.projectId) && x.status !== "REJECTED" && inPeriod(x.date)
      && (person === null || x.userId === person)).map((x) => ({ date: x.date, person: nameOf(x.userId), kind: labelOf(demoSettings(db).kinds.expenses, x.kind, EXPENSE_KINDS), quantity: x.quantity,
      detail: x.route ?? x.description, amount: x.amount })) : [];
    const purchases = include.has("purchases") ? (db.purchaseInvoices ?? []).flatMap((inv) => inv.allocations.filter((a) => ids.has(a.projectId) && inPeriod(inv.invoiceDate))
      .map((a) => ({ date: inv.invoiceDate, jobCode: codeOf(a.projectId), supplier: inv.supplierName, invoiceNumber: inv.invoiceNumber,
        description: a.description ?? inv.description, amount: cost ? a.amount : null }))) : [];
    const signoffs = (db.jobHub?.signoffs ?? []).filter((x) => ids.has(x.projectId) && inPeriod(x.signedAt.slice(0, 10)))
      .map((x) => ({ kind: x.kind, description: x.description, signerName: x.signerName, date: x.signedAt.slice(0, 10) }));
    const total = (values: (number | null)[]) => round(values.reduce<number>((a, v) => a + (v ?? 0), 0));
    return { handled: true, result: { jobCode: job.code, jobName: job.name, clientName: job.clientName, siteAddress: job.siteAddress, from, to, roundingMinutes: rounding,
      hours, materials, expenses, purchases, signoffs,
      totals: { hours: total(hours.map((h) => h.hours)), hoursSale: sale ? total(hours.map((h) => h.saleAmount)) : null, hoursCost: cost ? total(hours.map((h) => h.costAmount)) : null,
        materialsSale: sale ? total(materials.map((m) => m.saleAmount)) : null, materialsCost: cost ? total(materials.map((m) => m.costAmount)) : null,
        expenses: total(expenses.map((x) => x.amount)), purchases: cost ? total(purchases.map((p) => p.amount)) : null } } };
  }

  if (path.startsWith("/developer")) {
    if (me.role !== "OWNER") fail("Rajapintaa hallitsee yrityksen omistaja.", 403);
    if (path === "/developer/keys") {
      if (method === "GET") return { handled: true, result: [...s.apiKeys].reverse() };
      const name = text(record.name);
      if (!name) fail("Anna avaimelle nimi.");
      const secret = `kt_demo${Math.random().toString(36).slice(2, 14)}${Math.random().toString(36).slice(2, 14)}`;
      const expiresOn = text(record.expiresOn);
      if (expiresOn && expiresOn <= new Date().toISOString().slice(0, 10)) fail("Voimassaolon pitää päättyä tulevaisuudessa.");
      const key: ApiKey = { id: nextId(), name: name!, prefix: secret.slice(0, 10), access: record.access === "WRITE" ? "WRITE" : "READ", createdByName: me.name,
        createdAt: new Date().toISOString(), lastUsedAt: null, revokedAt: null, expiresAt: expiresOn ? `${expiresOn}T23:59:59` : null };
      s.apiKeys.push(key);
      return { handled: true, result: { key, secret } };
    }
    const keyMatch = path.match(/^\/developer\/keys\/(\d+)$/);
    if (keyMatch && method === "DELETE") {
      const key = s.apiKeys.find((k) => k.id === Number(keyMatch[1])) ?? fail("Avainta ei löydy.", 404);
      key.revokedAt ??= new Date().toISOString();
      return { handled: true, result: undefined };
    }
    if (path === "/developer/webhooks") {
      if (method === "GET") return { handled: true, result: { webhooks: [...s.webhooks].reverse(), deliveries: [...s.deliveries].reverse().slice(0, 50), events: EVENTS } };
      const url = text(record.url) ?? "";
      if (!/^https:\/\/[^\s/]+\.[^\s/]+/.test(url)) fail("Webhookin osoitteen pitää alkaa https://.");
      const events = Array.isArray(record.events) ? (record.events as string[]) : [];
      if (!events.length || !events.every((e) => EVENTS.includes(e))) fail("Valitse tapahtumat.");
      const hook: Hook = { id: nextId(), url, events, active: true, createdByName: me.name, createdAt: new Date().toISOString() };
      s.webhooks.push(hook);
      return { handled: true, result: { hook, secret: `whsec_demo${Math.random().toString(36).slice(2, 18)}` } };
    }
    const hookMatch = path.match(/^\/developer\/webhooks\/(\d+)(\/test)?$/);
    if (hookMatch) {
      const hook = s.webhooks.find((h) => h.id === Number(hookMatch[1])) ?? fail("Webhookia ei löydy.", 404);
      if (method === "DELETE") {
        s.webhooks = s.webhooks.filter((h) => h.id !== hook.id);
        return { handled: true, result: undefined };
      }
      const now = new Date().toISOString();
      s.deliveries.push({ id: nextId(), webhookId: hook.id, event: "ping", status: "DELIVERED", attempts: 1, lastStatusCode: null,
        lastError: "Demo: viestiä ei lähetetty oikeasti.", createdAt: now, deliveredAt: now, nextAttemptAt: now });
      return { handled: true, result: undefined };
    }
    fail("Toimintoa ei löydy", 404);
  }
  return { handled: false };
}
