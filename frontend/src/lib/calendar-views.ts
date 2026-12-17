import { addDaysIso, stampDate, weekDates } from "./schedule";

/** The calendar views a user can pick in Kalenterit. */
export type CalendarView = "day" | "week" | "month" | "timeline" | "list" | "board";

export const CALENDAR_VIEWS: { id: CalendarView; label: string; hint: string }[] = [
  { id: "day", label: "Päivä", hint: "Asentajat ja kellonajat, vedä ja venytä" },
  { id: "week", label: "Viikko", hint: "Asentajat ja viikon päivät" },
  { id: "month", label: "Kuukausi", hint: "Koko kuukausi yhdellä silmäyksellä" },
  { id: "timeline", label: "Aikajana", hint: "Neljä viikkoa asentajittain, pitkät työt palkkeina" },
  { id: "list", label: "Lista", hint: "Tulevat käynnit päivittäin, sopii puhelimeen" },
  { id: "board", label: "Taulu", hint: "Työt tilan mukaan sarakkeissa" },
];

const STORAGE_KEY = "kentta.calendar-view";

export function isCalendarView(value: unknown): value is CalendarView {
  return CALENDAR_VIEWS.some((view) => view.id === value);
}

/** The view the user picked last on this device, or the week view. */
export function savedView(): CalendarView {
  try {
    const value = window.localStorage.getItem(STORAGE_KEY);
    return isCalendarView(value) ? value : "week";
  } catch {
    return "week";
  }
}

export function saveView(view: CalendarView) {
  try { window.localStorage.setItem(STORAGE_KEY, view); } catch { /* private mode: not remembered */ }
}

/** How far the arrows move in each view. */
export function stepCursor(view: CalendarView, iso: string, direction: 1 | -1): string {
  if (view === "day") return addDaysIso(iso, direction);
  if (view === "month") return addMonthsIso(iso, direction);
  return addDaysIso(iso, 7 * direction);
}

export function addMonthsIso(iso: string, months: number): string {
  const [year, month, day] = iso.split("-").map(Number);
  const target = new Date(Date.UTC(year, month - 1 + months, 1));
  const last = new Date(Date.UTC(target.getUTCFullYear(), target.getUTCMonth() + 1, 0)).getUTCDate();
  target.setUTCDate(Math.min(day, last));
  return target.toISOString().slice(0, 10);
}

/** The weeks (Monday first) that cover the month of the date: 4 to 6 rows of 7 dates. */
export function monthWeeks(iso: string): string[][] {
  const first = `${iso.slice(0, 8)}01`;
  const weeks: string[][] = [];
  let monday = weekDates(first)[0];
  while (weeks.length === 0 || monday.slice(0, 7) === iso.slice(0, 7)) {
    weeks.push(weekDates(monday));
    monday = addDaysIso(monday, 7);
  }
  return weeks;
}

/** The dates on screen in each view, for loading busy times. */
export function visibleRange(view: CalendarView, iso: string): [string, string] {
  if (view === "day") return [iso, addDaysIso(iso, 1)];
  if (view === "month") {
    const weeks = monthWeeks(iso);
    return [weeks[0][0], addDaysIso(weeks[weeks.length - 1][6], 1)];
  }
  const monday = weekDates(iso)[0];
  if (view === "timeline") return [monday, addDaysIso(monday, 28)];
  if (view === "list") return [iso, addDaysIso(iso, 14)];
  return [monday, addDaysIso(monday, 7)];
}

/** Does a visit touch the date (a visit can span several days)? */
export function onDate(visit: { scheduledStart?: string | null; scheduledEnd?: string | null }, iso: string): boolean {
  if (!visit.scheduledStart) return false;
  const start = stampDate(visit.scheduledStart);
  const end = visit.scheduledEnd ? stampDate(visit.scheduledEnd) : start;
  return start <= iso && iso <= (end < start ? start : end);
}

export type Bar<T> = { item: T; from: number; to: number; lane: number };

/**
 * Bars on a day axis for the timeline: each visit from its first to its last day on screen, put on the
 * first lane where it does not overlap another (so a person with two jobs on one day gets two lanes).
 */
export function packBars<T extends { scheduledStart?: string | null; scheduledEnd?: string | null }>(items: T[], days: string[]): { bars: Bar<T>[]; lanes: number } {
  const first = days[0];
  const last = days[days.length - 1];
  const placed = items
    .filter((item) => item.scheduledStart)
    .map((item) => {
      const start = stampDate(item.scheduledStart!);
      const endRaw = item.scheduledEnd ? stampDate(item.scheduledEnd) : start;
      const end = endRaw < start ? start : endRaw;
      return { item, start, end };
    })
    .filter(({ start, end }) => end >= first && start <= last)
    .sort((a, b) => a.start.localeCompare(b.start) || b.end.localeCompare(a.end));
  const laneEnds: string[] = [];
  const bars: Bar<T>[] = [];
  for (const { item, start, end } of placed) {
    let lane = laneEnds.findIndex((laneEnd) => laneEnd < start);
    if (lane < 0) { lane = laneEnds.length; laneEnds.push(end); } else { laneEnds[lane] = end; }
    bars.push({ item, from: days.indexOf(start < first ? first : start), to: days.indexOf(end > last ? last : end), lane });
  }
  return { bars, lanes: Math.max(1, laneEnds.length) };
}

const MONTHS = ["tammikuu", "helmikuu", "maaliskuu", "huhtikuu", "toukokuu", "kesäkuu", "heinäkuu", "elokuu", "syyskuu", "lokakuu", "marraskuu", "joulukuu"];

export function monthName(iso: string): string {
  return `${MONTHS[Number(iso.slice(5, 7)) - 1]} ${iso.slice(0, 4)}`;
}
