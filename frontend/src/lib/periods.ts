/**
 * Pay periods (palkanmaksukausi) and flex-time periods (liukuman seurantajakso), as in Asetukset >
 * Palkanmaksu ja liukuma. Dates are ISO strings (YYYY-MM-DD) in local time.
 */
export type PayPeriod = "MONTH" | "TWO_WEEKS" | "WEEK";
export type FlexPeriod = "WEEK" | "MONTH" | "QUARTER" | "YEAR";
export type Range = { from: string; to: string; label: string };

const MONTHS = ["tammikuu", "helmikuu", "maaliskuu", "huhtikuu", "toukokuu", "kesäkuu", "heinäkuu", "elokuu", "syyskuu", "lokakuu", "marraskuu", "joulukuu"];

function parse(iso: string): Date {
  const [y, m, d] = iso.slice(0, 10).split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d));
}

function iso(date: Date): string {
  return date.toISOString().slice(0, 10);
}

function addDays(date: Date, days: number): Date {
  return new Date(date.getTime() + days * 86400000);
}

function fi(date: Date): string {
  return `${date.getUTCDate()}.${date.getUTCMonth() + 1}.`;
}

/** Monday of the week the date falls in (Finnish weeks start on Monday). */
function monday(date: Date): Date {
  return addDays(date, -((date.getUTCDay() + 6) % 7));
}

function monthRange(date: Date): Range {
  const y = date.getUTCFullYear();
  const m = date.getUTCMonth();
  return { from: iso(new Date(Date.UTC(y, m, 1))), to: iso(new Date(Date.UTC(y, m + 1, 0))), label: `${MONTHS[m]} ${y}` };
}

/** The pay period containing the date; two-week and week periods run on from the anchor day. */
export function payPeriodOf(kind: PayPeriod, anchor: string | null, today: string): Range {
  const day = parse(today);
  if (kind === "MONTH" || !anchor) return monthRange(day);
  const length = kind === "WEEK" ? 7 : 14;
  const start = parse(anchor);
  const steps = Math.floor((day.getTime() - start.getTime()) / 86400000 / length);
  const from = addDays(start, steps * length);
  const to = addDays(from, length - 1);
  return { from: iso(from), to: iso(to), label: `${fi(from)}–${fi(to)}${to.getUTCFullYear()}` };
}

/** The pay period before the one containing the date (the one usually paid next). */
export function previousPayPeriod(kind: PayPeriod, anchor: string | null, today: string): Range {
  const current = payPeriodOf(kind, anchor, today);
  return payPeriodOf(kind, anchor, iso(addDays(parse(current.from), -1)));
}

/** The flex-time period containing the date. */
export function flexPeriodOf(kind: FlexPeriod, today: string): Range {
  const day = parse(today);
  const y = day.getUTCFullYear();
  if (kind === "WEEK") {
    const from = monday(day);
    const to = addDays(from, 6);
    return { from: iso(from), to: iso(to), label: `viikko ${fi(from)}–${fi(to)}` };
  }
  if (kind === "QUARTER") {
    const q = Math.floor(day.getUTCMonth() / 3);
    return { from: iso(new Date(Date.UTC(y, q * 3, 1))), to: iso(new Date(Date.UTC(y, q * 3 + 3, 0))), label: `${q + 1}. neljännes ${y}` };
  }
  if (kind === "YEAR") return { from: `${y}-01-01`, to: `${y}-12-31`, label: `vuosi ${y}` };
  return monthRange(day);
}

export const PAY_PERIOD_LABELS: Record<PayPeriod, string> = { MONTH: "Kuukausi", TWO_WEEKS: "Kaksi viikkoa", WEEK: "Viikko" };
export const FLEX_PERIOD_LABELS: Record<FlexPeriod, string> = { WEEK: "Viikko", MONTH: "Kuukausi", QUARTER: "Vuosineljännes", YEAR: "Vuosi" };
