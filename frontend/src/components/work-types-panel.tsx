"use client";

import { FormEvent, useState } from "react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import type { WorkType } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { StateMessage } from "./ui";

/** Work types price hours: hourly rate on quotes and invoices, cost rate in cost tracking. */
export function WorkTypesPanel({ canEdit }: { canEdit: boolean }) {
  const workTypes = useData<WorkType[]>("/worktypes");
  const [saving, setSaving] = useState<number | "new" | null>(null);
  const [error, setError] = useState("");
  // Rows with unsaved changes show "Tallenna"; the others show their margin.
  const [dirty, setDirty] = useState<Set<number>>(new Set());
  const markDirty = (id: number) => setDirty((set) => (set.has(id) ? set : new Set(set).add(id)));

  const save = (event: FormEvent<HTMLFormElement>, id: number | "new") => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const body = {
      name: String(form.get("name") || ""),
      hourlyRate: Number(form.get("hourlyRate")),
      costRate: Number(form.get("costRate")),
      billable: true,
    };
    const target = event.currentTarget;
    setSaving(id);
    setError("");
    void (async () => {
      try {
        await request(id === "new" ? "POST" : "PUT", id === "new" ? "/worktypes" : `/worktypes/${id}`, body);
        if (id === "new") target.reset();
        else setDirty((set) => { const next = new Set(set); next.delete(id); return next; });
        await workTypes.reload();
      } catch (reason) {
        setError(reason instanceof Error ? reason.message : "Tallennus epäonnistui");
      } finally {
        setSaving(null);
      }
    })();
  };

  return (
    <section className="panel">
      <div className="panel-heading"><div><p className="section-kicker">Hinnoittelu</p><h2>Työlajit</h2></div></div>
      <p className="subheading">Myyntihinta tulee tarjouksiin ja laskuille, kustannushinta kustannusseurantaan. Hinnat ilman ALV:tä.</p>
      <StateMessage loading={workTypes.loading && !workTypes.data} error={workTypes.error} onRetry={() => void workTypes.reload()} />
      {!canEdit && (workTypes.data ?? []).map((type) => (
        <div className="kv" key={type.id}><span>{type.name}</span><b>{formatEuro(type.hourlyRate)}/h</b></div>
      ))}
      {canEdit && (
        <div className="work-type-rows">
          <div className="work-type-row work-type-head"><span>Nimi</span><span>Myyntihinta €/h</span><span>Kustannus €/h</span><span>Kate</span></div>
          {(workTypes.data ?? []).map((type) => (
            <form className="work-type-row" key={`${type.id}-${type.name}-${type.hourlyRate}-${type.costRate}`} onSubmit={(event) => save(event, type.id)} onInput={() => markDirty(type.id)}>
              <input name="name" aria-label="Nimi" required defaultValue={type.name} />
              <input name="hourlyRate" aria-label="Myyntihinta €/h" type="number" min="0" step="0.01" required defaultValue={type.hourlyRate} />
              <input name="costRate" aria-label="Kustannus €/h" type="number" min="0" step="0.01" required defaultValue={type.costRate} />
              {dirty.has(type.id)
                ? <button className="primary-button" type="submit" disabled={saving !== null}>{saving === type.id ? "Tallennetaan…" : "Tallenna"}</button>
                : <span className="work-type-margin">{type.hourlyRate > 0 ? `${Math.round(((type.hourlyRate - type.costRate) / type.hourlyRate) * 100)} %` : "–"}</span>}
            </form>
          ))}
          <form className="work-type-row" onSubmit={(event) => save(event, "new")}>
            <input name="name" aria-label="Uuden työlajin nimi" required placeholder="Uusi työlaji" />
            <input name="hourlyRate" aria-label="Uuden työlajin myyntihinta" type="number" min="0" step="0.01" required placeholder="0,00" />
            <input name="costRate" aria-label="Uuden työlajin kustannus" type="number" min="0" step="0.01" required placeholder="0,00" />
            <button className="primary-button" type="submit" disabled={saving !== null}>{saving === "new" ? "Lisätään…" : "Lisää"}</button>
          </form>
        </div>
      )}
      {error && <p className="form-error">{error}</p>}
    </section>
  );
}
