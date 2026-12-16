"use client";

import { useState } from "react";
import { ChevronLeft, ChevronRight, Pencil, Plus, Trash2, Truck, Wrench } from "lucide-react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import type { Project, Resource, ResourceBooking } from "@/lib/types";
import { Editor, Field, StateMessage } from "./ui";

const KIND_LABEL: Record<string, string> = { EQUIPMENT: "Laite", VEHICLE: "Ajoneuvo", OTHER: "Muu" };
const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
const addDays = (date: string, n: number) => { const d = new Date(`${date}T00:00:00`); d.setDate(d.getDate() + n); return iso(d); };
const monday = (date: string) => { const d = new Date(`${date}T00:00:00`); d.setDate(d.getDate() - ((d.getDay() + 6) % 7)); return iso(d); };
const short = (date: string) => { const d = new Date(`${date}T00:00:00`); return `${d.getDate()}.${d.getMonth() + 1}.`; };
const WEEKDAYS = ["su", "ma", "ti", "ke", "to", "pe", "la"];

function KindIcon({ kind }: { kind: string }) {
  return kind === "VEHICLE" ? <Truck size={16} aria-hidden="true" /> : <Wrench size={16} aria-hidden="true" />;
}

/** Kalusto: the list of equipment and vehicles and a four-week view of who has what. */
export function ResourcesView({ canEdit, onOpenJob }: { canEdit: boolean; onOpenJob: (id: number) => void }) {
  const resources = useData<Resource[]>("/resources");
  const [start, setStart] = useState(monday(iso(new Date())));
  const days = Array.from({ length: 28 }, (_, i) => addDays(start, i));
  const bookings = useData<ResourceBooking[]>(`/resources/bookings?from=${start}&to=${days[27]}`);
  const [editing, setEditing] = useState<Resource | "new" | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const draft = editing === "new" ? null : editing;
  const today = iso(new Date());
  const save = async (body: object) => {
    setBusy(true);
    setError("");
    try {
      await request(draft ? "PUT" : "POST", draft ? `/resources/${draft.id}` : "/resources", body);
      await resources.reload();
      setEditing(null);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
    } finally {
      setBusy(false);
    }
  };
  const rows = resources.data ?? [];
  return (
    <div className="page-content module-page">
      <div className="module-heading">
        <div><p className="eyebrow">Resurssit</p><h1>Kalusto</h1>
          <p className="subheading">Laitteet ja ajoneuvot sekä niiden varaukset töille. Samaa kalustoa ei voi varata kahdelle työlle samoina päivinä. Varaa työn sivulta (Tiedot &gt; Kalusto).</p></div>
        {canEdit && <button className="primary-button" type="button" onClick={() => { setError(""); setEditing("new"); }}><Plus size={16} aria-hidden="true" /> Uusi kalusto</button>}
      </div>
      <StateMessage loading={resources.loading && !resources.data} error={resources.error} onRetry={() => void resources.reload()} />
      {resources.data && rows.length === 0 && <div className="empty-state"><p>Ei vielä kalustoa.</p><p className="hint">Lisää esim. henkilönostin, peräkärry tai pakettiauto.</p></div>}
      {rows.length > 0 && (
        <section className="panel resource-grid-panel" aria-label="Kaluston varaukset">
          <div className="resource-grid-nav">
            <button type="button" className="icon-button" aria-label="Edelliset neljä viikkoa" onClick={() => setStart(addDays(start, -28))}><ChevronLeft size={18} /></button>
            <b>{short(start)}–{short(days[27])}{days[27].slice(0, 4)}</b>
            <button type="button" className="icon-button" aria-label="Seuraavat neljä viikkoa" onClick={() => setStart(addDays(start, 28))}><ChevronRight size={18} /></button>
            <button type="button" className="ghost-button small-button" onClick={() => setStart(monday(today))}>Tänään</button>
          </div>
          <div className="resource-grid" style={{ gridTemplateColumns: `minmax(150px, 200px) repeat(28, minmax(26px, 1fr))` }}>
            <div className="rg-head" />
            {days.map((d) => {
              const date = new Date(`${d}T00:00:00`);
              return <div key={d} className={`rg-head${d === today ? " is-today" : ""}${date.getDay() === 0 || date.getDay() === 6 ? " is-weekend" : ""}`}>
                <span>{WEEKDAYS[date.getDay()]}</span><b>{date.getDate()}</b></div>;
            })}
            {rows.filter((r) => r.active).map((resource, rowIndex) => {
              const own = (bookings.data ?? []).filter((b) => b.resourceId === resource.id);
              return [
                <div key={`n-${resource.id}`} className="rg-name" style={{ gridRow: rowIndex + 2 }}><KindIcon kind={resource.kind} /> {resource.name}</div>,
                ...own.map((b) => {
                  const from = Math.max(0, days.indexOf(b.startDate < start ? start : b.startDate));
                  const to = days.indexOf(b.endDate > days[27] ? days[27] : b.endDate);
                  return <button key={`b-${b.id}`} type="button" className="rg-booking" style={{ gridRow: rowIndex + 2, gridColumn: `${from + 2} / ${to + 3}` }}
                    title={`${b.projectCode} ${b.projectName} ${short(b.startDate)}–${short(b.endDate)}${b.note ? ` · ${b.note}` : ""}`} onClick={() => onOpenJob(b.projectId)}>
                    {b.projectCode} {b.projectName}</button>;
                }),
              ];
            })}
          </div>
        </section>
      )}
      {rows.length > 0 && (
        <ul className="plain-list resource-list">
          {rows.map((r) => (
            <li key={r.id} className={r.active ? "" : "is-paused"}>
              <span className="resource-icon"><KindIcon kind={r.kind} /></span>
              <div><b>{r.name}</b><small>{KIND_LABEL[r.kind]}{r.identifier ? ` · ${r.identifier}` : ""}{r.active ? "" : " · ei käytössä"}{r.notes ? ` · ${r.notes}` : ""}</small></div>
              {canEdit && <button type="button" className="icon-button" aria-label={`Muokkaa: ${r.name}`} onClick={() => { setError(""); setEditing(r); }}><Pencil size={15} /></button>}
            </li>
          ))}
        </ul>
      )}
      {editing && (
        <Editor title={draft ? "Muokkaa kalustoa" : "Uusi kalusto"} kicker="Kalusto" onClose={() => setEditing(null)} saving={busy} error={error}
          submitLabel={draft ? "Tallenna" : "Lisää"} onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            void save({ name: String(form.get("name") ?? ""), kind: String(form.get("kind") ?? "EQUIPMENT"), identifier: String(form.get("identifier") ?? ""),
              notes: String(form.get("notes") ?? ""), active: form.get("active") === "on" });
          }}>
          <Field label="Nimi"><input name="name" required maxLength={120} defaultValue={draft?.name ?? ""} placeholder="esim. Henkilönostin 12 m" /></Field>
          <div className="form-row">
            <Field label="Laji"><select name="kind" defaultValue={draft?.kind ?? "EQUIPMENT"}><option value="EQUIPMENT">Laite</option><option value="VEHICLE">Ajoneuvo</option><option value="OTHER">Muu</option></select></Field>
            <Field label="Tunnus (rekisterinumero tai sarjanumero)"><input name="identifier" maxLength={40} defaultValue={draft?.identifier ?? ""} /></Field>
          </div>
          <Field label="Lisätiedot"><input name="notes" maxLength={1000} defaultValue={draft?.notes ?? ""} placeholder="esim. säilytys Tuupakan varastolla" /></Field>
          <label className="check"><input type="checkbox" name="active" defaultChecked={draft?.active ?? true} /> Käytössä</label>
          {draft && <button type="button" className="link-button danger" disabled={busy}
            onClick={() => { if (window.confirm(`Poistetaanko ${draft.name} ja sen varaukset?`)) void (async () => { await request("DELETE", `/resources/${draft.id}`); await resources.reload(); await bookings.reload(); setEditing(null); })(); }}>
            <Trash2 size={14} aria-hidden="true" /> Poista</button>}
        </Editor>
      )}
    </div>
  );
}

/** Kalusto on the job page: book a lift or a van for the job's days, and see what is booked. */
export function JobResourcesCard({ project, canBook }: { project: Project; canBook: boolean }) {
  const resources = useData<Resource[]>("/resources");
  const bookings = useData<ResourceBooking[]>(`/resources/bookings?projectId=${project.id}`);
  const [adding, setAdding] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const active = (resources.data ?? []).filter((r) => r.active);
  const startDefault = project.scheduledStart?.slice(0, 10) ?? project.startDate ?? iso(new Date());
  const run = async (work: () => Promise<unknown>) => {
    setBusy(true);
    setError("");
    try {
      await work();
      await bookings.reload();
      setAdding(false);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Varaus epäonnistui");
    } finally {
      setBusy(false);
    }
  };
  if (resources.data && resources.data.length === 0) return null;
  return (
    <section className="panel hub-card" aria-labelledby={`resources-${project.id}`}>
      <div className="hub-card-head">
        <h2 id={`resources-${project.id}`}>Kalusto</h2>
        {canBook && active.length > 0 && <button type="button" className="ghost-button small-button" onClick={() => { setError(""); setAdding(true); }}><Plus size={15} aria-hidden="true" /> Varaa</button>}
      </div>
      {(bookings.data ?? []).length === 0 && <p className="hint">Ei varattua kalustoa.</p>}
      <ul className="plain-list resource-list">
        {(bookings.data ?? []).map((b) => (
          <li key={b.id}>
            <span className="resource-icon"><KindIcon kind={b.resourceKind} /></span>
            <div><b>{b.resourceName}</b><small>{short(b.startDate)}–{short(b.endDate)}{b.note ? ` · ${b.note}` : ""}{b.createdByName ? ` · ${b.createdByName}` : ""}</small></div>
            {canBook && <button type="button" className="icon-button" aria-label={`Peru varaus: ${b.resourceName}`} disabled={busy}
              onClick={() => void run(() => request("DELETE", `/resources/bookings/${b.id}`))}><Trash2 size={15} /></button>}
          </li>
        ))}
      </ul>
      {error && !adding && <p className="form-error" role="alert">{error}</p>}
      {adding && (
        <Editor title="Varaa kalustoa" kicker={project.name} onClose={() => setAdding(false)} saving={busy} error={error} submitLabel="Varaa" onSubmit={(event) => {
          event.preventDefault();
          const form = new FormData(event.currentTarget);
          void run(() => request("POST", `/projects/${project.id}/resource-bookings`, { resourceId: Number(form.get("resourceId")),
            startDate: String(form.get("startDate")), endDate: String(form.get("endDate")), note: String(form.get("note") ?? "") }));
        }}>
          <Field label="Kalusto"><select name="resourceId" required>{active.map((r) => <option key={r.id} value={r.id}>{r.name}{r.identifier ? ` (${r.identifier})` : ""}</option>)}</select></Field>
          <div className="form-row">
            <Field label="Alkaen"><input name="startDate" type="date" required defaultValue={startDefault} /></Field>
            <Field label="Päättyen"><input name="endDate" type="date" required defaultValue={startDefault} /></Field>
          </div>
          <Field label="Huomio (valinnainen)"><input name="note" maxLength={300} placeholder="esim. nouto vuokraamosta klo 7" /></Field>
        </Editor>
      )}
    </section>
  );
}
