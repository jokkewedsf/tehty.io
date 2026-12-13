export const DAY_START_MIN = 7 * 60;
export const DAY_END_MIN = 18 * 60;
export const SLOT_MINUTES = 30;
export const DEFAULT_VISIT_MINUTES = 120;

export type Technician = {
  id: number;
  name: string;
  color: string;
  phone: string;
};

export type ChecklistItem = {
  id: string;
  label: string;
  done: boolean;
};

export type JobPhoto = {
  id: string;
  kind: "BEFORE" | "AFTER";
  dataUrl: string;
  createdAt: string;
};

export type SlotMove = {
  technicianId: number;
  date: string;
  startMinutes: number;
};

export type BookedVisit = {
  id: number;
  technicianId: number | null;
  scheduledStart: string | null;
  scheduledEnd: string | null;
};

export const TECHNICIANS: Technician[] = [
  { id: 2, name: "Mika Korhonen", color: "#1f4d3a", phone: "040 111 2201" },
  { id: 3, name: "Aino Virtanen", color: "#234056", phone: "040 111 2202" },
  { id: 4, name: "Leo Nieminen", color: "#8a5a12", phone: "040 111 2203" },
  { id: 5, name: "Sara Leppänen", color: "#8f2d24", phone: "040 111 2204" },
];

const WEEKDAYS = ["ma", "ti", "ke", "to", "pe", "la", "su"];

export function defaultChecklist(): ChecklistItem[] {
  return [
    { id: "suojaus", label: "Suojaukset paikallaan", done: false },
    { id: "materiaalit", label: "Materiaalit tarkistettu", done: false },
    { id: "asiakas", label: "Asiakas ohjeistettu", done: false },
    { id: "siivous", label: "Jälkisiivous tehty", done: false },
  ];
}

export function blankVisit() {
  return {
    technicianId: null as number | null,
    scheduledStart: null as string | null,
    scheduledEnd: null as string | null,
    visitStatus: null as string | null,
    fieldNotes: null as string | null,
    checklist: defaultChecklist(),
    photos: [] as JobPhoto[],
    signatureName: null as string | null,
    signatureData: null as string | null,
    signedAt: null as string | null,
  };
}

export function timeSlots(): number[] {
  const slots: number[] = [];
  for (let minute = DAY_START_MIN; minute < DAY_END_MIN; minute += SLOT_MINUTES) slots.push(minute);
  return slots;
}

export function formatClock(minutes: number): string {
  const hh = Math.floor(minutes / 60);
  const mm = minutes % 60;
  return `${String(hh).padStart(2, "0")}:${String(mm).padStart(2, "0")}`;
}

export function formatStamp(date: string, minutes: number): string {
  return `${date}T${formatClock(minutes)}`;
}

export function toApiStamp(value: string | null): string | null {
  if (!value) return null;
  const [date, time = "00:00"] = value.split("T");
  const [hh = "00", mm = "00"] = time.split(":");
  return `${date}T${hh.padStart(2, "0")}:${mm.padStart(2, "0")}:00`;
}

export function stampDate(value: string): string {
  return value.slice(0, 10);
}

export function stampMinutes(value: string): number {
  const time = value.split("T")[1] ?? "00:00";
  const [hh, mm] = time.split(":");
  return Number(hh) * 60 + Number(mm);
}

function utcDay(iso: string): number {
  const [year, month, day] = iso.split("-").map(Number);
  return Date.UTC(year, month - 1, day) / 86400000;
}

export function addDaysIso(iso: string, days: number): string {
  const [year, month, day] = iso.split("-").map(Number);
  const date = new Date(Date.UTC(year, month - 1, day + days));
  return date.toISOString().slice(0, 10);
}

export function durationMinutes(start: string, end: string): number {
  return (utcDay(stampDate(end)) - utcDay(stampDate(start))) * 24 * 60 + stampMinutes(end) - stampMinutes(start);
}

export function isScheduled(visit: BookedVisit): boolean {
  return Boolean(visit.technicianId && visit.scheduledStart && visit.scheduledEnd);
}

function snap(minutes: number): number {
  return Math.round(minutes / SLOT_MINUTES) * SLOT_MINUTES;
}

export function moveVisit(start: string, end: string, move: SlotMove): { scheduledStart: string; scheduledEnd: string; technicianId: number } {
  const duration = Math.max(SLOT_MINUTES, durationMinutes(start, end));
  let startMinutes = snap(move.startMinutes);
  if (startMinutes < DAY_START_MIN) startMinutes = DAY_START_MIN;
  let endMinutes = startMinutes + duration;
  if (endMinutes > DAY_END_MIN) {
    endMinutes = DAY_END_MIN;
    startMinutes = Math.max(DAY_START_MIN, endMinutes - duration);
  }
  return {
    technicianId: move.technicianId,
    scheduledStart: formatStamp(move.date, startMinutes),
    scheduledEnd: formatStamp(move.date, endMinutes),
  };
}

export function placeVisit(visit: BookedVisit, move: SlotMove): { scheduledStart: string; scheduledEnd: string; technicianId: number } {
  if (visit.scheduledStart && visit.scheduledEnd) return moveVisit(visit.scheduledStart, visit.scheduledEnd, move);
  let startMinutes = snap(move.startMinutes);
  if (startMinutes < DAY_START_MIN) startMinutes = DAY_START_MIN;
  if (startMinutes > DAY_END_MIN - DEFAULT_VISIT_MINUTES) startMinutes = DAY_END_MIN - DEFAULT_VISIT_MINUTES;
  return {
    technicianId: move.technicianId,
    scheduledStart: formatStamp(move.date, startMinutes),
    scheduledEnd: formatStamp(move.date, startMinutes + DEFAULT_VISIT_MINUTES),
  };
}

export function resizeVisit(start: string, endMinutes: number): string {
  const snapped = snap(endMinutes);
  const minEnd = stampMinutes(start) + SLOT_MINUTES;
  const clamped = Math.min(DAY_END_MIN, Math.max(minEnd, snapped));
  return formatStamp(stampDate(start), clamped);
}

export function overlaps(startA: string, endA: string, startB: string, endB: string): boolean {
  const a0 = utcDay(stampDate(startA)) * 1440 + stampMinutes(startA);
  const a1 = utcDay(stampDate(endA)) * 1440 + stampMinutes(endA);
  const b0 = utcDay(stampDate(startB)) * 1440 + stampMinutes(startB);
  const b1 = utcDay(stampDate(endB)) * 1440 + stampMinutes(endB);
  return a0 < b1 && b0 < a1;
}

export function conflicts(visits: BookedVisit[], candidate: BookedVisit): BookedVisit[] {
  if (!candidate.technicianId || !candidate.scheduledStart || !candidate.scheduledEnd) return [];
  return visits.filter((visit) => visit.id !== candidate.id
    && visit.technicianId === candidate.technicianId
    && visit.scheduledStart
    && visit.scheduledEnd
    && overlaps(candidate.scheduledStart!, candidate.scheduledEnd!, visit.scheduledStart, visit.scheduledEnd));
}

export function weekStartMonday(iso: string): string {
  const [year, month, day] = iso.split("-").map(Number);
  const date = new Date(Date.UTC(year, month - 1, day));
  const weekday = date.getUTCDay() || 7;
  date.setUTCDate(date.getUTCDate() - (weekday - 1));
  return date.toISOString().slice(0, 10);
}

export function weekDates(iso: string): string[] {
  const start = weekStartMonday(iso);
  return Array.from({ length: 7 }, (_, index) => addDaysIso(start, index));
}

export function weekdayShort(iso: string): string {
  const [year, month, day] = iso.split("-").map(Number);
  const weekday = new Date(Date.UTC(year, month - 1, day)).getUTCDay() || 7;
  return WEEKDAYS[weekday - 1];
}

export function isoWeek(iso: string): { week: number; weekYear: number } {
  const [year, month, day] = iso.split("-").map(Number);
  const date = new Date(Date.UTC(year, month - 1, day));
  const weekday = date.getUTCDay() || 7;
  date.setUTCDate(date.getUTCDate() + 4 - weekday);
  const weekYear = date.getUTCFullYear();
  const yearStart = new Date(Date.UTC(weekYear, 0, 1));
  const week = Math.ceil((((date.getTime() - yearStart.getTime()) / 86400000) + 1) / 7);
  return { week, weekYear };
}

function pad(year: number, month: number, day: number): string {
  return `${year}-${String(month).padStart(2, "0")}-${String(day).padStart(2, "0")}`;
}

export function easterSunday(year: number): string {
  const a = year % 19;
  const b = Math.floor(year / 100);
  const c = year % 100;
  const d = Math.floor(b / 4);
  const e = b % 4;
  const f = Math.floor((b + 8) / 25);
  const g = Math.floor((b - f + 1) / 3);
  const h = (19 * a + b - d - g + 15) % 30;
  const i = Math.floor(c / 4);
  const k = c % 4;
  const l = (32 + 2 * e + 2 * i - h - k) % 7;
  const m = Math.floor((a + 11 * h + 22 * l) / 451);
  const month = Math.floor((h + l - 7 * m + 114) / 31);
  const day = ((h + l - 7 * m + 114) % 31) + 1;
  return pad(year, month, day);
}

function saturdayBetween(year: number, month: number, from: number, to: number): string {
  for (let day = from; day <= to; day += 1) {
    const date = new Date(Date.UTC(year, month - 1, day));
    if (date.getUTCDay() === 6) return date.toISOString().slice(0, 10);
  }
  return pad(year, month, from);
}

export function finnishHolidays(year: number): { date: string; name: string }[] {
  const easter = easterSunday(year);
  const midsummer = saturdayBetween(year, 6, 20, 26);
  const allSaints = saturdayBetween(year, 10, 31, 37);
  return [
    { date: pad(year, 1, 1), name: "Uudenvuodenpäivä" },
    { date: pad(year, 1, 6), name: "Loppiainen" },
    { date: addDaysIso(easter, -2), name: "Pitkäperjantai" },
    { date: easter, name: "Pääsiäispäivä" },
    { date: addDaysIso(easter, 1), name: "2. pääsiäispäivä" },
    { date: pad(year, 5, 1), name: "Vappu" },
    { date: addDaysIso(easter, 39), name: "Helatorstai" },
    { date: addDaysIso(midsummer, -1), name: "Juhannusaatto" },
    { date: midsummer, name: "Juhannuspäivä" },
    { date: allSaints, name: "Pyhäinpäivä" },
    { date: pad(year, 12, 6), name: "Itsenäisyyspäivä" },
    { date: pad(year, 12, 24), name: "Jouluaatto" },
    { date: pad(year, 12, 25), name: "Joulupäivä" },
    { date: pad(year, 12, 26), name: "Tapaninpäivä" },
  ];
}

export function holidayName(iso: string): string | null {
  const year = Number(iso.slice(0, 4));
  return finnishHolidays(year).find((item) => item.date === iso)?.name ?? null;
}

/** Hours between two clock times on one work day; an end of 00:00 means midnight at the end of the day. */
export function hoursFromClock(startTime: string, endTime: string): number {
  const [sh, sm] = startTime.split(":").map(Number);
  const [eh, em] = endTime.split(":").map(Number);
  const endMinutes = eh === 0 && em === 0 ? 24 * 60 : eh * 60 + em;
  const minutes = endMinutes - (sh * 60 + sm);
  return Math.round((minutes / 60) * 100) / 100;
}

export type TimerEntry = {
  workDate: string;
  startTime: string;
  endTime: string;
  totalHours: number;
  /** The moment this entry ends, as ISO; a retry after a failed save resumes the timer from here. */
  endsAt: string;
};

/**
 * Turns a running timer into timesheet entries, one per calendar day. Hours are stored to
 * the minute, so the start is floored to its minute and the end is the minute it was stopped
 * in, but never less than one minute after the start: a timer stopped within the minute it
 * started logs one minute instead of a zero-length entry that the backend (and the browser
 * demo) would reject. Work that crosses midnight is split there; the first day's entry ends
 * at "00:00", which the backend reads as midnight at the end of that day.
 */
export function timerEntries(startedAt: string, endedAt: string): TimerEntry[] {
  const startMs = Date.parse(startedAt);
  const endMs = Date.parse(endedAt);
  if (!Number.isFinite(startMs) || !Number.isFinite(endMs) || endMs < startMs) throw new Error("Lopetusajan pitää olla aloituksen jälkeen");
  const start = new Date(startMs);
  start.setSeconds(0, 0);
  const end = new Date(endMs);
  end.setSeconds(0, 0);
  if (end.getTime() <= start.getTime()) end.setTime(start.getTime() + 60000);
  const entries: TimerEntry[] = [];
  let cursor = start;
  while (cursor.getTime() < end.getTime()) {
    const midnight = new Date(cursor.getFullYear(), cursor.getMonth(), cursor.getDate() + 1);
    const segmentEnd = midnight.getTime() < end.getTime() ? midnight : end;
    const startTime = localClock(cursor);
    const endTime = localClock(segmentEnd);
    entries.push({
      workDate: localDate(cursor),
      startTime,
      endTime,
      totalHours: hoursFromClock(startTime, endTime),
      endsAt: segmentEnd.toISOString(),
    });
    cursor = segmentEnd;
  }
  return entries;
}

/** Timer readout: "mm:ss" under an hour, "h:mm:ss" from an hour up. */
export function formatElapsed(ms: number): string {
  const total = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = total % 60;
  const mmss = `${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}`;
  return hours > 0 ? `${hours}:${mmss}` : mmss;
}

/**
 * A moment as local wall-clock time without a zone ("2026-12-13T08:51:00"), the same
 * shape as the schedule's stamps. The backend stores these as LocalDateTime, so sending
 * toISOString() (UTC) would store and show the UTC clock.
 */
export function localStamp(value: Date = new Date()): string {
  return `${localDate(value)}T${localClock(value)}:${String(value.getSeconds()).padStart(2, "0")}`;
}

/**
 * "YYYY-MM-DD HH:mm" for a stored stamp. A stamp with a zone (Z or an offset) is
 * converted to the viewer's local time; a zone-less stamp is already local wall time.
 */
export function displayStamp(value: string | null | undefined): string {
  if (!value) return "";
  if (/(Z|[+-]\d{2}:?\d{2})$/.test(value)) {
    const parsed = new Date(value);
    if (!Number.isNaN(parsed.getTime())) return `${localDate(parsed)} ${localClock(parsed)}`;
  }
  return value.slice(0, 16).replace("T", " ");
}

function localDate(value: Date): string {
  return `${value.getFullYear()}-${String(value.getMonth() + 1).padStart(2, "0")}-${String(value.getDate()).padStart(2, "0")}`;
}

function localClock(value: Date): string {
  return `${String(value.getHours()).padStart(2, "0")}:${String(value.getMinutes()).padStart(2, "0")}`;
}

export function blockGeometry(start: string, end: string): { left: number; width: number } {
  const span = DAY_END_MIN - DAY_START_MIN;
  const startMin = Math.min(DAY_END_MIN, Math.max(DAY_START_MIN, stampMinutes(start)));
  const endMin = Math.min(DAY_END_MIN, Math.max(startMin + SLOT_MINUTES, stampMinutes(end)));
  return {
    left: ((startMin - DAY_START_MIN) / span) * 100,
    width: ((endMin - startMin) / span) * 100,
  };
}
