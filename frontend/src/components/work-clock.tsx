"use client";

import { useEffect, useMemo, useState } from "react";
import { ArrowLeftRight, CalendarDays, Car, Check, Clock, Coffee, Package, Pause, Play, Plus, Receipt, Square, Utensils } from "lucide-react";
import { request } from "@/lib/api";
import type { CompanySettings } from "@/lib/company-settings";
import type { Material, Project, WorkType } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { Editor, Field } from "./ui";

/** The running clock as the server sends it (/api/clock). */
export type ClockView = {
  running: boolean;
  projectId: number | null;
  projectCode: string | null;
  projectName: string | null;
  workTypeId: number | null;
  workTypeName: string | null;
  startedAt: string | null;
  pausedMinutes: number;
  pausedSince: string | null;
};

type Kinds = { expenses: Record<string, string> };
type Option = { id: number; label: string; sub?: string };

const RECENT_KEY = "kentta-clock-recent";

function recent(): { jobs: number[]; types: number[] } {
  try {
    const raw = JSON.parse(localStorage.getItem(RECENT_KEY) ?? "{}");
    return { jobs: Array.isArray(raw.jobs) ? raw.jobs : [], types: Array.isArray(raw.types) ? raw.types : [] };
  } catch {
    return { jobs: [], types: [] };
  }
}

function remember(jobId: number, typeId: number) {
  const r = recent();
  const next = { jobs: [jobId, ...r.jobs.filter((id) => id !== jobId)].slice(0, 5), types: [typeId, ...r.types.filter((id) => id !== typeId)].slice(0, 5) };
  try { localStorage.setItem(RECENT_KEY, JSON.stringify(next)); } catch { /* private mode */ }
}

/** Minutes worked so far: from the start, less pauses (also a pause going on). */
export function workedMinutes(clock: ClockView, now = Date.now()): number {
  if (!clock.running || !clock.startedAt) return 0;
  const total = (now - new Date(clock.startedAt).getTime()) / 60000;
  const pausing = clock.pausedSince ? (now - new Date(clock.pausedSince).getTime()) / 60000 : 0;
  return Math.max(0, Math.floor(total - clock.pausedMinutes - pausing));
}

const two = (n: number) => String(n).padStart(2, "0");
const clockText = (minutes: number) => `${two(Math.floor(minutes / 60))}:${two(minutes % 60)}`;
const timeOf = (iso: string) => new Date(iso).toLocaleTimeString("fi-FI", { hour: "numeric", minute: "2-digit" });

/**
 * Työaika, as in Jobi: Aloita työaika (job and work type, recent ones first), and while it runs
 * Vaihda kirjaus, Tauko and Lopeta, with Lisää materiaali for the running job. Stopping asks for the
 * description and the day's extras (kilometres, lunch, expenses, daily allowance, meal).
 */
export function WorkClock({ onOpenHours }: { onOpenHours?: () => void }) {
  const clock = useData<ClockView>("/clock");
  const [dialog, setDialog] = useState<"start" | "switch" | "stop" | "material" | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [, tick] = useState(0);
  const c = clock.data;
  useEffect(() => {
    if (!c?.running) return;
    const timer = window.setInterval(() => tick((n) => n + 1), 15000);
    return () => window.clearInterval(timer);
  }, [c?.running]);

  async function run(work: () => Promise<unknown>, done: string) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await work();
      await clock.reload();
      setDialog(null);
      setNotice(done);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  if (!c) return null;
  const minutes = workedMinutes(c);
  const paused = Boolean(c.pausedSince);
  return (
    <section className="panel work-clock" aria-label="Työaika">
      <div className="work-clock-head"><h2><Clock size={18} aria-hidden="true" /> Työaika</h2></div>
      {!c.running ? (
        <div className="work-clock-idle">
          <button type="button" className="clock-start" onClick={() => { setError(""); setDialog("start"); }}><Play size={20} aria-hidden="true" /> Aloita työaika</button>
          {onOpenHours && <button type="button" className="ghost-button clock-secondary" onClick={onOpenHours}><Clock size={17} aria-hidden="true" /> Tuntikirjaus</button>}
        </div>
      ) : (
        <>
          <div className={paused ? "clock-face paused" : "clock-face"} role="timer" aria-live="off">
            <span>{paused ? "Tauolla" : "Tuntikirjaus käynnissä"}</span>
            <strong>{clockText(minutes)}</strong>
            <small>Aloitettu klo {timeOf(c.startedAt!)}{c.pausedMinutes > 0 ? ` · taukoja ${c.pausedMinutes} min` : ""}</small>
          </div>
          <div className="clock-actions">
            <button type="button" className="clock-switch" onClick={() => { setError(""); setDialog("switch"); }}><ArrowLeftRight size={18} aria-hidden="true" /> Vaihda kirjaus</button>
            <button type="button" className="clock-pause" disabled={busy}
              onClick={() => void run(() => request("POST", paused ? "/clock/resume" : "/clock/pause"), paused ? "Työ jatkuu." : "Tauko alkoi.")}>
              {paused ? <><Play size={18} aria-hidden="true" /> Jatka</> : <><Pause size={18} aria-hidden="true" /> Tauko</>}
            </button>
            <button type="button" className="clock-stop" onClick={() => { setError(""); setDialog("stop"); }}><Square size={18} aria-hidden="true" /> Lopeta</button>
          </div>
          <dl className="clock-now">
            <div><dt>Projekti</dt><dd>{c.projectCode} · {c.projectName}</dd></div>
            <div><dt>Työlaji</dt><dd>{c.workTypeName}</dd></div>
          </dl>
          <button type="button" className="ghost-button clock-secondary" onClick={() => { setError(""); setDialog("material"); }}><Package size={17} aria-hidden="true" /> Lisää materiaali</button>
        </>
      )}
      {notice && <p className="hint" role="status">{notice}</p>}
      {error && !dialog && <p className="form-error" role="alert">{error}</p>}

      {(dialog === "start" || dialog === "switch") && (
        <ChooseDialog mode={dialog} current={c} busy={busy} error={error} onClose={() => setDialog(null)}
          onSubmit={(jobId, typeId, description) => {
            remember(jobId, typeId);
            return run(() => request("POST", dialog === "start" ? "/clock/start" : "/clock/switch", { projectId: jobId, workTypeId: typeId, description }),
              dialog === "start" ? "Työaika käynnissä." : "Edellinen kirjaus tallennettu, uusi käynnissä.");
          }} />
      )}
      {dialog === "stop" && (
        <StopDialog clock={c} busy={busy} error={error} onClose={() => setDialog(null)}
          onSubmit={(body) => run(() => request("POST", "/clock/stop", body), "Työaika tallennettu.")} />
      )}
      {dialog === "material" && c.projectId && (
        <MaterialDialog projectId={c.projectId} busy={busy} error={error} onClose={() => setDialog(null)}
          onSubmit={(materialId, quantity) => run(() => request("POST", `/projects/${c.projectId}/materials`, { materialId, quantity }), "Materiaali lisätty työlle.")} />
      )}
    </section>
  );
}

/** A list to pick from with a search box; recent choices first. */
function SearchSelect({ label, options, recentIds, value, onChange }: { label: string; options: Option[]; recentIds: number[]; value: number | null; onChange: (id: number) => void }) {
  const [query, setQuery] = useState("");
  const q = query.trim().toLowerCase();
  const matching = options.filter((o) => !q || `${o.label} ${o.sub ?? ""}`.toLowerCase().includes(q));
  const recentOnes = q ? [] : recentIds.map((id) => options.find((o) => o.id === id)).filter((o): o is Option => Boolean(o));
  const rest = matching.filter((o) => !recentOnes.some((r) => r.id === o.id));
  const item = (o: Option) => (
    <li key={o.id}>
      <button type="button" className={o.id === value ? "active" : ""} aria-pressed={o.id === value} onClick={() => onChange(o.id)}>
        <span><b>{o.label}</b>{o.sub && <small>{o.sub}</small>}</span>{o.id === value && <Check size={16} aria-hidden="true" />}
      </button>
    </li>
  );
  return (
    <div className="search-select">
      <label>{label}<input type="search" value={query} placeholder="Hae…" onChange={(e) => setQuery(e.target.value)} /></label>
      <ul aria-label={label}>
        {recentOnes.length > 0 && <li className="group">Viimeksi käytetyt</li>}
        {recentOnes.map(item)}
        {recentOnes.length > 0 && rest.length > 0 && <li className="group">Kaikki</li>}
        {rest.map(item)}
        {matching.length === 0 && <li className="empty">Ei osumia.</li>}
      </ul>
    </div>
  );
}

function ChooseDialog({ mode, current, busy, error, onClose, onSubmit }: {
  mode: "start" | "switch"; current: ClockView; busy: boolean; error: string; onClose: () => void;
  onSubmit: (jobId: number, typeId: number, description?: string) => void;
}) {
  const projects = useData<Project[]>("/projects");
  const workTypes = useData<WorkType[]>("/worktypes");
  const r = useMemo(() => recent(), []);
  const [jobId, setJobId] = useState<number | null>(mode === "switch" ? current.projectId : r.jobs[0] ?? null);
  const [typeId, setTypeId] = useState<number | null>(null);
  const [description, setDescription] = useState("");
  const jobs = (projects.data ?? []).filter((p) => p.status !== "COMPLETED" && p.status !== "CANCELLED");
  const job = jobs.find((p) => p.id === jobId);
  const allowed = job?.details?.allowedWorkTypes ?? [];
  const types = (workTypes.data ?? []).filter((t) => allowed.length === 0 || allowed.includes(t.id));
  const chosenType = typeId != null && types.some((t) => t.id === typeId) ? typeId : null;
  return (
    <Editor title={mode === "start" ? "Aloita työaika" : "Vaihda kirjaus"} kicker="Työaika" onClose={onClose} saving={busy} error={error}
      submitLabel={mode === "start" ? "Aloita työaika" : "Tallenna ja jatka"}
      onSubmit={(event) => {
        event.preventDefault();
        if (jobId && chosenType) onSubmit(jobId, chosenType, mode === "switch" ? description : undefined);
      }}>
      {mode === "switch" && (
        <Field label="Työn kuvaus päättyvään kirjaukseen"><textarea required rows={2} maxLength={1000} value={description} onChange={(e) => setDescription(e.target.value)} /></Field>
      )}
      {mode === "switch" && <p className="section-kicker">Uuden kirjauksen tiedot</p>}
      <SearchSelect label="Projekti" options={jobs.map((p) => ({ id: p.id, label: `${p.code} · ${p.name}`, sub: [p.clientName, p.siteAddress].filter(Boolean).join(" · ") }))}
        recentIds={r.jobs} value={jobId} onChange={(id) => { setJobId(id); setTypeId(null); }} />
      {job && (
        <SearchSelect label="Työlaji" options={types.map((t) => ({ id: t.id, label: t.name }))} recentIds={r.types} value={chosenType} onChange={setTypeId} />
      )}
      {(!jobId || !chosenType) && <p className="hint">Valitse projekti ja työlaji.</p>}
    </Editor>
  );
}

type Extras = { km: boolean; lunch: boolean; expense: boolean; daily: boolean; meal: boolean };

function StopDialog({ clock, busy, error, onClose, onSubmit }: {
  clock: ClockView; busy: boolean; error: string; onClose: () => void; onSubmit: (body: unknown) => void;
}) {
  const settings = useData<CompanySettings>("/company/settings");
  const kinds = useData<Kinds>("/workforce/kinds");
  const project = useData<Project>(clock.projectId ? `/projects/${clock.projectId}` : null);
  const lunchDefault = settings.data?.time.lunchMinutes ?? 30;
  const worked = workedMinutes(clock);
  const [on, setOn] = useState<Extras>({ km: false, lunch: worked > 6 * 60, expense: false, daily: false, meal: false });
  const [description, setDescription] = useState("");
  const [lunch, setLunch] = useState<number | null>(null);
  const [km, setKm] = useState("");
  const [route, setRoute] = useState("");
  const [expenseKind, setExpenseKind] = useState("RECEIPT");
  const [expenseAmount, setExpenseAmount] = useState("");
  const [expenseNote, setExpenseNote] = useState("");
  const [daily, setDaily] = useState("DAILY_FULL");
  const expenseKinds = Object.entries(kinds.data?.expenses ?? {}).filter(([code]) => !["KM", "DAILY_FULL", "DAILY_PARTIAL", "MEAL"].includes(code));
  const toggle = (key: keyof Extras) => setOn({ ...on, [key]: !on[key] });
  const chip = (key: keyof Extras, label: string, icon: React.ReactNode) => (
    <button type="button" className={on[key] ? "extra-chip on" : "extra-chip"} aria-pressed={on[key]} onClick={() => toggle(key)}>
      {on[key] ? <Check size={16} aria-hidden="true" /> : icon} {label}
    </button>
  );
  const number = (v: string) => Number(v.replace(",", ".")) || 0;
  return (
    <Editor title="Lopeta työ" kicker={`${clock.projectCode ?? ""} · ${clock.projectName ?? ""}`} onClose={onClose} saving={busy} error={error} submitLabel="Tallenna"
      onSubmit={(event) => {
        event.preventDefault();
        const extras: unknown[] = [];
        if (on.km && number(km) > 0) extras.push({ kind: "KM", quantity: number(km), route });
        if (on.expense && number(expenseAmount) > 0) extras.push({ kind: expenseKind, amount: number(expenseAmount), description: expenseNote });
        if (on.daily) extras.push({ kind: daily });
        if (on.meal) extras.push({ kind: "MEAL" });
        onSubmit({ description, lunchMinutes: on.lunch ? (lunch ?? lunchDefault) : 0, extras });
      }}>
      <p className="hint">Työaikaa kertynyt {clockText(worked)}.</p>
      <Field label="Työn kuvaus"><textarea required rows={3} maxLength={1000} value={description} onChange={(e) => setDescription(e.target.value)} /></Field>

      {on.km && (
        <div className="extra-box">
          <div className="form-row">
            <Field label="Kilometrit (km)"><input inputMode="decimal" value={km} onChange={(e) => setKm(e.target.value)} /></Field>
            <Field label="Reitti"><input value={route} maxLength={300} placeholder="esim. Varasto – työmaa – varasto" onChange={(e) => setRoute(e.target.value)} /></Field>
          </div>
          {project.data?.siteAddress && (
            <button type="button" className="ghost-button small-button" onClick={() => setRoute(route ? `${route} – ${project.data!.siteAddress}` : project.data!.siteAddress!)}>
              + Työmaan osoite reittiin
            </button>
          )}
        </div>
      )}
      {on.lunch && (
        <div className="extra-box"><Field label="Ruokatauko (min)"><input type="number" min={0} max={180} value={lunch ?? lunchDefault} onChange={(e) => setLunch(Number(e.target.value))} /></Field></div>
      )}
      {on.expense && (
        <div className="extra-box">
          <div className="form-row">
            <Field label="Kulukorvaus">
              <select value={expenseKind} onChange={(e) => setExpenseKind(e.target.value)}>{expenseKinds.map(([code, label]) => <option key={code} value={code}>{label}</option>)}</select>
            </Field>
            <Field label="Summa (€)"><input inputMode="decimal" value={expenseAmount} onChange={(e) => setExpenseAmount(e.target.value)} /></Field>
          </div>
          <Field label="Lisätietoja"><input value={expenseNote} maxLength={500} placeholder="esim. tarvikkeet rautakaupasta" onChange={(e) => setExpenseNote(e.target.value)} /></Field>
        </div>
      )}
      {on.daily && (
        <div className="extra-box">
          <Field label="Päiväraha"><select value={daily} onChange={(e) => setDaily(e.target.value)}><option value="DAILY_FULL">Kokopäiväraha</option><option value="DAILY_PARTIAL">Osapäiväraha</option></select></Field>
        </div>
      )}
      <p className="section-kicker">Lisätietoja</p>
      <div className="extra-chips">
        {chip("km", "Kilometrit", <Car size={16} aria-hidden="true" />)}
        {chip("lunch", "Ruokatauko", <Coffee size={16} aria-hidden="true" />)}
        {chip("expense", "Kulukorvaus", <Plus size={16} aria-hidden="true" />)}
        {chip("daily", "Päiväraha", <CalendarDays size={16} aria-hidden="true" />)}
        {chip("meal", "Ateriakorvaus", <Utensils size={16} aria-hidden="true" />)}
      </div>
      <p className="hint"><Receipt size={13} aria-hidden="true" /> Korvaukset menevät hyväksyttäviksi kuten Tunnit-sivulta lisätyt.</p>
    </Editor>
  );
}

function MaterialDialog({ projectId, busy, error, onClose, onSubmit }: {
  projectId: number; busy: boolean; error: string; onClose: () => void; onSubmit: (materialId: number, quantity: number) => void;
}) {
  const materials = useData<Material[]>("/materials");
  const [materialId, setMaterialId] = useState<number | null>(null);
  const [quantity, setQuantity] = useState("1");
  return (
    <Editor title="Lisää materiaali" kicker={`Työ ${projectId}`} onClose={onClose} saving={busy} error={error} submitLabel="Lisää työlle"
      onSubmit={(event) => {
        event.preventDefault();
        const q = Number(quantity.replace(",", "."));
        if (materialId && q > 0) onSubmit(materialId, q);
      }}>
      <SearchSelect label="Materiaali" options={(materials.data ?? []).map((m) => ({ id: m.id, label: m.name, sub: m.sku ?? undefined }))} recentIds={[]}
        value={materialId} onChange={setMaterialId} />
      <Field label="Määrä"><input inputMode="decimal" required value={quantity} onChange={(e) => setQuantity(e.target.value)} /></Field>
    </Editor>
  );
}
