"use client";

import { useState } from "react";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { request } from "@/lib/api";
import { labelStatus } from "@/lib/labels";
import { addDays, todayIso } from "@/lib/money";
import type { TimesheetRow } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { StateMessage, StatusBadge } from "./ui";
import { WorkforcePanel } from "./workforce-view";

/** Monday of the week the given date is in. */
function mondayOf(iso: string): string {
  const day = new Date(`${iso}T12:00:00Z`).getUTCDay();
  return addDays(iso, day === 0 ? -6 : 1 - day);
}

function hoursText(value: number): string {
  return `${value.toLocaleString("fi-FI", { maximumFractionDigits: 2 })} h`;
}

/** Logged hours by week: everyone's for admins (with approval), one's own for field workers. */
export function HoursView({ isAdmin, userId, isOffice = false, canWrite = true }: { isAdmin: boolean; userId: number; isOffice?: boolean; canWrite?: boolean }) {
  const [week, setWeek] = useState(() => mondayOf(todayIso()));
  const [person, setPerson] = useState<number | "all">("all");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const end = addDays(week, 6);
  // The server shows a field worker only their own hours whatever is asked; the demo store relies on userId.
  const query = useData<TimesheetRow[]>(`/timesheets?from=${week}&to=${end}${isAdmin ? "" : `&userId=${userId}`}`);
  const rows = query.data ?? [];

  const people = Array.from(new Map(rows.map((row) => [row.userId, row.userName])).entries())
    .sort((a, b) => a[1].localeCompare(b[1], "fi"));
  const visible = rows.filter((row) => person === "all" || row.userId === person);
  const byPerson = people
    .filter(([id]) => person === "all" || id === person)
    .map(([id, name]) => {
      const own = visible.filter((row) => row.userId === id);
      return { id, name, rows: own, total: own.reduce((sum, row) => sum + row.totalHours, 0) };
    });
  const total = visible.reduce((sum, row) => sum + row.totalHours, 0);
  const waiting = visible.filter((row) => row.status === "SUBMITTED" || row.status === "DRAFT");

  const approve = (ids: number[]) => {
    setSaving(true);
    setError("");
    void (async () => {
      try {
        await request("POST", "/timesheets/approve", { ids });
        await query.reload();
      } catch (reason) {
        setError(reason instanceof Error ? reason.message : "Hyväksyntä epäonnistui");
      } finally {
        setSaving(false);
      }
    })();
  };

  return (
    <div className="page-content module-page">
      <div className="module-heading">
        <div>
          <p className="eyebrow">Työaika</p>
          <h1>Tunnit</h1>
          <p className="subheading">{isAdmin ? "Kaikkien kirjaamat tunnit viikoittain. Hyväksytyt tunnit voi viedä palkanlaskentaan." : "Omat tuntisi viikoittain. Tunnit kirjataan työkortilta."}</p>
        </div>
      </div>

      <div className="hours-toolbar">
        <div className="week-nav">
          <button className="icon-button" type="button" aria-label="Edellinen viikko" onClick={() => setWeek(addDays(week, -7))}><ChevronLeft size={18} /></button>
          <strong>{week.slice(8, 10)}.{week.slice(5, 7)}.–{end.slice(8, 10)}.{end.slice(5, 7)}.{end.slice(0, 4)}</strong>
          <button className="icon-button" type="button" aria-label="Seuraava viikko" onClick={() => setWeek(addDays(week, 7))}><ChevronRight size={18} /></button>
          <button className="ghost-button" type="button" onClick={() => setWeek(mondayOf(todayIso()))}>Tämä viikko</button>
        </div>
        {isAdmin && people.length > 1 && (
          <label className="hours-person">Henkilö
            <select value={person} onChange={(event) => setPerson(event.target.value === "all" ? "all" : Number(event.target.value))}>
              <option value="all">Kaikki</option>
              {people.map(([id, name]) => <option key={id} value={id}>{name}</option>)}
            </select>
          </label>
        )}
        <div className="hours-total">Yhteensä <b>{hoursText(total)}</b></div>
        {isAdmin && waiting.length > 0 && (
          <button className="primary-button" type="button" disabled={saving} onClick={() => approve(waiting.map((row) => row.id))}>
            Hyväksy {waiting.length} {waiting.length === 1 ? "kirjaus" : "kirjausta"}
          </button>
        )}
      </div>
      {error && <p className="form-error">{error}</p>}
      <WorkforcePanel isAdmin={isAdmin} isOffice={isOffice} canWrite={canWrite} from={week} to={end} person={person} />

      <StateMessage loading={query.loading && !query.data} error={query.error} onRetry={() => void query.reload()} />
      {query.data && visible.length === 0 && <div className="panel empty-state">Ei kirjattuja tunteja tällä viikolla.</div>}
      {byPerson.map((group) => (
        <section className="panel hours-group" key={group.id}>
          <div className="panel-heading"><div><h2>{group.name}</h2></div><b>{hoursText(group.total)}</b></div>
          <div className="table-wrap">
            <table>
              <thead><tr><th>Päivä</th><th>Työ</th><th>Työlaji</th><th>Aika</th><th>Tunnit</th><th>Tila</th></tr></thead>
              <tbody>
                {group.rows.map((row) => (
                  <tr key={row.id}>
                    <td>{row.workDate.slice(8, 10)}.{row.workDate.slice(5, 7)}.</td>
                    <td><b>{row.projectCode} {row.projectName}</b>{row.description && <span>{row.description}</span>}</td>
                    <td>{row.workTypeName ?? "–"}</td>
                    <td>{row.startTime.slice(0, 5)}–{row.endTime.slice(0, 5)}</td>
                    <td>{hoursText(row.totalHours)}</td>
                    <td>
                      {isAdmin && row.status === "SUBMITTED"
                        ? <button className="ghost-button small-button" type="button" disabled={saving} title={labelStatus(row.status)} onClick={() => approve([row.id])}>Hyväksy</button>
                        : <StatusBadge status={row.status} />}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      ))}
    </div>
  );
}
