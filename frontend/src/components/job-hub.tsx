"use client";

import { type ReactNode, useEffect, useRef, useState } from "react";
import { AlertTriangle, CheckCircle2, Circle, Download, FileText, Mail, Phone, Plus, Trash2, Upload, X } from "lucide-react";
import { fileBlobUrl, request, upload } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import { useData } from "@/lib/use-data";
import { downloadJobReportPdf } from "@/lib/pdf";
import { sellerFromCompany } from "@/lib/payments";
import type { Company, Complaint, DiaryEntry, DiarySuggestion, JobBillingStatus, JobContact, JobCost, JobEconomy, JobFile, JobPhoto, Signoff, SubJob, Task } from "@/lib/types";
import { Editor, Field, StateMessage, StatusBadge } from "./ui";
import { AiButton, useAi } from "./ai";
import { ChecklistDialog, ComplaintTriageDialog, InvoiceCheckDialog, JobInsightDialog, JobReportDialog, WorkDescriptionDialog } from "./ai-features";

/**
 * The sections of a job's hub page (see JobDetail): contacts and job info, tasks, files, site diary,
 * sign-offs, complaints, sub-jobs, billing status and profitability. Each reads its own data.
 */

function errorText(failure: unknown, fallback: string) {
  return failure instanceof Error ? failure.message : fallback;
}

function shortDate(iso: string | null | undefined) {
  if (!iso) return "–";
  const date = new Date(iso.length <= 10 ? `${iso}T12:00:00` : iso);
  return date.toLocaleDateString("fi-FI", { day: "numeric", month: "numeric", year: "numeric" });
}

function dateTime(iso: string) {
  return new Date(iso).toLocaleString("fi-FI", { day: "numeric", month: "numeric", year: "numeric", hour: "2-digit", minute: "2-digit" });
}

function size(bytes: number) {
  return bytes > 1_000_000 ? `${(bytes / 1_000_000).toFixed(1).replace(".", ",")} Mt` : `${Math.max(1, Math.round(bytes / 1000))} kt`;
}

/** Runs a save, shows its error, and reloads. */
function useAction(reload: () => Promise<unknown> | void) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function run(work: () => Promise<unknown>) {
    setBusy(true);
    setError("");
    try {
      await work();
      await reload();
      return true;
    } catch (failure) {
      setError(errorText(failure, "Tallennus epäonnistui"));
      return false;
    } finally {
      setBusy(false);
    }
  }
  return { busy, error, run, setError };
}

// ---- contacts ----------------------------------------------------------------------------------

export function ContactsCard({ projectId, canEdit, canDelete, onChanged }: { projectId: number; canEdit: boolean; canDelete: boolean; onChanged: () => void }) {
  const contacts = useData<JobContact[]>(`/projects/${projectId}/contacts`);
  const action = useAction(async () => { await contacts.reload(); onChanged(); });
  const [adding, setAdding] = useState(false);
  return (
    <section className="panel hub-card" aria-labelledby={`contacts-${projectId}`}>
      <div className="hub-card-head">
        <h2 id={`contacts-${projectId}`}>Yhteyshenkilöt</h2>
        {canEdit && <button className="ghost-button" type="button" onClick={() => setAdding(true)}><Plus size={15} aria-hidden="true" /> Lisää</button>}
      </div>
      <StateMessage loading={contacts.loading && !contacts.data} error={contacts.error} onRetry={() => void contacts.reload()} />
      {contacts.data?.length === 0 && <p className="hint">Lisää esimerkiksi isännöitsijä, asukas tai työmaan vastuuhenkilö, niin heille voi soittaa suoraan tästä.</p>}
      <ul className="contact-list">
        {(contacts.data ?? []).map((contact) => (
          <li key={contact.id}>
            <div><b>{contact.name}</b>{contact.role && <span>{contact.role}</span>}</div>
            <div className="contact-actions">
              {contact.phone && <a className="icon-button" href={`tel:${contact.phone.replace(/\s/g, "")}`} aria-label={`Soita: ${contact.name}, ${contact.phone}`}><Phone size={16} aria-hidden="true" /></a>}
              {contact.email && <a className="icon-button" href={`mailto:${contact.email}`} aria-label={`Sähköposti: ${contact.name}, ${contact.email}`}><Mail size={16} aria-hidden="true" /></a>}
              {canDelete && <button className="icon-button" type="button" aria-label={`Poista ${contact.name}`} onClick={() => {
                if (window.confirm(`Poistetaanko ${contact.name}?`)) void action.run(() => request("DELETE", `/projects/${projectId}/contacts/${contact.id}`));
              }}><Trash2 size={16} aria-hidden="true" /></button>}
            </div>
          </li>
        ))}
      </ul>
      {action.error && <p className="form-error">{action.error}</p>}
      {adding && (
        <Editor title="Uusi yhteyshenkilö" kicker="Työ" submitLabel="Lisää" saving={action.busy} error={action.error} onClose={() => setAdding(false)}
          onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            void action.run(() => request("POST", `/projects/${projectId}/contacts`, {
              name: form.get("name"), role: form.get("role"), phone: form.get("phone"), email: form.get("email"),
            })).then((done) => done && setAdding(false));
          }}>
          <Field label="Nimi"><input name="name" required maxLength={120} autoFocus /></Field>
          <Field label="Rooli"><input name="role" maxLength={80} placeholder="esim. Isännöitsijä, Asukas" /></Field>
          <Field label="Puhelin"><input name="phone" type="tel" maxLength={40} /></Field>
          <Field label="Sähköposti"><input name="email" type="email" maxLength={320} /></Field>
        </Editor>
      )}
    </section>
  );
}

// ---- billing status ----------------------------------------------------------------------------

const BILLING_STATE: Record<JobBillingStatus["state"], { label: string; css: string }> = {
  NOTHING: { label: "Ei laskutettavaa", css: "neutral" },
  TO_BILL: { label: "Laskutettavaa", css: "warn" },
  BILLED: { label: "Laskutettu", css: "good" },
};

export function BillingStatusCard({ projectId, canMark, version, onChanged, onCreateInvoice }: {
  projectId: number; canMark: boolean; version: number; onChanged: () => void; onCreateInvoice?: () => void;
}) {
  const status = useData<JobBillingStatus>(`/projects/${projectId}/billing-status?v=${version}`);
  const action = useAction(async () => { await status.reload(); onChanged(); });
  const data = status.data;
  const ai = useAi();
  const [aiOpen, setAiOpen] = useState<"check" | "text" | null>(null);
  return (
    <section className="panel hub-card" aria-labelledby={`billing-${projectId}`}>
      <div className="hub-card-head"><h2 id={`billing-${projectId}`}>Laskutuksen tila</h2></div>
      <StateMessage loading={status.loading && !data} error={status.error} onRetry={() => void status.reload()} />
      {data && (
        <>
          <div className="billing-summary">
            <div><span>Tila</span><b className={`state-pill ${BILLING_STATE[data.state].css}`}>{BILLING_STATE[data.state].label}</b></div>
            <div><span>Laskuttamatta</span><b>{formatEuro(data.unbilled)}</b></div>
            <div><span>Viimeisin lasku</span><b>{shortDate(data.lastInvoiceDate)}</b></div>
          </div>
          <Meter label="Laskutettu yhteensä" percent={data.percent} detail={null} />
          {data.parts.map((part) => (
            <Meter key={part.key} label={part.label} percent={part.percent}
              detail={part.total > 0 ? `${formatEuro(part.billed)} / ${formatEuro(part.total)}` : null} />
          ))}
          <div className="hub-actions">
            {onCreateInvoice && data.state === "TO_BILL" && <button className="primary-button" type="button" onClick={onCreateInvoice}>Luo lasku</button>}
            {canMark && data.state === "TO_BILL" && data.billingMode !== "FIXED_PRICE" && (
              <button className="ghost-button" type="button" disabled={action.busy} onClick={() => {
                if (!window.confirm("Merkitäänkö kaikki laskuttamattomat tunnit, materiaalit ja ostolaskut laskutetuiksi? Niitä ei sen jälkeen voi laskuttaa Kentästä.")) return;
                void action.run(() => request("POST", `/projects/${projectId}/mark-billed`));
              }}>Merkitse laskutetuksi</button>
            )}
          </div>
          {canMark && data.state === "TO_BILL" && data.billingMode !== "FIXED_PRICE" && <p className="hint">&quot;Merkitse laskutetuksi&quot; on töille, jotka laskutettiin muualla.</p>}
          {(ai.can("INVOICE_CHECK") || ai.can("WORK_DESCRIPTION")) && (
            <div className="hub-actions ai-stack">
              {ai.can("INVOICE_CHECK") && <AiButton label="Tarkista ennen laskutusta" onClick={() => setAiOpen("check")} />}
              {ai.can("WORK_DESCRIPTION") && <AiButton label="Kuvaus laskulle" onClick={() => setAiOpen("text")} />}
            </div>
          )}
          {action.error && <p className="form-error">{action.error}</p>}
        </>
      )}
      {aiOpen === "check" && <InvoiceCheckDialog projectId={projectId} onChanged={() => { void status.reload(); onChanged(); }}
        onCreateInvoice={onCreateInvoice && data?.state === "TO_BILL" ? onCreateInvoice : undefined} onClose={() => setAiOpen(null)} />}
      {aiOpen === "text" && <WorkDescriptionDialog projectId={projectId} purpose="INVOICE" onClose={() => setAiOpen(null)} />}
    </section>
  );
}

function Meter({ label, percent, detail }: { label: string; percent: number | null; detail: string | null }) {
  return (
    <div className="meter-row">
      <div className="meter-label"><span>{label}</span><b>{percent === null ? "–" : `${percent} %`}</b></div>
      <div className="meter" role="img" aria-label={`${label}: ${percent === null ? "ei laskutettavaa" : `${percent} % laskutettu`}`}>
        <i style={{ width: `${Math.min(100, Math.max(0, percent ?? 0))}%` }} />
      </div>
      {detail && <small>{detail}</small>}
    </div>
  );
}

// ---- profitability -----------------------------------------------------------------------------

const PART_COLORS: Record<string, string> = { LABOUR: "seg-1", MATERIAL: "seg-2", PURCHASES: "seg-3", OTHER: "seg-4" };
const COST_TYPES: [string, string][] = [["OTHER", "Muu kulu"], ["MATERIAL", "Materiaali"], ["SUBCONTRACT", "Aliurakka"], ["EQUIPMENT", "Kone tai vuokra"], ["LABOUR", "Työ"]];

export function EconomyPanel({ projectId, title, version, onChanged }: { projectId: number; title: string; version: number; onChanged: () => void }) {
  const company = useData<Company>("/company");
  const [withSubJobs, setWithSubJobs] = useState(false);
  const economy = useData<JobEconomy>(`/projects/${projectId}/economy?includeSubJobs=${withSubJobs}&v=${version}`);
  const costs = useData<JobCost[]>(`/projects/${projectId}/costs?v=${version}`);
  const action = useAction(async () => { await Promise.all([economy.reload(), costs.reload()]); onChanged(); });
  const [adding, setAdding] = useState(false);
  const ai = useAi();
  const [insight, setInsight] = useState(false);
  const data = economy.data;
  const marginCss = data && data.margin < 0 ? "bad" : data && (data.marginPercent ?? 100) < 15 ? "warn" : "good";
  return (
    <>
      <section className="panel hub-card" aria-labelledby={`economy-${projectId}`}>
        <div className="hub-card-head">
          <h2 id={`economy-${projectId}`}>Kannattavuus</h2>
          <span className="hub-card-actions">
            {data && company.data && (
              <button className="ghost-button" type="button" onClick={() => void downloadJobReportPdf({
                seller: sellerFromCompany(company.data!), showCompany: true, title: "Kannattavuus", subtitle: title,
                period: `${withSubJobs ? "Alatyöt mukana · " : ""}Tulostettu ${new Date().toLocaleDateString("fi-FI")}`,
                sections: [
                  { heading: "Yhteenveto", columns: [{ label: "", width: 100 }, { label: "Summa", align: "right", width: 78 }],
                    rows: [["Työn arvo", formatEuro(data.value)], ["Laskutettu", formatEuro(data.invoiced)], ["Kustannukset", formatEuro(data.costs)],
                      ["Kate", formatEuro(data.margin)], ["Kate %", data.marginPercent === null ? "–" : `${data.marginPercent} %`]] },
                  { heading: "Kustannukset", columns: [{ label: "Kustannus", width: 100 }, { label: "Summa", align: "right", width: 48 }, { label: "Osuus", align: "right", width: 30 }],
                    rows: data.parts.map((part) => [part.label, formatEuro(part.amount), part.percent === null ? "–" : `${part.percent} %`]),
                    total: ["Yhteensä", formatEuro(data.costs), "100 %"] },
                ],
                signoffs: [],
              }, `kannattavuus-${projectId}.pdf`)}><Download size={15} aria-hidden="true" /> Lataa PDF</button>
            )}
            {ai.can("JOB_INSIGHT") && <AiButton label="Tilannekatsaus" onClick={() => setInsight(true)} />}
          </span>
        </div>
        {insight && <JobInsightDialog projectId={projectId} onClose={() => setInsight(false)} />}
        <StateMessage loading={economy.loading && !data} error={economy.error} onRetry={() => void economy.reload()} />
        {data && (
          <>
            <div className="economy-figures">
              <div><span>Työn arvo</span><b>{formatEuro(data.value)}</b><small>Laskutettu {formatEuro(data.invoiced)}</small></div>
              <div><span>Kustannukset</span><b>{formatEuro(data.costs)}</b></div>
              <div className={marginCss}><span>Kate</span><b>{formatEuro(data.margin)}</b><small>{data.marginPercent === null ? "–" : `${data.marginPercent} %`}</small></div>
            </div>
            {data.costs > 0 && (
              <>
                <div className="cost-bar" role="img" aria-label={`Kustannukset: ${data.parts.filter((part) => part.amount > 0).map((part) => `${part.label} ${part.percent} %`).join(", ")}`}>
                  {data.parts.filter((part) => part.amount > 0).map((part) => <i key={part.key} className={PART_COLORS[part.key]} style={{ width: `${part.percent ?? 0}%` }} />)}
                </div>
                <table className="economy-table">
                  <thead><tr><th scope="col">Kustannus</th><th scope="col">Summa</th><th scope="col">Osuus</th></tr></thead>
                  <tbody>
                    {data.parts.map((part) => (
                      <tr key={part.key}><td><i className={`dot ${PART_COLORS[part.key]}`} aria-hidden="true" />{part.label}</td><td>{formatEuro(part.amount)}</td><td>{part.percent === null ? "–" : `${part.percent} %`}</td></tr>
                    ))}
                  </tbody>
                </table>
              </>
            )}
            {data.costs === 0 && <p className="hint">Kustannuksia ei vielä ole. Tunnit, materiaalit ja ostolaskut näkyvät tässä, kun niitä kirjataan.</p>}
            {data.subJobs > 0 && (
              <label className="check-inline"><input type="checkbox" checked={withSubJobs} onChange={(event) => setWithSubJobs(event.target.checked)} /> Sisällytä alatyöt ({data.subJobs})</label>
            )}
          </>
        )}
      </section>
      <section className="panel hub-card" aria-labelledby={`costs-${projectId}`}>
        <div className="hub-card-head">
          <h2 id={`costs-${projectId}`}>Muut kustannukset</h2>
          <button className="primary-button" type="button" onClick={() => setAdding(true)}><Plus size={15} aria-hidden="true" /> Lisää kustannus</button>
        </div>
        <p className="hint">Kulut, joille ei ole ostolaskua tai materiaaliriviä: esimerkiksi jätelava, vuokrakone tai kilometrit.</p>
        <ul className="plain-list">
          {(costs.data ?? []).map((cost) => (
            <li key={cost.id}>
              <span><b>{cost.description}</b><small>{shortDate(cost.date)} · {COST_TYPES.find(([key]) => key === cost.costType)?.[1] ?? cost.costType}</small></span>
              <b>{formatEuro(cost.amount)}</b>
              <button className="icon-button" type="button" aria-label={`Poista ${cost.description}`} onClick={() => {
                if (window.confirm(`Poistetaanko kustannus ${cost.description}?`)) void action.run(() => request("DELETE", `/projects/${projectId}/costs/${cost.id}`));
              }}><Trash2 size={16} aria-hidden="true" /></button>
            </li>
          ))}
        </ul>
        {action.error && <p className="form-error">{action.error}</p>}
      </section>
      {adding && (
        <Editor title="Lisää kustannus" kicker="Kannattavuus" submitLabel="Lisää" saving={action.busy} error={action.error} onClose={() => setAdding(false)}
          onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            void action.run(() => request("POST", `/projects/${projectId}/costs`, {
              description: form.get("description"), costType: form.get("costType"), date: form.get("date"),
              amount: Number(String(form.get("amount")).replace(",", ".")),
            })).then((done) => done && setAdding(false));
          }}>
          <Field label="Kuvaus"><input name="description" required maxLength={300} autoFocus /></Field>
          <Field label="Laji"><select name="costType" defaultValue="OTHER">{COST_TYPES.map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select></Field>
          <Field label="Päivä"><input name="date" type="date" defaultValue={new Date().toISOString().slice(0, 10)} /></Field>
          <Field label="Summa € (alv 0 %)"><input name="amount" inputMode="decimal" required pattern="[0-9]+([,.][0-9]{1,2})?" /></Field>
        </Editor>
      )}
    </>
  );
}

// ---- tasks -------------------------------------------------------------------------------------

export function TasksPanel({ projectId, canEdit, onChanged }: { projectId: number; canEdit: boolean; onChanged: () => void }) {
  const tasks = useData<Task[]>("/tasks");
  const action = useAction(async () => { await tasks.reload(); onChanged(); });
  const [title, setTitle] = useState("");
  const ai = useAi();
  const [suggesting, setSuggesting] = useState(false);
  const rows = (tasks.data ?? []).filter((task) => task.projectId === projectId && task.status !== "CANCELLED");
  const done = rows.filter((task) => task.status === "COMPLETED").length;
  return (
    <section className="panel hub-card" aria-labelledby={`tasks-${projectId}`}>
      <div className="hub-card-head">
        <h2 id={`tasks-${projectId}`}>Tehtävät</h2>{rows.length > 0 && <span className="count">{done}/{rows.length}</span>}
        {canEdit && ai.can("CHECKLIST") && <AiButton label="Ehdota tehtävät" onClick={() => setSuggesting(true)} />}
      </div>
      {suggesting && <ChecklistDialog projectId={projectId} onAdded={() => { void tasks.reload(); onChanged(); }} onClose={() => setSuggesting(false)} />}
      <StateMessage loading={tasks.loading && !tasks.data} error={tasks.error} onRetry={() => void tasks.reload()} />
      <ul className="check-list">
        {rows.map((task) => {
          const complete = task.status === "COMPLETED";
          return (
            <li key={task.id}>
              <button type="button" className="check-toggle" disabled={!canEdit || action.busy} aria-pressed={complete}
                onClick={() => void action.run(() => request("PUT", `/tasks/${task.id}`, { status: complete ? "NOT_STARTED" : "COMPLETED" }))}>
                {complete ? <CheckCircle2 size={22} aria-hidden="true" /> : <Circle size={22} aria-hidden="true" />}
                <span className={complete ? "done" : ""}>{task.title}</span>
              </button>
              <small>{task.assigneeName ?? ""}{task.dueDate ? ` · ${shortDate(task.dueDate)}` : ""}</small>
            </li>
          );
        })}
      </ul>
      {rows.length === 0 && !tasks.loading && <p className="hint">Ei tehtäviä. Lisää pienet asiat, jotka pitää hoitaa ennen kuin työ on valmis.</p>}
      {canEdit && (
        <form className="inline-add" onSubmit={(event) => {
          event.preventDefault();
          if (!title.trim()) return;
          const due = new Date(Date.now() + 7 * 86400000).toISOString().slice(0, 10);
          void action.run(() => request("POST", "/tasks", { projectId, title: title.trim(), dueDate: due, priority: "NORMAL" })).then((ok) => ok && setTitle(""));
        }}>
          <label className="sr-only" htmlFor={`task-new-${projectId}`}>Uusi tehtävä</label>
          <input id={`task-new-${projectId}`} value={title} maxLength={200} placeholder="Uusi tehtävä" onChange={(event) => setTitle(event.target.value)} />
          <button className="primary-button" type="submit" disabled={action.busy}>Lisää</button>
        </form>
      )}
      {action.error && <p className="form-error">{action.error}</p>}
    </section>
  );
}

// ---- files -------------------------------------------------------------------------------------

const FOLDERS = ["Kuvat", "Piirustukset", "Sopimukset", "Pöytäkirjat", "Yleiset"];

export function FilesPanel({ projectId, photos, canEdit, canDeleteOthers, userName, onChanged }: {
  projectId: number; photos: JobPhoto[]; canEdit: boolean; canDeleteOthers: boolean; userName: string; onChanged: () => void;
}) {
  const files = useData<JobFile[]>(`/projects/${projectId}/files`);
  const action = useAction(async () => { await files.reload(); onChanged(); });
  const [folder, setFolder] = useState("Kuvat");
  const input = useRef<HTMLInputElement>(null);
  const folders = [...new Set([...(files.data ?? []).map((file) => file.folder)])].sort((a, b) => FOLDERS.indexOf(a) - FOLDERS.indexOf(b));

  async function send(list: FileList | null) {
    if (!list || list.length === 0) return;
    await action.run(async () => {
      for (const file of Array.from(list)) {
        const form = new FormData();
        form.append("file", file);
        form.append("folder", folder);
        await upload(`/projects/${projectId}/files`, form);
      }
    });
    if (input.current) input.current.value = "";
  }

  return (
    <section className="panel hub-card" aria-labelledby={`files-${projectId}`}>
      <div className="hub-card-head"><h2 id={`files-${projectId}`}>Tiedostot</h2></div>
      {canEdit && (
        <div className="upload-row">
          <label className="upload-folder">Kansio
            <select value={folder} onChange={(event) => setFolder(event.target.value)}>{FOLDERS.map((name) => <option key={name}>{name}</option>)}</select>
          </label>
          <label className="primary-button upload-button">
            <Upload size={16} aria-hidden="true" /> {action.busy ? "Lähetetään…" : "Lisää tiedostoja"}
            <input ref={input} type="file" multiple className="sr-only" disabled={action.busy}
              accept="image/*,.pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.txt,.csv,.dwg,.ifc" onChange={(event) => void send(event.target.files)} />
          </label>
        </div>
      )}
      <p className="hint">Kuvat, PDF:t, piirustukset ja Office-tiedostot, enintään 15 Mt tiedosto. Puhelimella voit ottaa kuvan suoraan.</p>
      {action.error && <p className="form-error" role="alert">{action.error}</p>}
      <StateMessage loading={files.loading && !files.data} error={files.error} onRetry={() => void files.reload()} />
      {folders.map((name) => (
        <div className="file-folder" key={name}>
          <h3>{name}</h3>
          <ul className="file-list">
            {(files.data ?? []).filter((file) => file.folder === name).map((file) => (
              <li key={file.id}>
                <FileThumb projectId={projectId} file={file} />
                <span className="file-meta"><b>{file.fileName}</b><small>{size(file.sizeBytes)} · {file.uploadedByName ?? "–"} · {shortDate(file.createdAt)}</small></span>
                <button className="icon-button" type="button" aria-label={`Avaa ${file.fileName}`} onClick={() => {
                  void fileBlobUrl(`/projects/${projectId}/files/${file.id}`).then((url) => window.open(url, "_blank", "noopener"), (failure) => action.setError(errorText(failure, "Avaus epäonnistui")));
                }}><Download size={16} aria-hidden="true" /></button>
                {canEdit && (canDeleteOthers || file.uploadedByName === userName) && (
                  <button className="icon-button" type="button" aria-label={`Poista ${file.fileName}`} onClick={() => {
                    if (window.confirm(`Poistetaanko ${file.fileName}?`)) void action.run(() => request("DELETE", `/projects/${projectId}/files/${file.id}`));
                  }}><Trash2 size={16} aria-hidden="true" /></button>
                )}
              </li>
            ))}
          </ul>
        </div>
      ))}
      {photos.length > 0 && (
        <div className="file-folder">
          <h3>Työkortin kuvat</h3>
          <div className="photo-strip">
            {photos.map((photo) => (
              // eslint-disable-next-line @next/next/no-img-element
              <img key={photo.id} src={photo.dataUrl} alt={photo.kind === "BEFORE" ? "Ennen" : photo.kind === "AFTER" ? "Jälkeen" : "Kuva työmaalta"} />
            ))}
          </div>
        </div>
      )}
      {files.data?.length === 0 && photos.length === 0 && <p className="hint">Ei vielä tiedostoja.</p>}
    </section>
  );
}

function FileThumb({ projectId, file }: { projectId: number; file: JobFile }) {
  const [url, setUrl] = useState<string | null>(null);
  const image = file.contentType.startsWith("image/") && file.contentType !== "image/heic" && file.contentType !== "image/vnd.dwg";
  useEffect(() => {
    if (!image) return;
    let alive = true;
    let made: string | null = null;
    fileBlobUrl(`/projects/${projectId}/files/${file.id}`).then((value) => { made = value; if (alive) setUrl(value); }, () => undefined);
    return () => { alive = false; if (made?.startsWith("blob:")) URL.revokeObjectURL(made); };
  }, [image, projectId, file.id]);
  // eslint-disable-next-line @next/next/no-img-element
  if (image && url) return <img className="file-thumb" src={url} alt="" />;
  return <span className="file-thumb icon" aria-hidden="true"><FileText size={20} /></span>;
}

// ---- site diary --------------------------------------------------------------------------------

export function DiaryPanel({ projectId, canEdit, canDeleteOthers, userName, onChanged }: {
  projectId: number; canEdit: boolean; canDeleteOthers: boolean; userName: string; onChanged: () => void;
}) {
  const diary = useData<DiaryEntry[]>(`/projects/${projectId}/diary`);
  const action = useAction(async () => { await diary.reload(); onChanged(); });
  const [editing, setEditing] = useState<Partial<DiaryEntry> | null>(null);
  const ai = useAi();
  const [dictating, setDictating] = useState(false);

  async function startToday() {
    const today = new Date().toISOString().slice(0, 10);
    const existing = diary.data?.find((entry) => entry.date === today);
    if (existing) { setEditing(existing); return; }
    try {
      const hint = await request<DiarySuggestion>("GET", `/projects/${projectId}/diary/suggestion?date=${today}`);
      setEditing({ date: today, workers: hint.workers, workDone: [hint.workDone, hint.materials ? `Materiaalit: ${hint.materials}` : ""].filter(Boolean).join("\n") });
    } catch {
      setEditing({ date: today });
    }
  }

  return (
    <section className="panel hub-card" aria-labelledby={`diary-${projectId}`}>
      <div className="hub-card-head">
        <h2 id={`diary-${projectId}`}>Päiväkirja</h2>
        <div className="hub-actions">
          {canEdit && ai.can("JOB_REPORT") && <AiButton label="Kirjoita muistiinpanoista" onClick={() => setDictating(true)} />}
          {canEdit && <button className="primary-button" type="button" onClick={() => void startToday()}><Plus size={15} aria-hidden="true" /> Tämän päivän merkintä</button>}
        </div>
      </div>
      {dictating && <JobReportDialog projectId={projectId} onClose={() => setDictating(false)}
        onUse={(entry) => setEditing({ ...(diary.data?.find((e) => e.date === new Date().toISOString().slice(0, 10)) ?? {}), date: new Date().toISOString().slice(0, 10), ...entry })} />}
      <p className="hint">Kirjaa päivittäin sää, paikalla olleet, tehdyt työt ja poikkeamat. Merkintä täyttyy valmiiksi päivän tunneista ja materiaaleista.</p>
      <StateMessage loading={diary.loading && !diary.data} error={diary.error} onRetry={() => void diary.reload()} />
      <ol className="diary-list">
        {(diary.data ?? []).map((entry) => (
          <li key={entry.id}>
            <div className="diary-head">
              <b>{shortDate(entry.date)}</b>
              <small>{entry.weather ?? ""}{entry.weather && entry.authorName ? " · " : ""}{entry.authorName ?? ""}</small>
              {canEdit && <button className="link-button" type="button" onClick={() => setEditing(entry)}>Muokkaa</button>}
              {canEdit && (canDeleteOthers || entry.authorName === userName) && (
                <button className="icon-button small" type="button" aria-label={`Poista merkintä ${shortDate(entry.date)}`} onClick={() => {
                  if (window.confirm("Poistetaanko päiväkirjamerkintä?")) void action.run(() => request("DELETE", `/projects/${projectId}/diary/${entry.id}`));
                }}><Trash2 size={14} aria-hidden="true" /></button>
              )}
            </div>
            {entry.workers && <p><span className="label">Paikalla:</span> {entry.workers}</p>}
            {entry.workDone && <p className="pre"><span className="label">Tehty:</span> {entry.workDone}</p>}
            {entry.deviations && <p className="pre deviation"><AlertTriangle size={14} aria-hidden="true" /> <span className="label">Poikkeamat:</span> {entry.deviations}</p>}
          </li>
        ))}
      </ol>
      {diary.data?.length === 0 && <p className="hint">Ei vielä merkintöjä.</p>}
      {action.error && !editing && <p className="form-error">{action.error}</p>}
      {editing && (
        <Editor key={`${editing.date}-${editing.workDone?.length ?? 0}`} title="Päiväkirjamerkintä" kicker={shortDate(editing.date)} submitLabel="Tallenna" saving={action.busy} error={action.error} onClose={() => setEditing(null)}
          onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            void action.run(() => request("POST", `/projects/${projectId}/diary`, {
              date: form.get("date"), weather: form.get("weather"), workers: form.get("workers"), workDone: form.get("workDone"), deviations: form.get("deviations"),
            })).then((done) => done && setEditing(null));
          }}>
          <Field label="Päivä"><input name="date" type="date" required defaultValue={editing.date} max={new Date().toISOString().slice(0, 10)} /></Field>
          <Field label="Sää"><input name="weather" maxLength={200} defaultValue={editing.weather ?? ""} placeholder="esim. Pilvistä, -3 °C, tuulista" /></Field>
          <Field label="Paikalla"><input name="workers" maxLength={500} defaultValue={editing.workers ?? ""} /></Field>
          <Field label="Tehdyt työt"><textarea name="workDone" rows={4} maxLength={4000} defaultValue={editing.workDone ?? ""} /></Field>
          <Field label="Poikkeamat ja huomiot"><textarea name="deviations" rows={3} maxLength={4000} defaultValue={editing.deviations ?? ""} placeholder="esim. vesivahinko, viivästys, turvallisuushuomio" /></Field>
        </Editor>
      )}
    </section>
  );
}

// ---- sign-offs ---------------------------------------------------------------------------------

const SIGNOFF_KINDS: Record<Signoff["kind"], string> = { HANDOVER: "Luovutus", INSPECTION: "Tarkastus", EXTRA_WORK: "Lisätyö", OTHER: "Muu kuittaus" };

export function SignoffsPanel({ projectId, canEdit, canDelete, onChanged }: { projectId: number; canEdit: boolean; canDelete: boolean; onChanged: () => void }) {
  const signoffs = useData<Signoff[]>(`/projects/${projectId}/signoffs`);
  const action = useAction(async () => { await signoffs.reload(); onChanged(); });
  const [adding, setAdding] = useState(false);
  return (
    <section className="panel hub-card" aria-labelledby={`signoffs-${projectId}`}>
      <div className="hub-card-head">
        <h2 id={`signoffs-${projectId}`}>Kuittaukset</h2>
        {canEdit && <button className="primary-button" type="button" onClick={() => setAdding(true)}><Plus size={15} aria-hidden="true" /> Uusi kuittaus</button>}
      </div>
      <p className="hint">Asiakkaan tai valvojan allekirjoitus luovutuksesta, tarkastuksesta tai lisätyöstä.</p>
      <StateMessage loading={signoffs.loading && !signoffs.data} error={signoffs.error} onRetry={() => void signoffs.reload()} />
      <ul className="signoff-list">
        {(signoffs.data ?? []).map((item) => (
          <li key={item.id}>
            {/* eslint-disable-next-line @next/next/no-img-element */}
            <img src={item.signatureData} alt={`Allekirjoitus: ${item.signerName}`} />
            <div><b>{SIGNOFF_KINDS[item.kind]}</b><span>{item.signerName} · {dateTime(item.signedAt)}</span>{item.description && <p>{item.description}</p>}<small>Kirjasi {item.recordedByName ?? "–"}</small></div>
            {canDelete && <button className="icon-button" type="button" aria-label={`Poista kuittaus ${item.signerName}`} onClick={() => {
              if (window.confirm("Poistetaanko kuittaus?")) void action.run(() => request("DELETE", `/projects/${projectId}/signoffs/${item.id}`));
            }}><Trash2 size={16} aria-hidden="true" /></button>}
          </li>
        ))}
      </ul>
      {signoffs.data?.length === 0 && <p className="hint">Ei vielä kuittauksia.</p>}
      {action.error && !adding && <p className="form-error">{action.error}</p>}
      {adding && <SignoffEditor busy={action.busy} error={action.error} onClose={() => setAdding(false)}
        onSave={(body) => void action.run(() => request("POST", `/projects/${projectId}/signoffs`, body)).then((done) => done && setAdding(false))} />}
    </section>
  );
}

function SignoffEditor({ busy, error, onClose, onSave }: { busy: boolean; error: string; onClose: () => void; onSave: (body: Record<string, string>) => void }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const drawing = useRef(false);
  const [ink, setInk] = useState(false);
  const [problem, setProblem] = useState("");
  const point = (event: React.PointerEvent<HTMLCanvasElement>) => {
    const box = event.currentTarget.getBoundingClientRect();
    return { x: ((event.clientX - box.left) / box.width) * event.currentTarget.width, y: ((event.clientY - box.top) / box.height) * event.currentTarget.height };
  };
  return (
    <Editor title="Uusi kuittaus" kicker="Kuittaukset" submitLabel="Tallenna kuittaus" saving={busy} error={problem || error} onClose={onClose}
      onSubmit={(event) => {
        event.preventDefault();
        const form = new FormData(event.currentTarget);
        if (!ink || !canvas.current) { setProblem("Pyydä allekirjoitus ruutuun."); return; }
        onSave({ kind: String(form.get("kind")), signerName: String(form.get("signerName")), description: String(form.get("description") ?? ""),
          signatureData: canvas.current.toDataURL("image/png") });
      }}>
      <Field label="Laji"><select name="kind" defaultValue="HANDOVER">{Object.entries(SIGNOFF_KINDS).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select></Field>
      <Field label="Mitä kuitataan"><textarea name="description" rows={2} maxLength={2000} placeholder="esim. Keittiö luovutettu, ei huomautettavaa" /></Field>
      <div className="sig-field">
        <span id="sig-label">Allekirjoitus</span>
        <canvas ref={canvas} className="sig-canvas" width={600} height={180} role="img" aria-labelledby="sig-label"
          onPointerDown={(event) => {
            const ctx = canvas.current?.getContext("2d");
            if (!ctx) return;
            drawing.current = true;
            event.currentTarget.setPointerCapture(event.pointerId);
            const spot = point(event);
            ctx.strokeStyle = "#1c1915";
            ctx.lineWidth = 2.5;
            ctx.lineCap = "round";
            ctx.beginPath();
            ctx.moveTo(spot.x, spot.y);
            setInk(true);
            setProblem("");
          }}
          onPointerMove={(event) => {
            if (!drawing.current) return;
            const ctx = canvas.current?.getContext("2d");
            if (!ctx) return;
            const spot = point(event);
            ctx.lineTo(spot.x, spot.y);
            ctx.stroke();
          }}
          onPointerUp={() => { drawing.current = false; }} />
        <button className="ghost-button" type="button" onClick={() => {
          const ctx = canvas.current?.getContext("2d");
          if (canvas.current && ctx) ctx.clearRect(0, 0, canvas.current.width, canvas.current.height);
          setInk(false);
        }}><X size={14} aria-hidden="true" /> Tyhjennä</button>
      </div>
      <Field label="Nimenselvennys"><input name="signerName" required maxLength={120} /></Field>
    </Editor>
  );
}

// ---- complaints --------------------------------------------------------------------------------

const COMPLAINT_STATUS: Record<Complaint["status"], string> = { OPEN: "Avoin", IN_PROGRESS: "Työn alla", RESOLVED: "Ratkaistu", REJECTED: "Hylätty" };

export function ComplaintsPanel({ projectId, canEdit, office, onChanged }: { projectId: number; canEdit: boolean; office: boolean; onChanged: () => void }) {
  const complaints = useData<Complaint[]>(`/projects/${projectId}/complaints`);
  const action = useAction(async () => { await complaints.reload(); onChanged(); });
  const [adding, setAdding] = useState(false);
  const [handling, setHandling] = useState<Complaint | null>(null);
  const [link, setLink] = useState("");
  const ai = useAi();
  const [triage, setTriage] = useState<Complaint | null>(null);
  return (
    <section className="panel hub-card" aria-labelledby={`complaints-${projectId}`}>
      <div className="hub-card-head">
        <h2 id={`complaints-${projectId}`}>Reklamaatiot</h2>
        {canEdit && <button className="primary-button" type="button" onClick={() => setAdding(true)}><Plus size={15} aria-hidden="true" /> Kirjaa reklamaatio</button>}
      </div>
      {office && (
        <div className="complaint-link">
          <button className="ghost-button" type="button" disabled={action.busy} onClick={() => void action.run(async () => {
            const result = await request<{ url: string }>("POST", `/projects/${projectId}/complaint-link`);
            setLink(result.url);
          })}>{link ? "Tee uusi asiakaslinkki" : "Asiakkaan reklamaatiolinkki"}</button>
          {link && (
            <>
              <label className="sr-only" htmlFor={`complaint-link-${projectId}`}>Asiakkaan linkki</label>
              <input id={`complaint-link-${projectId}`} readOnly value={link} onFocus={(event) => event.currentTarget.select()} />
              <button className="ghost-button" type="button" onClick={() => void navigator.clipboard?.writeText(link)}>Kopioi</button>
            </>
          )}
          <p className="hint">Lähetä linkki asiakkaalle: asiakas voi ilmoittaa vian kuvien kanssa, ja se tulee suoraan tähän. Uusi linkki korvaa vanhan.</p>
        </div>
      )}
      <StateMessage loading={complaints.loading && !complaints.data} error={complaints.error} onRetry={() => void complaints.reload()} />
      <ul className="complaint-list">
        {(complaints.data ?? []).map((item) => (
          <li key={item.id} className={item.status === "OPEN" || item.status === "IN_PROGRESS" ? "open" : ""}>
            <div className="complaint-head">
              <b>{item.title}</b>
              <span className={`state-pill ${item.status === "OPEN" ? "bad" : item.status === "IN_PROGRESS" ? "warn" : "good"}`}>{COMPLAINT_STATUS[item.status]}</span>
            </div>
            <small>{dateTime(item.createdAt)} · {item.source === "CUSTOMER" ? `Asiakkaalta: ${item.reporterName ?? ""}${item.reporterContact ? `, ${item.reporterContact}` : ""}` : "Kirjattu Kentässä"}</small>
            {item.description && <p className="pre">{item.description}</p>}
            {item.files.length > 0 && <div className="photo-strip">{item.files.map((file) => <FileThumb key={file.id} projectId={projectId} file={file} />)}</div>}
            {item.resolution && <p className="pre"><span className="label">Ratkaisu:</span> {item.resolution}</p>}
            {office && (
              <div className="hub-actions">
                <button className="link-button" type="button" onClick={() => setHandling(item)}>Käsittele</button>
                {ai.can("COMPLAINT_TRIAGE") && (item.status === "OPEN" || item.status === "IN_PROGRESS") && <AiButton label="Ehdota käsittely" onClick={() => setTriage(item)} />}
              </div>
            )}
          </li>
        ))}
      </ul>
      {complaints.data?.length === 0 && <p className="hint">Ei reklamaatioita.</p>}
      {action.error && !adding && !handling && <p className="form-error">{action.error}</p>}
      {adding && (
        <Editor title="Kirjaa reklamaatio" kicker="Reklamaatiot" submitLabel="Kirjaa" saving={action.busy} error={action.error} onClose={() => setAdding(false)}
          onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            void action.run(() => request("POST", `/projects/${projectId}/complaints`, {
              title: form.get("title"), description: form.get("description"), reporterName: form.get("reporterName"), reporterContact: form.get("reporterContact"),
            })).then((done) => done && setAdding(false));
          }}>
          <Field label="Mikä vika"><input name="title" required maxLength={200} autoFocus /></Field>
          <Field label="Kuvaus"><textarea name="description" rows={3} maxLength={4000} /></Field>
          <Field label="Ilmoittaja"><input name="reporterName" maxLength={120} /></Field>
          <Field label="Ilmoittajan puhelin tai sähköposti"><input name="reporterContact" maxLength={320} /></Field>
        </Editor>
      )}
      {triage && <ComplaintTriageDialog projectId={projectId} complaintId={triage.id} title={triage.title} onClose={() => setTriage(null)}
        onUse={(resolution) => setHandling({ ...triage, status: "IN_PROGRESS", resolution: [triage.resolution, resolution].filter(Boolean).join("\n\n") })} />}
      {handling && (
        <Editor key={`${handling.id}-${handling.resolution?.length ?? 0}`} title={handling.title} kicker="Käsittele reklamaatio" submitLabel="Tallenna" saving={action.busy} error={action.error} onClose={() => setHandling(null)}
          onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            void action.run(() => request("PUT", `/projects/${projectId}/complaints/${handling.id}`, { status: form.get("status"), resolution: form.get("resolution") }))
              .then((done) => done && setHandling(null));
          }}>
          <Field label="Tila"><select name="status" defaultValue={handling.status}>{Object.entries(COMPLAINT_STATUS).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select></Field>
          <Field label="Ratkaisu (näkyy, kun reklamaatio on ratkaistu tai hylätty)"><textarea name="resolution" rows={3} maxLength={4000} defaultValue={handling.resolution ?? ""} /></Field>
        </Editor>
      )}
    </section>
  );
}

// ---- sub-jobs ----------------------------------------------------------------------------------

export function SubJobsPanel({ projectId, canAdd, onOpenJob, onChanged }: { projectId: number; canAdd: boolean; onOpenJob: (id: number) => void; onChanged: () => void }) {
  const subJobs = useData<SubJob[]>(`/projects/${projectId}/sub-jobs`);
  const action = useAction(async () => { await subJobs.reload(); onChanged(); });
  const [name, setName] = useState("");
  return (
    <section className="panel hub-card" aria-labelledby={`subjobs-${projectId}`}>
      <div className="hub-card-head"><h2 id={`subjobs-${projectId}`}>Alatyöt</h2></div>
      <p className="hint">Jaa iso työ osiin, esimerkiksi asunnoittain tai vaiheittain. Alatöiden kulut voi laskea mukaan pääkohteen kannattavuuteen.</p>
      <StateMessage loading={subJobs.loading && !subJobs.data} error={subJobs.error} onRetry={() => void subJobs.reload()} />
      <ul className="plain-list">
        {(subJobs.data ?? []).map((job) => (
          <li key={job.id}>
            <button className="row-button sub-job" type="button" onClick={() => onOpenJob(job.id)}>
              <span><b>{job.code} · {job.name}</b><small>Eteneminen {job.progressPercent} %</small></span>
              <StatusBadge status={job.status} />
            </button>
          </li>
        ))}
      </ul>
      {subJobs.data?.length === 0 && <p className="hint">Ei alatöitä.</p>}
      {canAdd && (
        <form className="inline-add" onSubmit={(event) => {
          event.preventDefault();
          if (!name.trim()) return;
          void action.run(() => request("POST", `/projects/${projectId}/sub-jobs`, { name: name.trim() })).then((ok) => ok && setName(""));
        }}>
          <label className="sr-only" htmlFor={`subjob-new-${projectId}`}>Uuden alatyön nimi</label>
          <input id={`subjob-new-${projectId}`} value={name} maxLength={200} placeholder="esim. Asunto B 12" onChange={(event) => setName(event.target.value)} />
          <button className="primary-button" type="submit" disabled={action.busy}>Lisää alatyö</button>
        </form>
      )}
      {action.error && <p className="form-error">{action.error}</p>}
    </section>
  );
}

/** A tile on the job's hub. */
export function HubTile({ icon, label, badge, tone, active, onClick }: {
  icon: ReactNode; label: string; badge?: string | null; tone?: "warn" | "bad" | "good" | null; active: boolean; onClick: () => void;
}) {
  return (
    <button type="button" className={`hub-tile${active ? " active" : ""}`} aria-pressed={active} onClick={onClick}>
      <span className="hub-tile-icon" aria-hidden="true">{icon}</span>
      <span className="hub-tile-label">{label}</span>
      {badge && <span className={`hub-badge${tone ? ` ${tone}` : ""}`}>{badge}</span>}
    </button>
  );
}
