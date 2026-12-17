import { addDaysIso } from "./schedule";

/** Työehtosopimus as the server keeps it (CompanySettings.Agreement). */
export type Agreement = {
  template: AgreementTemplate;
  dailyHours: number;
  weeklyHours: number;
  overtimeFirstHours: number;
  overtimeFirstPercent: number;
  overtimeLaterPercent: number;
  weeklyOvertimePercent: number;
  eveningStart: string;
  eveningEnd: string;
  eveningEuro: number;
  nightStart: string;
  nightEnd: string;
  nightEuro: number;
  saturdayEuro: number;
  sundayPercent: number;
  holidayDays: number;
  holidayDaysLong: number;
  holidayBonusPercent: number;
  payrollCodes: Partial<Record<Supplement, string>>;
};

export type AgreementTemplate = "NONE" | "LAW" | "CONSTRUCTION" | "BUILDING_SERVICES" | "ELECTRICAL" | "PROPERTY_SERVICES" | "TECHNOLOGY" | "CUSTOM";
export type Supplement = "OT1" | "OT2" | "WEEKLY_OT" | "EVENING" | "NIGHT" | "SATURDAY" | "SUNDAY";

export const SUPPLEMENT_LABELS: Record<Supplement, string> = {
  OT1: "Ylityö, ensimmäiset tunnit", OT2: "Ylityö, seuraavat tunnit", WEEKLY_OT: "Viikkoylityö", EVENING: "Iltatyölisä",
  NIGHT: "Yötyölisä", SATURDAY: "Lauantailisä", SUNDAY: "Sunnuntai- ja pyhätyö",
};

/** Working Hours Act and Annual Holidays Act: the base every template starts from. */
const LAW: Omit<Agreement, "template"> = {
  dailyHours: 8, weeklyHours: 40, overtimeFirstHours: 2, overtimeFirstPercent: 50, overtimeLaterPercent: 100, weeklyOvertimePercent: 50,
  eveningStart: "18:00", eveningEnd: "22:00", eveningEuro: 0, nightStart: "22:00", nightEnd: "06:00", nightEuro: 0,
  saturdayEuro: 0, sundayPercent: 100, holidayDays: 2, holidayDaysLong: 2.5, holidayBonusPercent: 0, payrollCodes: {},
};

/**
 * The agreements a company can start from. The hours and percentages are the common rules; euro
 * amounts change every year in each agreement's pay tables, so they start at 0 for the company to fill in.
 */
export const AGREEMENT_TEMPLATES: { id: AgreementTemplate; name: string; text: string; values: Omit<Agreement, "template"> }[] = [
  { id: "LAW", name: "Työaikalaki ja vuosilomalaki", text: "Lain vähimmäistaso: 8 h päivässä, 40 h viikossa, ylityö 50 % ja 100 %, sunnuntaityö 100 %.", values: LAW },
  { id: "CONSTRUCTION", name: "Rakennusalan TES", text: "Rakennustyöntekijät. 8 h / 40 h, lomaraha 50 %.", values: { ...LAW, holidayBonusPercent: 50 } },
  { id: "BUILDING_SERVICES", name: "Talotekniikka-alan TES (LVI)", text: "LVI- ja talotekniikka-asentajat. 8 h / 40 h, lomaraha 50 %.", values: { ...LAW, holidayBonusPercent: 50 } },
  { id: "ELECTRICAL", name: "Sähköistys- ja sähköasennusalan TES", text: "Sähköasentajat. 8 h / 40 h, lomaraha 50 %.", values: { ...LAW, holidayBonusPercent: 50 } },
  { id: "PROPERTY_SERVICES", name: "Kiinteistöpalvelualan TES", text: "Kiinteistönhoito ja -huolto. 7,5 h / 37,5 h, lomaraha 50 %.", values: { ...LAW, dailyHours: 7.5, weeklyHours: 37.5, holidayBonusPercent: 50 } },
  { id: "TECHNOLOGY", name: "Teknologiateollisuuden TES", text: "Metalli- ja konepajatyö. 8 h / 40 h, lomaraha 50 %.", values: { ...LAW, holidayBonusPercent: 50 } },
  { id: "CUSTOM", name: "Oma sopimus", text: "Yrityksen omat säännöt. Aloittaa lain tasosta, muuta arvot.", values: LAW },
];

export function defaultAgreement(): Agreement {
  return { template: "NONE", ...LAW };
}

export function templateName(id: AgreementTemplate): string {
  return AGREEMENT_TEMPLATES.find((t) => t.id === id)?.name ?? "Ei käytössä";
}

// ---- the same arithmetic as the server (TesRules), for the demo ----

export type TesEntry = { date: string; start?: string | null; end?: string | null; hours: number };
export type TesDay = { date: string; hours: number; normal: number; ot1: number; ot2: number; weeklyOt: number; evening: number; night: number; saturday: number; sunday: number };

const round = (v: number) => Math.round(v * 100) / 100;
const minutes = (hhmm: string) => Number(hhmm.slice(0, 2)) * 60 + Number(hhmm.slice(3, 5));
const weekday = (iso: string) => new Date(`${iso}T00:00:00Z`).getUTCDay();

/** Hours of start–end (past midnight when end is earlier) inside the window from–to. */
export function inWindow(start: string, end: string, from: string, to: string): number {
  const s = minutes(start);
  let e = minutes(end);
  if (e <= s) e += 1440;
  const ws = minutes(from);
  let we = minutes(to);
  if (we <= ws) we += 1440;
  let inside = 0;
  for (const shift of [-1440, 0, 1440]) inside += Math.max(0, Math.min(e, we + shift) - Math.max(s, ws + shift));
  return round(inside / 60);
}

export function tesDays(a: Agreement, entries: TesEntry[]): TesDay[] {
  const byDate = new Map<string, TesEntry[]>();
  for (const e of entries) if (e.hours > 0) byDate.set(e.date, [...(byDate.get(e.date) ?? []), e]);
  const out: TesDay[] = [];
  let week = "";
  let weekNormal = 0;
  for (const date of [...byDate.keys()].sort()) {
    const monday = addDaysIso(date, -((weekday(date) + 6) % 7));
    if (monday !== week) { week = monday; weekNormal = 0; }
    let hours = 0;
    let evening = 0;
    let night = 0;
    for (const e of byDate.get(date)!) {
      hours += e.hours;
      if (e.start && e.end) {
        evening += Math.min(e.hours, inWindow(e.start, e.end, a.eveningStart, a.eveningEnd));
        night += Math.min(e.hours, inWindow(e.start, e.end, a.nightStart, a.nightEnd));
      }
    }
    let normal = Math.min(hours, a.dailyHours);
    const over = hours - normal;
    const ot1 = Math.min(over, a.overtimeFirstHours);
    const room = Math.max(0, a.weeklyHours - weekNormal);
    const weeklyOt = normal - Math.min(normal, room);
    normal -= weeklyOt;
    weekNormal += normal;
    const holiday = weekday(date) === 0 || isChurchHoliday(date);
    out.push({ date, hours: round(hours), normal: round(normal), ot1: round(ot1), ot2: round(over - ot1), weeklyOt: round(weeklyOt),
      evening: round(Math.min(evening, hours)), night: round(Math.min(night, hours)),
      saturday: !holiday && weekday(date) === 6 ? round(hours) : 0, sunday: holiday ? round(hours) : 0 });
  }
  return out;
}

export function tesTotal(days: TesDay[]): Omit<TesDay, "date"> {
  const sum = { hours: 0, normal: 0, ot1: 0, ot2: 0, weeklyOt: 0, evening: 0, night: 0, saturday: 0, sunday: 0 };
  for (const d of days) for (const k of Object.keys(sum) as (keyof typeof sum)[]) sum[k] = round(sum[k] + d[k]);
  return sum;
}

function easter(year: number): string {
  const a = year % 19, b = Math.floor(year / 100), c = year % 100, d = Math.floor(b / 4), e = b % 4, f = Math.floor((b + 8) / 25);
  const g = Math.floor((b - f + 1) / 3), h = (19 * a + b - d - g + 15) % 30, i = Math.floor(c / 4), k = c % 4;
  const l = (32 + 2 * e + 2 * i - h - k) % 7, m = Math.floor((a + 11 * h + 22 * l) / 451);
  const month = Math.floor((h + l - 7 * m + 114) / 31), day = ((h + l - 7 * m + 114) % 31) + 1;
  return `${year}-${String(month).padStart(2, "0")}-${String(day).padStart(2, "0")}`;
}

/** Church holidays, May Day and Independence Day: paid like Sunday work. */
export function isChurchHoliday(iso: string): boolean {
  const md = iso.slice(5);
  if (["01-01", "01-06", "05-01", "12-06", "12-25", "12-26"].includes(md)) return true;
  const e = easter(Number(iso.slice(0, 4)));
  if ([addDaysIso(e, -2), e, addDaysIso(e, 1), addDaysIso(e, 39), addDaysIso(e, 49)].includes(iso)) return true;
  if (weekday(iso) === 6) {
    const m = Number(iso.slice(5, 7)), d = Number(iso.slice(8));
    if (m === 6 && d >= 20 && d <= 26) return true;
    if ((m === 10 && d === 31) || (m === 11 && d <= 6)) return true;
  }
  return false;
}

function isEve(iso: string): boolean {
  const m = Number(iso.slice(5, 7)), d = Number(iso.slice(8));
  return iso.slice(5) === "12-24" || iso === addDaysIso(easter(Number(iso.slice(0, 4))), -1) || (weekday(iso) === 5 && m === 6 && d >= 19 && d <= 25);
}

/** The holiday credit year (1.4.–31.3.) containing the date. */
export function creditYearStart(iso: string): string {
  const year = Number(iso.slice(0, 4));
  return iso.slice(5) < "04-01" ? `${year - 1}-04-01` : `${year}-04-01`;
}

export type Accrual = { yearStart: string; yearEnd: string; fullMonths: number; perMonth: number; earnedDays: number };

/** Holiday days earned in a credit year up to a date: 14 days or 35 hours make a full month. */
export function accrual(a: Agreement, yearStart: string, asOf: string, worked: Map<string, number>, equated: Set<string>,
  dailyHours: number, employmentStart: string | null): Accrual {
  const yearEnd = addDaysIso(`${Number(yearStart.slice(0, 4)) + 1}-04-01`, -1);
  const last = asOf < yearEnd ? asOf : yearEnd;
  const longService = employmentStart != null && employmentStart <= `${Number(yearEnd.slice(0, 4)) - 1}-03-31`;
  const perMonth = longService ? a.holidayDaysLong : a.holidayDays;
  let full = 0;
  for (let first = yearStart; first <= last; first = nextMonth(first)) {
    const monthEnd = addDaysIso(nextMonth(first), -1);
    if (employmentStart && monthEnd < employmentStart) continue;
    let days = 0;
    let hours = 0;
    for (let d = first; d <= monthEnd && d <= last; d = addDaysIso(d, 1)) {
      const h = worked.get(d) ?? 0;
      if (h > 0) { days++; hours += h; } else if (equated.has(d)) { days++; hours += dailyHours; }
    }
    if (days >= 14 || hours >= 35) full++;
  }
  return { yearStart, yearEnd, fullMonths: full, perMonth, earnedDays: Math.ceil(round(perMonth * full)) };
}

function nextMonth(iso: string): string {
  const y = Number(iso.slice(0, 4)), m = Number(iso.slice(5, 7));
  return m === 12 ? `${y + 1}-01-01` : `${y}-${String(m + 1).padStart(2, "0")}-01`;
}

/** Days of annual holiday used between two dates: Monday to Saturday, not holidays or eves. */
export function holidayDaysTaken(from: string, to: string): number {
  let days = 0;
  for (let d = from; d <= to; d = addDaysIso(d, 1)) if (weekday(d) !== 0 && !isChurchHoliday(d) && !isEve(d)) days++;
  return days;
}
