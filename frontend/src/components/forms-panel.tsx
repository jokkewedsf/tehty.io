"use client";

import { useEffect, useRef, useState } from "react";
import { Camera, CheckCircle2, ChevronLeft, FileDown, Plus, RotateCcw, Trash2, X } from "lucide-react";
import { fileBlobUrl, request, upload } from "@/lib/api";
import { downloadFormPdf } from "@/lib/pdf";
import { sellerFromCompany } from "@/lib/payments";
import { useData } from "@/lib/use-data";
import type { Company, FormField, FormTemplate, JobFile, JobForm, Project } from "@/lib/types";
import { Modal, StateMessage } from "./ui";
import { AiButton, useAi } from "./ai";
import { FormFillDialog } from "./ai-features";

/** Forms on a job (Lomakkeet tile): start from a template, fill on site field by field, mark done, PDF. */

const INDUSTRY: Record<string, string> = { OMA: "Omat lomakkeet", LVI: "LVI", SAHKO: "Sähkö", RAKENNUS: "Rakentaminen", KIINTEISTO: "Kiinteistöhuolto", YLEINEN: "Yleiset" };

function errorText(failure: unknown, fallback: string) {
  return failure instanceof Error ? failure.message : fallback;
}

export function FormsPanel({ project, canEdit, office, onChanged }: { project: Project; canEdit: boolean; office: boolean; onChanged: () => void }) {
  const forms = useData<JobForm[]>(`/projects/${project.id}/forms`);
  const [openId, setOpenId] = useState<number | null>(null);
  const [choosing, setChoosing] = useState(false);
  const [error, setError] = useState("");
  const open = forms.data?.find((form) => form.id === openId) ?? null;

  if (open) {
    return <FormFiller project={project} form={open} canEdit={canEdit} office={office} onBack={() => { setOpenId(null); void forms.reload(); onChanged(); }}
      onReplace={(form) => forms.setData((forms.data ?? []).map((item) => (item.id === form.id ? form : item)))}
      onDeleted={() => { setOpenId(null); void forms.reload(); onChanged(); }} />;
  }
  return (
    <section className="panel hub-card" aria-labelledby={`forms-${project.id}`}>
      <div className="hub-card-head">
        <h2 id={`forms-${project.id}`}>Lomakkeet</h2>
        {canEdit && <button className="primary-button" type="button" onClick={() => setChoosing(true)}><Plus size={15} aria-hidden="true" /> Uusi lomake</button>}
      </div>
      <p className="hint">Pöytäkirjat ja raportit täytetään työmaalla puhelimella. Jokainen kenttä tallentuu heti, ja valmiista lomakkeesta saa PDF-raportin asiakkaalle.</p>
      <StateMessage loading={forms.loading && !forms.data} error={forms.error || error} onRetry={() => void forms.reload()} />
      {forms.data && forms.data.length > 0 && <FormsSummary forms={forms.data} />}
      <ul className="plain-list form-list">
        {(forms.data ?? []).map((form) => (
          <li key={form.id}>
            <button type="button" className="row-button sub-job" onClick={() => setOpenId(form.id)}>
              <span><b>{form.name}</b><small>{form.status === "DONE" ? `Valmis ${new Date(form.completedAt ?? form.updatedAt).toLocaleDateString("fi-FI")}` : form.missing.length ? `Puuttuu ${form.missing.length} kenttää` : "Valmis merkittäväksi"} · {form.updatedByName ?? ""}</small></span>
              <span className={`state-pill ${form.status === "DONE" ? "good" : "warn"}`}>{form.status === "DONE" ? "Valmis" : "Kesken"}</span>
            </button>
          </li>
        ))}
      </ul>
      {forms.data?.length === 0 && <p className="hint">Ei vielä lomakkeita tällä työllä.</p>}
      {choosing && (
        <TemplateChooser onClose={() => setChoosing(false)} onChoose={(key) => {
          setChoosing(false);
          request<JobForm>("POST", `/projects/${project.id}/forms`, { templateKey: key })
            .then(async (form) => { await forms.reload(); setOpenId(form.id); onChanged(); }, (failure) => setError(errorText(failure, "Lomaketta ei voitu aloittaa")));
        }} />
      )}
    </section>
  );
}

function TemplateChooser({ onClose, onChoose }: { onClose: () => void; onChoose: (key: string) => void }) {
  const templates = useData<FormTemplate[]>("/form-templates");
  const groups = Object.keys(INDUSTRY).map((key) => ({ key, items: (templates.data ?? []).filter((template) => template.industry === key) })).filter((group) => group.items.length);
  return (
    <Modal title="Valitse lomake" kicker="Lomakkeet" onClose={onClose}>
      <StateMessage loading={templates.loading && !templates.data} error={templates.error} onRetry={() => void templates.reload()} />
      {groups.map((group) => (
        <div key={group.key} className="template-group">
          <h3>{INDUSTRY[group.key]}</h3>
          {group.items.map((template) => (
            <button key={template.key} type="button" className="template-card" onClick={() => onChoose(template.key)}>
              <b>{template.name}</b>{template.description && <span>{template.description}</span>}
            </button>
          ))}
        </div>
      ))}
    </Modal>
  );
}

function FormFiller({ project, form, canEdit, office, onBack, onReplace, onDeleted }: {
  project: Project; form: JobForm; canEdit: boolean; office: boolean; onBack: () => void; onReplace: (form: JobForm) => void; onDeleted: () => void;
}) {
  const company = useData<Company>("/company");
  const files = useData<JobFile[]>(`/projects/${project.id}/files`);
  const [saving, setSaving] = useState(0);
  const [error, setError] = useState("");
  const [pdfBusy, setPdfBusy] = useState(false);
  const locked = !canEdit || (form.status === "DONE" && !office);
  const timers = useRef<Record<string, ReturnType<typeof setTimeout>>>({});
  const ai = useAi();
  const [aiFill, setAiFill] = useState(false);
  const [filledVersion, setFilledVersion] = useState(0);

  async function saveAll(values: Record<string, unknown>) {
    setSaving((count) => count + 1);
    setError("");
    try {
      onReplace(await request<JobForm>("PUT", `/projects/${project.id}/forms/${form.id}`, values));
      setFilledVersion((v) => v + 1);
    } catch (failure) {
      setError(errorText(failure, "Tallennus epäonnistui"));
    } finally {
      setSaving((count) => count - 1);
    }
  }

  async function saveValue(key: string, value: unknown) {
    setSaving((count) => count + 1);
    setError("");
    try {
      onReplace(await request<JobForm>("PUT", `/projects/${project.id}/forms/${form.id}`, { [key]: value }));
    } catch (failure) {
      setError(errorText(failure, "Tallennus epäonnistui"));
    } finally {
      setSaving((count) => count - 1);
    }
  }
  function saveLater(key: string, value: unknown) {
    clearTimeout(timers.current[key]);
    timers.current[key] = setTimeout(() => void saveValue(key, value), 700);
  }

  async function act(path: string, method = "POST") {
    setError("");
    try {
      if (method === "DELETE") { await request("DELETE", `/projects/${project.id}/forms/${form.id}`); onDeleted(); return; }
      onReplace(await request<JobForm>("POST", `/projects/${project.id}/forms/${form.id}/${path}`));
    } catch (failure) {
      setError(errorText(failure, "Toiminto epäonnistui"));
    }
  }

  async function pdf() {
    if (!company.data) return;
    setPdfBusy(true);
    try {
      const rows = [];
      for (const field of form.fields) {
        const value = form.values[field.key];
        let text = "";
        const images: string[] = [];
        if (field.type === "yesno") text = value === true ? "Kyllä" : value === false ? "Ei" : "";
        else if (field.type === "number") text = value === undefined ? "" : `${String(value).replace(".", ",")}${field.unit ? ` ${field.unit}` : ""}`;
        else if (field.type === "date") text = typeof value === "string" ? new Date(`${value}T12:00:00`).toLocaleDateString("fi-FI") : "";
        else if (field.type === "photo") {
          const ids = Array.isArray(value) ? value as number[] : [];
          text = ids.length ? `${ids.length} kuvaa` : "";
          for (const id of ids) images.push(await asJpeg(await fileBlobUrl(`/projects/${project.id}/files/${id}`)));
        } else if (field.type === "signature") {
          if (typeof value === "string") images.push(value);
          text = typeof value === "string" ? "Allekirjoitettu" : "";
        } else if (field.type !== "heading") text = typeof value === "string" ? value : "";
        rows.push({ type: field.type, label: field.label, text, images });
      }
      await downloadFormPdf({
        seller: sellerFromCompany(company.data), formName: form.name, jobCode: project.code, jobName: project.name, siteAddress: project.siteAddress,
        status: form.status === "DONE" ? "Valmis" : "Kesken", filledBy: form.updatedByName,
        date: new Date(form.completedAt ?? form.updatedAt).toLocaleDateString("fi-FI"), rows,
      });
    } catch (failure) {
      setError(errorText(failure, "PDF:n teko epäonnistui"));
    } finally {
      setPdfBusy(false);
    }
  }

  return (
    <section className="panel hub-card form-filler" aria-labelledby={`form-${form.id}`}>
      <button className="link-button back-to-forms" type="button" onClick={onBack}><ChevronLeft size={16} aria-hidden="true" /> Kaikki lomakkeet</button>
      <div className="hub-card-head">
        <h2 id={`form-${form.id}`}>{form.name}</h2>
        <span className={`state-pill ${form.status === "DONE" ? "good" : "warn"}`}>{form.status === "DONE" ? "Valmis" : "Kesken"}</span>
      </div>
      {!locked && ai.can("FORM_FILL") && (
        <div className="hub-actions"><AiButton label="Täytä kuvista" onClick={() => setAiFill(true)} /></div>
      )}
      {aiFill && <FormFillDialog projectId={project.id} formId={form.id} formName={form.name} onUse={(values) => void saveAll(values)} onClose={() => setAiFill(false)} />}
      <p className="hint" role="status" aria-live="polite">{saving > 0 ? "Tallennetaan…" : `Tallennettu${form.updatedByName ? ` · ${form.updatedByName}` : ""}`}</p>
      <div className="form-fields">
        {form.fields.map((field) => (
          <FormInput key={`${field.key}-${filledVersion}`} field={field} value={form.values[field.key]} disabled={locked} projectId={project.id} files={files.data ?? []}
            onSave={(value) => void saveValue(field.key, value)} onSaveLater={(value) => saveLater(field.key, value)}
            onUploaded={() => void files.reload()} onError={setError} />
        ))}
      </div>
      {form.missing.length > 0 && form.status !== "DONE" && <p className="hint">Pakolliset puuttuvat: {form.missing.join(", ")}</p>}
      {error && <p className="form-error" role="alert">{error}</p>}
      <div className="hub-actions form-actions">
        {form.status !== "DONE" && canEdit && (
          <button className="primary-button" type="button" disabled={form.missing.length > 0 || saving > 0} onClick={() => void act("complete")}>
            <CheckCircle2 size={16} aria-hidden="true" /> Merkitse valmiiksi
          </button>
        )}
        <button className="ghost-button" type="button" disabled={pdfBusy || !company.data} onClick={() => void pdf()}><FileDown size={16} aria-hidden="true" /> {pdfBusy ? "Tehdään PDF…" : "Lataa PDF"}</button>
        {form.status === "DONE" && office && <button className="ghost-button" type="button" onClick={() => void act("reopen")}><RotateCcw size={16} aria-hidden="true" /> Avaa muokattavaksi</button>}
        {canEdit && (form.status !== "DONE" || office) && (
          <button className="ghost-button danger" type="button" onClick={() => { if (window.confirm(`Poistetaanko lomake ${form.name}?`)) void act("", "DELETE"); }}>
            <Trash2 size={16} aria-hidden="true" /> Poista
          </button>
        )}
      </div>
    </section>
  );
}

function FormInput({ field, value, disabled, projectId, files, onSave, onSaveLater, onUploaded, onError }: {
  field: FormField; value: unknown; disabled: boolean; projectId: number; files: JobFile[];
  onSave: (value: unknown) => void; onSaveLater: (value: unknown) => void; onUploaded: () => void; onError: (message: string) => void;
}) {
  const id = `field-${field.key}`;
  const label = <>{field.label}{field.required && <span className="required" aria-label="pakollinen"> *</span>}{field.unit && <span className="unit"> ({field.unit})</span>}</>;
  const help = field.help ? <small className="hint" id={`${id}-help`}>{field.help}</small> : null;
  const described = field.help ? `${id}-help` : undefined;
  switch (field.type) {
    case "heading":
      return <h3 className="form-heading">{field.label}</h3>;
    case "text":
      return <label className="form-field" htmlFor={id}><span>{label}</span>{help}<TextInput id={id} value={value} disabled={disabled} described={described} onChange={onSaveLater} /></label>;
    case "textarea":
      return <label className="form-field" htmlFor={id}><span>{label}</span>{help}<TextInput id={id} value={value} disabled={disabled} described={described} onChange={onSaveLater} multiline /></label>;
    case "number":
      return <label className="form-field" htmlFor={id}><span>{label}</span>{help}<TextInput id={id} value={value === undefined ? "" : String(value).replace(".", ",")} disabled={disabled} described={described} onChange={onSaveLater} numeric /></label>;
    case "date":
      return <label className="form-field" htmlFor={id}><span>{label}</span>{help}<input id={id} type="date" disabled={disabled} defaultValue={typeof value === "string" ? value : ""} onChange={(event) => onSave(event.target.value || null)} /></label>;
    case "yesno":
      return (
        <fieldset className="form-field yesno" disabled={disabled}>
          <legend>{label}</legend>{help}
          <div className="segmented">
            {[["Kyllä", true], ["Ei", false]].map(([text, option]) => (
              <button key={String(option)} type="button" aria-pressed={value === option} className={value === option ? "active" : ""} onClick={() => onSave(value === option ? null : option)}>{text as string}</button>
            ))}
          </div>
        </fieldset>
      );
    case "choice":
      return (
        <fieldset className="form-field" disabled={disabled}>
          <legend>{label}</legend>{help}
          <div className="segmented wrap">
            {(field.options ?? []).map((option) => (
              <button key={option} type="button" aria-pressed={value === option} className={value === option ? "active" : ""} onClick={() => onSave(value === option ? null : option)}>{option}</button>
            ))}
          </div>
        </fieldset>
      );
    case "photo":
      return <PhotoField field={field} label={label} value={value} disabled={disabled} projectId={projectId} files={files} onSave={onSave} onUploaded={onUploaded} onError={onError} />;
    case "signature":
      return <SignatureField label={label} value={value} disabled={disabled} onSave={onSave} />;
    default:
      return null;
  }
}

function TextInput({ id, value, disabled, described, onChange, multiline, numeric }: {
  id: string; value: unknown; disabled: boolean; described?: string; onChange: (value: unknown) => void; multiline?: boolean; numeric?: boolean;
}) {
  const [text, setText] = useState(typeof value === "string" || typeof value === "number" ? String(value) : "");
  const props = { id, value: text, disabled, "aria-describedby": described, onChange: (event: { target: { value: string } }) => { setText(event.target.value); onChange(event.target.value.trim() ? event.target.value : null); } };
  return multiline ? <textarea rows={4} maxLength={4000} {...props} /> : <input inputMode={numeric ? "decimal" : undefined} maxLength={numeric ? 20 : 300} {...props} />;
}

function PhotoField({ field, label, value, disabled, projectId, files, onSave, onUploaded, onError }: {
  field: FormField; label: React.ReactNode; value: unknown; disabled: boolean; projectId: number; files: JobFile[];
  onSave: (value: unknown) => void; onUploaded: () => void; onError: (message: string) => void;
}) {
  const ids = Array.isArray(value) ? value as number[] : [];
  const [busy, setBusy] = useState(false);
  async function add(list: FileList | null) {
    if (!list?.length) return;
    setBusy(true);
    try {
      const added: number[] = [];
      for (const file of Array.from(list)) {
        const form = new FormData();
        form.append("file", file);
        form.append("folder", "Lomakkeet");
        added.push((await upload<JobFile>(`/projects/${projectId}/files`, form)).id);
      }
      onUploaded();
      onSave([...ids, ...added]);
    } catch (failure) {
      onError(errorText(failure, "Kuvan lisäys epäonnistui"));
    } finally {
      setBusy(false);
    }
  }
  return (
    <fieldset className="form-field" disabled={disabled}>
      <legend>{label}</legend>
      <div className="photo-strip">
        {ids.map((fileId) => (
          <span className="form-photo" key={fileId}>
            <Thumb projectId={projectId} fileId={fileId} name={files.find((file) => file.id === fileId)?.fileName ?? field.label} />
            {!disabled && <button type="button" className="icon-button small" aria-label="Poista kuva lomakkeelta" onClick={() => onSave(ids.filter((item) => item !== fileId))}><X size={14} aria-hidden="true" /></button>}
          </span>
        ))}
        {!disabled && (
          <label className="photo-add">
            <Camera size={22} aria-hidden="true" /><span>{busy ? "Lähetetään…" : "Ota tai lisää kuva"}</span>
            <input type="file" accept="image/*" capture="environment" multiple className="sr-only" onChange={(event) => void add(event.target.files)} />
          </label>
        )}
      </div>
    </fieldset>
  );
}

function Thumb({ projectId, fileId, name }: { projectId: number; fileId: number; name: string }) {
  const [url, setUrl] = useState<string | null>(null);
  useEffect(() => {
    let alive = true;
    let made: string | null = null;
    fileBlobUrl(`/projects/${projectId}/files/${fileId}`).then((value) => { made = value; if (alive) setUrl(value); }, () => undefined);
    return () => { alive = false; if (made?.startsWith("blob:")) URL.revokeObjectURL(made); };
  }, [projectId, fileId]);
  // eslint-disable-next-line @next/next/no-img-element
  return url ? <img src={url} alt={name} /> : <span className="form-photo-loading" aria-label={name} />;
}

function SignatureField({ label, value, disabled, onSave }: { label: React.ReactNode; value: unknown; disabled: boolean; onSave: (value: unknown) => void }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const drawing = useRef(false);
  const [ink, setInk] = useState(false);
  const signed = typeof value === "string" ? value : null;
  const point = (event: React.PointerEvent<HTMLCanvasElement>) => {
    const box = event.currentTarget.getBoundingClientRect();
    return { x: ((event.clientX - box.left) / box.width) * event.currentTarget.width, y: ((event.clientY - box.top) / box.height) * event.currentTarget.height };
  };
  return (
    <fieldset className="form-field" disabled={disabled}>
      <legend>{label}</legend>
      {signed ? (
        <div className="signed">
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img src={signed} alt="Allekirjoitus" />
          {!disabled && <button className="ghost-button" type="button" onClick={() => onSave(null)}>Allekirjoita uudelleen</button>}
        </div>
      ) : (
        <div className="sig-field">
          <canvas ref={canvas} className="sig-canvas" width={600} height={180} role="img" aria-label="Allekirjoitusruutu"
            onPointerDown={(event) => {
              const ctx = canvas.current?.getContext("2d");
              if (!ctx || disabled) return;
              drawing.current = true;
              event.currentTarget.setPointerCapture(event.pointerId);
              const spot = point(event);
              ctx.strokeStyle = "#1c1915";
              ctx.lineWidth = 2.5;
              ctx.lineCap = "round";
              ctx.beginPath();
              ctx.moveTo(spot.x, spot.y);
              setInk(true);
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
          <div className="hub-actions">
            <button className="primary-button" type="button" disabled={!ink || disabled} onClick={() => canvas.current && onSave(canvas.current.toDataURL("image/png"))}>Tallenna allekirjoitus</button>
            <button className="ghost-button" type="button" disabled={!ink} onClick={() => {
              const ctx = canvas.current?.getContext("2d");
              if (canvas.current && ctx) ctx.clearRect(0, 0, canvas.current.width, canvas.current.height);
              setInk(false);
            }}>Tyhjennä</button>
          </div>
        </div>
      )}
    </fieldset>
  );
}

/** A photo made small enough for a PDF page (longest side 1200 px, JPEG). */
async function asJpeg(url: string): Promise<string> {
  const image = new Image();
  image.src = url;
  await image.decode();
  const scale = Math.min(1, 1200 / Math.max(image.naturalWidth, image.naturalHeight));
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(image.naturalWidth * scale));
  canvas.height = Math.max(1, Math.round(image.naturalHeight * scale));
  const ctx = canvas.getContext("2d");
  if (!ctx) return url;
  ctx.fillStyle = "#ffffff";
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.drawImage(image, 0, 0, canvas.width, canvas.height);
  return canvas.toDataURL("image/jpeg", 0.82);
}

/** "1 / 2 lomaketta valmiina", and when and by whom a form was last filled. */
function FormsSummary({ forms }: { forms: JobForm[] }) {
  const done = forms.filter((form) => form.status === "DONE").length;
  const latest = [...forms].sort((a, b) => (b.updatedAt ?? "").localeCompare(a.updatedAt ?? ""))[0];
  const all = done === forms.length;
  return (
    <div className="forms-summary">
      <div className={`forms-summary-count${all ? " is-done" : ""}`}><b>{done} / {forms.length}</b><span>lomaketta valmiina</span></div>
      <dl>
        <div><dt>Viimeisin täyttö</dt><dd>{latest?.updatedAt ? new Date(latest.updatedAt).toLocaleDateString("fi-FI") : "–"}</dd></div>
        <div><dt>Viimeisin täyttäjä</dt><dd>{latest?.updatedByName ?? "–"}</dd></div>
      </dl>
    </div>
  );
}
