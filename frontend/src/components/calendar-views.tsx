"use client";

import { useEffect, useRef, useState, type DragEvent } from "react";
import { CalendarDays, CalendarRange, Check, ChevronDown, Columns3, Flag, GanttChart, List, Rows3 } from "lucide-react";
import { CALENDAR_VIEWS, monthWeeks, onDate, packBars, type CalendarView } from "@/lib/calendar-views";
import { addDaysIso, formatClock, holidayName, stampDate, stampMinutes, weekDates, weekdayShort, type Technician } from "@/lib/schedule";
import { todayIso } from "@/lib/money";
import type { Project } from "@/lib/types";

const ICONS: Record<CalendarView, typeof CalendarDays> = {
  day: Rows3, week: Columns3, month: CalendarDays, timeline: GanttChart, list: List, board: CalendarRange,
};

/** The "Näkymä" menu: which calendar to show. The choice is remembered on the device. */
export function CalendarViewMenu({ value, onChange }: { value: CalendarView; onChange: (view: CalendarView) => void }) {
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const close = (event: MouseEvent | KeyboardEvent) => {
      if (event instanceof KeyboardEvent ? event.key === "Escape" : !box.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", close);
    document.addEventListener("keydown", close);
    return () => { document.removeEventListener("mousedown", close); document.removeEventListener("keydown", close); };
  }, [open]);
  const current = CALENDAR_VIEWS.find((view) => view.id === value) ?? CALENDAR_VIEWS[1];
  const Icon = ICONS[current.id];
  return (
    <div className="view-menu" ref={box}>
      <button type="button" className="ghost-button view-menu-button" aria-haspopup="true" aria-expanded={open} onClick={() => setOpen((v) => !v)}>
        <Icon size={17} aria-hidden="true" /> <span>Näkymä: <b>{current.label}</b></span> <ChevronDown size={16} aria-hidden="true" />
      </button>
      {open && (
        <ul className="view-menu-list" aria-label="Kalenterinäkymä">
          {CALENDAR_VIEWS.map((view) => {
            const ItemIcon = ICONS[view.id];
            return (
              <li key={view.id}>
                <button type="button" aria-pressed={view.id === value} className={view.id === value ? "active" : ""} onClick={() => { onChange(view.id); setOpen(false); }}>
                  <ItemIcon size={18} aria-hidden="true" />
                  <span><b>{view.label}</b><small>{view.hint}</small></span>
                  {view.id === value && <Check size={16} aria-hidden="true" />}
                </button>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}

type ViewProps = {
  cursor: string;
  jobs: Project[];
  techs: Technician[];
  colorOf: (category: string | null | undefined) => string | null;
  onSelect: (id: number) => void;
};

const dragId = (event: DragEvent) => Number(event.dataTransfer.getData("text/plain"));

/** Month: one cell per day with the day's visits; a click on the date opens the day. */
export function MonthView({ cursor, jobs, techs, colorOf, onSelect, onOpenDay, onDropDate }: ViewProps & {
  onOpenDay: (iso: string) => void;
  onDropDate: (id: number, iso: string) => void;
}) {
  const today = todayIso();
  const month = cursor.slice(0, 7);
  const colorOfTech = (id: number | null) => techs.find((tech) => tech.id === id)?.color ?? "var(--line)";
  return (
    <div className="month-grid" role="group" aria-label="Kuukausi">
      {weekDates(cursor).map((date) => <div className="month-head" key={date} aria-hidden="true">{weekdayShort(date)}</div>)}
      {monthWeeks(cursor).flat().map((date) => {
        const dayJobs = jobs.filter((job) => job.technicianId && onDate(job, date))
          .sort((a, b) => (a.scheduledStart ?? "").localeCompare(b.scheduledStart ?? ""));
        const holiday = holidayName(date);
        return (
          <div key={date}
            className={`month-cell${date.slice(0, 7) !== month ? " is-other" : ""}${date === today ? " is-today" : ""}${holiday ? " holiday" : ""}`}
            onDragOver={(event) => event.preventDefault()} onDrop={(event) => { event.preventDefault(); onDropDate(dragId(event), date); }}>
            <button type="button" className="month-date" onClick={() => onOpenDay(date)} aria-label={`Avaa päivä ${date}`}>
              {Number(date.slice(8))}{holiday && <small>{holiday}</small>}
            </button>
            {dayJobs.slice(0, 4).map((job) => (
              <button type="button" key={job.id} className="month-chip" draggable onDragStart={(event) => event.dataTransfer.setData("text/plain", String(job.id))}
                onClick={() => onSelect(job.id)} title={`${job.name} · ${techs.find((tech) => tech.id === job.technicianId)?.name ?? ""}`}
                style={{ borderLeftColor: colorOf(job.category) ?? colorOfTech(job.technicianId) }}>
                {stampDate(job.scheduledStart!) === date && <b>{formatClock(stampMinutes(job.scheduledStart!))}</b>} {job.name}
              </button>
            ))}
            {dayJobs.length > 4 && <button type="button" className="month-more" onClick={() => onOpenDay(date)}>+{dayJobs.length - 4} muuta</button>}
            {jobs.filter((job) => job.details?.deliveryDate === date).map((job) => (
              <button type="button" key={`d-${job.id}`} className="month-deadline" onClick={() => onSelect(job.id)} title={`Toimitusaika: ${job.name}`}>
                <Flag size={12} aria-hidden="true" /> {job.code} toimitus
              </button>
            ))}
          </div>
        );
      })}
    </div>
  );
}

/** Timeline: four weeks, a row per person, each visit a bar from its first to its last day. */
export function TimelineView({ cursor, jobs, techs, colorOf, onSelect, onDropDay }: ViewProps & {
  onDropDay: (id: number, technicianId: number, iso: string) => void;
}) {
  const monday = weekDates(cursor)[0];
  const days = Array.from({ length: 28 }, (_, index) => addDaysIso(monday, index));
  const today = todayIso();
  let row = 2;
  return (
    <div className="timeline-scroll">
      <div className="resource-grid timeline-grid" style={{ gridTemplateColumns: "minmax(140px, 180px) repeat(28, minmax(28px, 1fr))" }}>
        <div className="rg-head" />
        {days.map((date) => {
          const weekday = new Date(`${date}T00:00:00`).getDay();
          return (
            <div key={date} className={`rg-head${date === today ? " is-today" : ""}${weekday === 0 || weekday === 6 || holidayName(date) ? " is-weekend" : ""}`} title={holidayName(date) ?? undefined}>
              <span>{weekdayShort(date)}</span><b>{Number(date.slice(8))}</b>
            </div>
          );
        })}
        {techs.map((tech) => {
          const { bars, lanes } = packBars(jobs.filter((job) => job.technicianId === tech.id), days);
          const first = row;
          row += lanes;
          return [
            <div key={`n-${tech.id}`} className="rg-name" style={{ gridRow: `${first} / span ${lanes}` }}><i className="tech-dot" style={{ background: tech.color }} />{tech.name}</div>,
            ...days.map((date, index) => (
              <div key={`d-${tech.id}-${date}`} className="timeline-drop" style={{ gridRow: `${first} / span ${lanes}`, gridColumn: index + 2 }}
                onDragOver={(event) => event.preventDefault()} onDrop={(event) => { event.preventDefault(); onDropDay(dragId(event), tech.id, date); }} />
            )),
            ...bars.map((bar) => (
              <button type="button" key={`b-${bar.item.id}`} className="rg-booking timeline-bar" draggable
                onDragStart={(event) => event.dataTransfer.setData("text/plain", String(bar.item.id))}
                style={{ gridRow: first + bar.lane, gridColumn: `${bar.from + 2} / ${bar.to + 3}`, boxShadow: `inset 6px 0 0 ${colorOf(bar.item.category) ?? tech.color}` }}
                title={`${bar.item.name} · ${bar.item.clientName}`} onClick={() => onSelect(bar.item.id)}>
                {bar.item.name}
              </button>
            )),
          ];
        })}
      </div>
    </div>
  );
}

/** List: the coming two weeks day by day, the easiest view on a phone. */
export function ListView({ cursor, jobs, techs, colorOf, onSelect }: ViewProps) {
  const days = Array.from({ length: 14 }, (_, index) => addDaysIso(cursor, index));
  const shown = days.map((date) => ({
    date,
    items: jobs.filter((job) => job.technicianId && onDate(job, date)).sort((a, b) => (a.scheduledStart ?? "").localeCompare(b.scheduledStart ?? "")),
    deadlines: jobs.filter((job) => job.details?.deliveryDate === date),
  })).filter((day) => day.items.length > 0 || day.deadlines.length > 0);
  if (shown.length === 0) return <p className="empty-hint">Ei käyntejä seuraavan kahden viikon aikana.</p>;
  return (
    <div className="calendar-list">
      {shown.map(({ date, items, deadlines }) => (
        <section key={date} className="panel">
          <h2>{weekdayShort(date)} {Number(date.slice(8))}.{Number(date.slice(5, 7))}.{holidayName(date) ? ` · ${holidayName(date)}` : ""}</h2>
          {deadlines.map((job) => (
            <button className="agenda-row deadline-row" type="button" key={`d-${job.id}`} onClick={() => onSelect(job.id)}>
              <b><Flag size={14} aria-hidden="true" /></b><span><strong>Toimitusaika: {job.name}</strong>{job.code} · {job.clientName}</span>
            </button>
          ))}
          {items.map((job) => {
            const tech = techs.find((item) => item.id === job.technicianId);
            return (
              <button className="agenda-row" type="button" key={job.id} onClick={() => onSelect(job.id)}>
                <b>{stampDate(job.scheduledStart!) === date ? formatClock(stampMinutes(job.scheduledStart!)) : "jatkuu"}</b>
                <span>
                  <strong>{colorOf(job.category) && <i className="category-dot" style={{ background: colorOf(job.category)! }} aria-hidden="true" />}{job.name}</strong>
                  {[tech?.name, job.siteAddress].filter(Boolean).join(" · ")}
                </span>
              </button>
            );
          })}
        </section>
      ))}
    </div>
  );
}
