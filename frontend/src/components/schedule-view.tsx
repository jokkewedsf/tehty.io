"use client";

import { useEffect, useState, type DragEvent, type PointerEvent as ReactPointerEvent } from "react";
import { ChevronLeft, ChevronRight, MapPin } from "lucide-react";
import { request } from "@/lib/api";
import { labelStatus } from "@/lib/labels";
import { todayIso } from "@/lib/money";
import {
  DAY_END_MIN,
  DAY_START_MIN,
  blockGeometry,
  conflicts,
  formatClock,
  holidayName,
  isoWeek,
  isScheduled,
  placeVisit,
  resizeVisit,
  stampDate,
  stampMinutes,
  timeSlots,
  toApiStamp,
  weekdayShort,
  weekDates,
  type Technician,
} from "@/lib/schedule";
import type { CompanySettings } from "@/lib/company-settings";
import type { Customer, Project } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { useSave } from "@/lib/use-save";
import { monthName, saveView, savedView, stepCursor, visibleRange, type CalendarView } from "@/lib/calendar-views";
import { CalendarViewMenu, ListView, MonthView, TimelineView } from "./calendar-views";
import { StateMessage, StatusBadge } from "./ui";

const COLUMNS = [
  { id: "PLANNING", title: "Suunniteltu" },
  { id: "LEAD", title: "Lähdössä" },
  { id: "ACTIVE", title: "Työmaalla" },
  { id: "COMPLETED", title: "Valmis" },
];

export function DispatchSchedule({ search, onOpenJob }: { search: string; onOpenJob: (id: number) => void }) {
  const projects = useData<Project[]>("/projects");
  const technicians = useData<Technician[]>("/technicians");
  const customers = useData<Customer[]>("/customers");
  // Work calendar categories (Asetukset > Työkalenteri) colour the visits.
  const calendarSettings = useData<CompanySettings>("/company/settings");
  const categories = calendarSettings.data?.calendar.categories ?? [];
  const colorOf = (name: string | null | undefined) => categories.find((item) => item.name === name)?.color ?? null;
  const save = useSave(projects.reload);
  const [cursor, setCursor] = useState(todayIso());
  const [mode, setModeState] = useState<CalendarView>("week");
  // The view the user chose last on this device (read after mount: the page is a static export).
  useEffect(() => { setModeState(savedView()); }, []);
  const setMode = (view: CalendarView) => { setModeState(view); saveView(view); };
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [draftEnd, setDraftEnd] = useState<{ id: number; end: string } | null>(null);
  const query = search.trim().toLowerCase();
  const techs = technicians.data ?? [];
  const jobs = (projects.data ?? []).filter((project) => `${project.name} ${project.clientName} ${project.code} ${project.siteAddress ?? ""}`.toLowerCase().includes(query));
  const selected = jobs.find((project) => project.id === selectedId) ?? null;
  const customer = customers.data?.find((item) => item.id === selected?.customerId) ?? null;
  const address = selected?.siteAddress || customer?.address || "";
  const clashes = jobs.filter((project) => conflicts(jobs, project).length > 0);
  const week = weekDates(cursor);
  const { week: weekNumber } = isoWeek(cursor);
  // Busy times from people's own connected calendars (times only), for the dates on screen.
  const [rangeStart, rangeEnd] = visibleRange(mode, cursor);
  const busyData = useData<BusyTime[]>(`/calendar/busy?from=${encodeURIComponent(new Date(`${rangeStart}T00:00:00`).toISOString())}&to=${encodeURIComponent(new Date(`${rangeEnd}T00:00:00`).toISOString())}`);
  const busy = (busyData.data ?? []).map((slot) => ({ userId: slot.userId, start: localStamp(slot.start), end: localStamp(slot.end) }));

  const persist = (project: Project, placed: { technicianId: number; scheduledStart: string; scheduledEnd: string }) => {
    void save.run(async () => {
      await request("PUT", `/projects/${project.id}/schedule`, {
        technicianId: placed.technicianId,
        scheduledStart: toApiStamp(placed.scheduledStart),
        scheduledEnd: toApiStamp(placed.scheduledEnd),
        visitStatus: project.visitStatus && project.visitStatus !== "DONE" ? project.visitStatus : "SCHEDULED",
      });
    });
  };

  const dropOn = (technicianId: number, date: string, startMinutes: number, event: DragEvent) => {
    event.preventDefault();
    const id = Number(event.dataTransfer.getData("text/plain"));
    const project = jobs.find((item) => item.id === id);
    if (!project) return;
    persist(project, placeVisit(project, { technicianId, date, startMinutes }));
    setSelectedId(id);
  };

  /** Moves a visit to another day (and person), keeping its time of day; an unscheduled job starts at 8. */
  const moveToDay = (id: number, technicianId: number | null, date: string) => {
    const project = jobs.find((item) => item.id === id);
    const tech = technicianId ?? project?.technicianId ?? techs[0]?.id;
    if (!project || !tech) return;
    const startMinutes = project.scheduledStart ? stampMinutes(project.scheduledStart) : 8 * 60;
    persist(project, placeVisit(project, { technicianId: tech, date, startMinutes }));
    setSelectedId(id);
  };

  const beginResize = (event: ReactPointerEvent<HTMLElement>, project: Project) => {
    event.preventDefault();
    event.stopPropagation();
    const lane = (event.currentTarget as HTMLElement).closest(".cal-lane");
    if (!lane || !project.scheduledStart || !project.scheduledEnd || !project.technicianId) return;
    const apply = (clientX: number) => {
      const rect = lane.getBoundingClientRect();
      const ratio = Math.min(1, Math.max(0, (clientX - rect.left) / rect.width));
      return resizeVisit(project.scheduledStart!, DAY_START_MIN + ratio * (DAY_END_MIN - DAY_START_MIN));
    };
    const move = (ev: globalThis.PointerEvent) => setDraftEnd({ id: project.id, end: apply(ev.clientX) });
    const up = (ev: globalThis.PointerEvent) => {
      window.removeEventListener("pointermove", move);
      window.removeEventListener("pointerup", up);
      const end = apply(ev.clientX);
      setDraftEnd(null);
      persist(project, { technicianId: project.technicianId!, scheduledStart: project.scheduledStart!, scheduledEnd: end });
    };
    window.addEventListener("pointermove", move);
    window.addEventListener("pointerup", up);
  };

  return (
    <div className="page-content calendar-page">
      <div className="module-heading">
        <div>
          <p className="eyebrow">Kalenterit · {mode === "month" ? monthName(cursor) : `viikko ${weekNumber}`}</p>
          <h1>{TITLES[mode]}</h1>
          <p className="subheading">{HINTS[mode]}</p>
        </div>
        <div className="cal-toolbar">
          <CalendarViewMenu value={mode} onChange={setMode} />
          <button className="icon-button" type="button" aria-label="Edellinen" onClick={() => setCursor((value) => stepCursor(mode, value, -1))}><ChevronLeft size={18} /></button>
          <button className="ghost-button" type="button" onClick={() => setCursor(todayIso())}>Tänään</button>
          <button className="icon-button" type="button" aria-label="Seuraava" onClick={() => setCursor((value) => stepCursor(mode, value, 1))}><ChevronRight size={18} /></button>
        </div>
      </div>
      <StateMessage loading={projects.loading || technicians.loading} error={projects.error || technicians.error} empty={!projects.loading && jobs.length === 0} onRetry={() => void projects.reload()} />
      {save.error && <p className="form-error">{save.error}</p>}
      {clashes.length > 0 && mode !== "board" && (
        <p className="conflict-banner">Päällekkäinen varaus: {clashes.map((project) => `${techName(techs, project.technicianId)} · ${project.name}`).join(", ")}</p>
      )}
      {mode === "board" ? (
        <StatusBoard jobs={jobs} onMove={(id, status) => void save.run(async () => { await request("PUT", `/projects/${id}`, { status }); })} />
      ) : (
        <div className={`cal-layout${selected ? " with-panel" : ""}${mode === "month" || mode === "timeline" || mode === "list" ? " stacked" : ""}`}>
          <aside className="panel unscheduled">
            <h2>Ajoittamattomat</h2>
            {jobs.filter((project) => !isScheduled(project)).map((project) => (
              <article className="resource-card" key={project.id} draggable onDragStart={(event) => event.dataTransfer.setData("text/plain", String(project.id))} onClick={() => setSelectedId(project.id)}>
                <h3>{project.name}</h3>
                <p>{project.clientName}</p>
                <div className="resource-card-meta">{project.siteAddress || "Osoite puuttuu"}</div>
              </article>
            ))}
            {jobs.filter((project) => !isScheduled(project)).length === 0 && <p className="subheading">Kaikki työt on ajoitettu.</p>}
          </aside>
          <div className={mode === "list" || mode === "month" ? "cal-desktop on-phone" : "cal-desktop"}>
            {mode === "month" ? (
              <MonthView cursor={cursor} jobs={jobs} techs={techs} colorOf={colorOf} onSelect={setSelectedId}
                onOpenDay={(date) => { setCursor(date); setMode("day"); }} onDropDate={(id, date) => moveToDay(id, null, date)} />
            ) : mode === "timeline" ? (
              <TimelineView cursor={cursor} jobs={jobs} techs={techs} colorOf={colorOf} onSelect={setSelectedId}
                onDropDay={(id, technicianId, date) => moveToDay(id, technicianId, date)} />
            ) : mode === "list" ? (
              <ListView cursor={cursor} jobs={jobs} techs={techs} colorOf={colorOf} onSelect={setSelectedId} />
            ) : mode === "week" ? (
              <div className="cal-week">
                <div className="cal-week-head">
                  <span />
                  {week.map((date) => (
                    <button className={date === cursor ? "day-head current" : "day-head"} type="button" key={date} onClick={() => { setCursor(date); setMode("day"); }}>
                      <b>{weekdayShort(date)}</b>
                      <span className="num">{date.slice(8)}</span>
                      {holidayName(date) && <small>{holidayName(date)}</small>}
                    </button>
                  ))}
                </div>
                {techs.map((tech) => (
                  <div className="cal-week-row" key={tech.id}>
                    <div className="cal-tech"><i style={{ background: tech.color }} />{tech.name}</div>
                    {week.map((date) => (
                      <div className={holidayName(date) ? "cal-cell holiday" : "cal-cell"} key={date} onDragOver={(event) => event.preventDefault()} onDrop={(event) => {
                        const id = Number(event.dataTransfer.getData("text/plain"));
                        const project = jobs.find((item) => item.id === id);
                        const startMinutes = project?.scheduledStart ? stampMinutes(project.scheduledStart) : 8 * 60;
                        dropOn(tech.id, date, startMinutes, event);
                      }}>
                        {busy.filter((slot) => slot.userId === tech.id && stampDate(slot.start) === date).map((slot) => (
                          <span className="cal-busy-chip" key={`${slot.start}-${slot.end}`}>Varattu {formatClock(stampMinutes(slot.start))}–{formatClock(stampMinutes(slot.end))}</span>
                        ))}
                        {jobs.filter((project) => project.technicianId === tech.id && project.scheduledStart && stampDate(project.scheduledStart) === date).map((project) => (
                          <button className={clashes.some((item) => item.id === project.id) ? "cal-chip conflict" : "cal-chip"} type="button" key={project.id} draggable onDragStart={(event) => event.dataTransfer.setData("text/plain", String(project.id))} onClick={() => setSelectedId(project.id)} style={{ borderColor: tech.color, ...(colorOf(project.category) ? { boxShadow: `inset 5px 0 0 ${colorOf(project.category)}` } : {}) }}
                            title={project.category ? `${project.name} · ${project.category}` : project.name}>
                            <b>{formatClock(stampMinutes(project.scheduledStart!))}–{formatClock(stampMinutes(project.scheduledEnd!))}</b>
                            <span>{project.name}</span>
                          </button>
                        ))}
                      </div>
                    ))}
                  </div>
                ))}
              </div>
            ) : (
              <div className="day-scroll">
                <div className="day-grid">
                  <div className="day-times">
                    <span />
                    <div className="day-times-lane">
                      {timeSlots().filter((minute) => minute % 60 === 0).map((minute) => (
                        <b key={minute} style={{ left: `${((minute - DAY_START_MIN) / (DAY_END_MIN - DAY_START_MIN)) * 100}%` }}>{formatClock(minute)}</b>
                      ))}
                    </div>
                  </div>
                  {techs.map((tech) => (
                    <div className="day-row" key={tech.id}>
                      <div className="cal-tech"><i style={{ background: tech.color }} />{tech.name}</div>
                      <div className="cal-lane">
                        {timeSlots().map((minute) => (
                          <button className="cal-slot" type="button" key={minute} aria-label={`${tech.name} ${formatClock(minute)}`} onDragOver={(event) => event.preventDefault()} onDrop={(event) => dropOn(tech.id, cursor, minute, event)} />
                        ))}
                        {busy.filter((slot) => slot.userId === tech.id && stampDate(slot.start) === cursor).map((slot) => {
                          const box = blockGeometry(slot.start, slot.end);
                          return (
                            <span className="cal-busy" key={`${slot.start}-${slot.end}`} style={{ left: `${box.left}%`, width: `${box.width}%` }}
                              title="Varattu omassa kalenterissa">
                              <span className="sr-only">{tech.name} varattu </span>{formatClock(stampMinutes(slot.start))}–{formatClock(stampMinutes(slot.end))}
                            </span>
                          );
                        })}
                        {jobs.filter((project) => project.technicianId === tech.id && project.scheduledStart && stampDate(project.scheduledStart) === cursor).map((project) => {
                          const end = draftEnd?.id === project.id ? draftEnd.end : project.scheduledEnd!;
                          const box = blockGeometry(project.scheduledStart!, end);
                          return (
                            <article className={clashes.some((item) => item.id === project.id) ? "cal-block conflict" : "cal-block"} key={project.id} draggable onDragStart={(event) => event.dataTransfer.setData("text/plain", String(project.id))} onClick={() => setSelectedId(project.id)} style={{ left: `${box.left}%`, width: `${box.width}%`, borderColor: tech.color, ...(colorOf(project.category) ? { boxShadow: `inset 5px 0 0 ${colorOf(project.category)}` } : {}) }}
                              title={project.category ? `${project.name} · ${project.category}` : project.name}>
                              <b>{formatClock(stampMinutes(project.scheduledStart!))}–{formatClock(stampMinutes(end))}</b>
                              <span>{project.name}</span>
                              <i className="cal-resize" onPointerDown={(event) => beginResize(event, project)} />
                            </article>
                          );
                        })}
                      </div>
                    </div>
                  ))}
                </div>
                {holidayName(cursor) && <p className="subheading">{holidayName(cursor)}</p>}
              </div>
            )}
          </div>
          {categories.length > 0 && (
            <ul className="category-legend" aria-label="Työn luokat">
              {categories.map((item) => <li key={item.name}><i className="category-dot" style={{ background: item.color }} aria-hidden="true" />{item.name}</li>)}
            </ul>
          )}
          <div className={mode === "list" || mode === "month" ? "agenda off" : "agenda"}>
            <p className="section-kicker">{weekdayShort(cursor)} {cursor}{holidayName(cursor) ? ` · ${holidayName(cursor)}` : ""}</p>
            {techs.map((tech) => {
              const dayJobs = jobs.filter((project) => project.technicianId === tech.id && project.scheduledStart && stampDate(project.scheduledStart) === cursor)
                .sort((a, b) => (a.scheduledStart ?? "").localeCompare(b.scheduledStart ?? ""));
              return (
                <section className="panel" key={tech.id}>
                  <h2><i className="tech-dot" style={{ background: tech.color }} />{tech.name}</h2>
                  {dayJobs.length === 0 && <p className="subheading">Ei käyntejä.</p>}
                  {dayJobs.map((project) => (
                    <button className="agenda-row" type="button" key={project.id} onClick={() => setSelectedId(project.id)}>
                      <b>{formatClock(stampMinutes(project.scheduledStart!))}</b>
                      <span><strong>{colorOf(project.category) && <i className="category-dot" style={{ background: colorOf(project.category)! }} aria-hidden="true" />}{project.name}</strong>{project.siteAddress}</span>
                    </button>
                  ))}
                </section>
              );
            })}
          </div>
          {selected && (
            <aside className="panel quick-panel">
              <p className="section-kicker">{selected.code}</p>
              <h2>{selected.name}</h2>
              <p>{selected.clientName}</p>
              <StatusBadge status={selected.visitStatus || selected.status} />
              <div className="kv"><span>Aika</span><b>{selected.scheduledStart ? `${stampDate(selected.scheduledStart)} ${formatClock(stampMinutes(selected.scheduledStart))}–${formatClock(stampMinutes(selected.scheduledEnd || selected.scheduledStart))}` : "Ajoittamatta"}</b></div>
              <div className="kv"><span>Asentaja</span><b>{techName(techs, selected.technicianId)}</b></div>
              <div className="kv"><span>Tila</span><b>{labelStatus(selected.status)}</b></div>
              {address && <a className="ghost-button" href={`https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(address)}`} target="_blank" rel="noreferrer"><MapPin size={16} /> {address}</a>}
              {customer?.phone && <a className="ghost-button" href={`tel:${customer.phone.replace(/\s/g, "")}`}>Soita {customer.phone}</a>}
              <button className="primary-button" type="button" onClick={() => onOpenJob(selected.id)}>Avaa työ</button>
            </aside>
          )}
        </div>
      )}
    </div>
  );
}

function StatusBoard({ jobs, onMove }: { jobs: Project[]; onMove: (id: number, status: string) => void }) {
  const columnOf = (status: string) => (status === "ON_HOLD" ? "PLANNING" : status === "CANCELLED" ? "COMPLETED" : status);
  return (
    <div className="resource-board">
      {COLUMNS.map((column) => (
        <section className="resource-column" key={column.id} onDragOver={(event) => event.preventDefault()} onDrop={(event) => onMove(Number(event.dataTransfer.getData("text/plain")), column.id)}>
          <div className="resource-column-heading"><h2>{column.title}</h2><b>{jobs.filter((job) => columnOf(job.status) === column.id).length}</b></div>
          {jobs.filter((job) => columnOf(job.status) === column.id).map((job) => (
            <article className="resource-card" key={job.id} draggable onDragStart={(event) => event.dataTransfer.setData("text/plain", String(job.id))}>
              <h3>{job.name}</h3>
              <p>{job.clientName}</p>
              <div className="resource-card-meta">{job.siteAddress || "Osoite puuttuu"}</div>
            </article>
          ))}
        </section>
      ))}
    </div>
  );
}

const TITLES: Record<CalendarView, string> = {
  day: "Päivä", week: "Viikko", month: "Kuukausi", timeline: "Aikajana", list: "Tulevat käynnit", board: "Taulu",
};

const HINTS: Record<CalendarView, string> = {
  day: "Vedä työ asentajalle ja venytä kestoa. Ruudukko on 30 minuuttia, kello 7–18.",
  week: "Vedä työ asentajan päivälle. Päivän otsikosta aukeaa päivänäkymä.",
  month: "Vedä käynti toiselle päivälle. Päivän numerosta aukeaa päivänäkymä.",
  timeline: "Neljä viikkoa asentajittain. Pitkät työt näkyvät palkkeina, vedä toiselle päivälle tai asentajalle.",
  list: "Seuraavan kahden viikon käynnit päivittäin.",
  board: "Työt tilan mukaan. Vedä kortti toiseen sarakkeeseen.",
};

function techName(techs: Technician[], id: number | null) {
  return techs.find((tech) => tech.id === id)?.name ?? "Ei asentajaa";
}

type BusyTime = { userId: number; start: string; end: string };

/** An instant as a Finnish local "YYYY-MM-DDTHH:MM:SS" stamp, the format visits use. */
function localStamp(iso: string) {
  return new Intl.DateTimeFormat("sv-SE", { timeZone: "Europe/Helsinki", year: "numeric", month: "2-digit", day: "2-digit",
    hour: "2-digit", minute: "2-digit", second: "2-digit", hour12: false }).format(new Date(iso)).replace(" ", "T");
}
