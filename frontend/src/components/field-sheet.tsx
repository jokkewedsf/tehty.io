"use client";

import { StockLocationSelect } from "./stock-view";
import { fiDate, fiNumber } from "@/lib/format";
import { WorkClock } from "./work-clock";
import { useI18n } from "@/lib/i18n";
import type { MessageKey } from "@/lib/messages";
import { useEffect, useMemo, useRef, useState, type PointerEvent } from "react";
import { Camera, ChevronLeft, MapPin, MessageSquare, Phone, Square, Timer } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import { defaultChecklist, elapsedHours, type JobPhoto, type Technician } from "@/lib/schedule";
import type { BudgetLineOption, ChecklistItem, ExtraWork, Customer, JobMaterial, Material, Project, Session, Timesheet, WorkType } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { useSave } from "@/lib/use-save";
import { StateMessage, StatusBadge } from "./ui";
import { BudgetLineSelect, readBudgetLine } from "./cost-panel";

const TIMER_KEY = "kentta-timer";
const FLOW = [
  { id: "EN_ROUTE", label: "visit.EN_ROUTE" },
  { id: "ON_SITE", label: "visit.ON_SITE" },
  { id: "DONE", label: "visit.DONE" },
] as const;

type RunningTimer = { projectId: number; startedAt: string };

export function MyDay({ session, focusId, isAdmin }: { session: Session; focusId: number | null; isAdmin: boolean }) {
  const { t } = useI18n();
  const technicians = useData<Technician[]>("/technicians");
  const projects = useData<Project[]>("/projects");
  const customers = useData<Customer[]>("/customers");
  const [techId, setTechId] = useState(session.userId);
  const [day] = useState(() => new Date().toISOString().slice(0, 10));
  const [openId, setOpenId] = useState<number | null>(focusId);
  const techs = useMemo(() => technicians.data ?? [], [technicians.data]);

  useEffect(() => {
    if (focusId) setOpenId(focusId);
  }, [focusId]);

  useEffect(() => {
    if (!techs.length) return;
    if (!techs.some((tech) => tech.id === techId)) setTechId(techs[0].id);
  }, [techs, techId]);

  if (openId) {
    return <FieldSheet projectId={openId} technicianId={techId} isAdmin={isAdmin} onBack={() => setOpenId(null)} onChanged={() => void projects.reload()} />;
  }

  const jobs = (projects.data ?? [])
    .filter((project) => project.technicianId === techId && project.scheduledStart?.slice(0, 10) === day)
    .sort((a, b) => (a.scheduledStart ?? "").localeCompare(b.scheduledStart ?? ""));

  return (
    <div className="page-content day-page">
      <div className="module-heading">
        <div>
          <p className="eyebrow">{t("day.kicker", { date: fiDate(day) })}</p>
          <h1>{t("day.today")}</h1>
          <p className="subheading">{t("day.intro")}</p>
        </div>
      </div>
      {techId === session.userId && session.role !== "READ_ONLY" && <WorkClock />}
      {/* A field worker sees their own day; the office can look at anyone's. */}
      {(isAdmin || !techs.some((tech) => tech.id === session.userId)) && (
        <label className="tech-select">{t("day.technician")}
          <select value={techId} onChange={(event) => setTechId(Number(event.target.value))}>
            {techs.map((tech) => <option key={tech.id} value={tech.id}>{tech.name}</option>)}
          </select>
        </label>
      )}
      <StateMessage loading={projects.loading || technicians.loading} error={projects.error || technicians.error} empty={!projects.loading && jobs.length === 0} onRetry={() => void projects.reload()} />
      <div className="day-list">
        {jobs.map((project) => {
          const customer = customers.data?.find((item) => item.id === project.customerId);
          const address = project.siteAddress || customer?.address || "";
          const phone = customer?.phone || "";
          return (
            <article className="panel visit-card" key={project.id}>
              <button className="visit-open" type="button" onClick={() => setOpenId(project.id)}>
                <b>{clock(project.scheduledStart)}–{clock(project.scheduledEnd)}</b>
                <strong>{project.name}</strong>
                <span>{project.clientName}</span>
                {address && <span className="visit-address">{address}</span>}
                <span className="visit-foot"><StatusBadge status={project.visitStatus || "SCHEDULED"} /><span className="visit-more">Avaa työkortti ›</span></span>
              </button>
              <div className="visit-actions">
                {address && <a className="tap" href={mapsHref(address)} target="_blank" rel="noreferrer"><MapPin size={18} aria-hidden="true" /> {t("day.navigate")}</a>}
                {phone && <a className="tap" href={`tel:${phone.replace(/\s/g, "")}`}><Phone size={18} aria-hidden="true" /> {t("day.call")}</a>}
                {phone && <OnTheWay projectId={project.id} />}
              </div>
            </article>
          );
        })}
      </div>
    </div>
  );
}

function FieldSheet({ projectId, technicianId, isAdmin, onBack, onChanged }: { projectId: number; technicianId: number; isAdmin: boolean; onBack: () => void; onChanged: () => void }) {
  const { t } = useI18n();
  const projectQuery = useData<Project>(`/projects/${projectId}`);
  const customers = useData<Customer[]>("/customers");
  const materials = useData<JobMaterial[]>(`/projects/${projectId}/materials`);
  const catalog = useData<Material[]>("/materials");
  const timesheets = useData<Timesheet[]>(`/timesheets/project/${projectId}`);
  const workTypes = useData<WorkType[]>("/worktypes");
  const budgetLines = useData<BudgetLineOption[]>(`/projects/${projectId}/budget-lines`);
  const extraWorks = useData<ExtraWork[]>(`/projects/${projectId}/extra-works`);
  const labourLines = (budgetLines.data ?? []).filter((line) => line.costType === "LABOUR");
  const otherLines = (budgetLines.data ?? []).filter((line) => line.costType !== "LABOUR");
  // Hours from the timer go to the first labour line unless the worker picks another.
  const [labourLine, setLabourLine] = useState<number | null | undefined>(undefined);
  const hoursLine = labourLine === undefined ? (labourLines[0]?.id ?? null) : labourLine;
  const save = useSave(async () => {
    await Promise.all([projectQuery.reload(), materials.reload(), timesheets.reload()]);
    onChanged();
  });
  /** The timer logs hours as the company's first work type. */
  const timerWorkType = () => {
    // A job that allows only some work types (Työlajien rajaus) logs the first of those.
    const allowed = projectQuery.data?.details?.allowedWorkTypes ?? [];
    const first = (workTypes.data ?? []).find((type) => allowed.length === 0 || allowed.includes(type.id));
    if (!first) throw new Error(t("sheet.needWorkType"));
    return first.id;
  };
  // Changes made here show at once, also offline while they wait in the queue (the cached job is older).
  const [local, setLocal] = useState<Partial<Project>>({});
  const project = useMemo(() => (projectQuery.data ? { ...projectQuery.data, ...local } as Project : undefined), [projectQuery.data, local]);
  const customer = customers.data?.find((item) => item.id === project?.customerId) ?? null;
  const address = project?.siteAddress || customer?.address || "";
  const [notes, setNotes] = useState("");
  const [signatureName, setSignatureName] = useState("");
  const [ink, setInk] = useState(false);
  const [timer, setTimer] = useState<RunningTimer | null>(null);
  const [now, setNow] = useState(Date.now());
  const [invoiceNote, setInvoiceNote] = useState("");
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const drawing = useRef(false);

  useEffect(() => {
    if (!project) return;
    setNotes(project.fieldNotes ?? "");
    setSignatureName(project.signatureName ?? "");
    setInk(Boolean(project.signatureData));
  }, [project]);

  useEffect(() => {
    setTimer(readTimer());
  }, [projectId]);

  useEffect(() => {
    if (timer?.projectId !== projectId) return;
    const id = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, [timer, projectId]);

  const checklist = project?.checklist?.length ? project.checklist : defaultChecklist();
  const running = timer?.projectId === projectId;
  const patch = (body: Record<string, unknown>) => {
    setLocal((current) => ({ ...current, ...body }));
    return save.run(async () => { await request("PUT", `/projects/${projectId}/sheet`, body, {}, "Työkortin muutos"); });
  };

  const setVisit = (visitStatus: string) => {
    if (visitStatus === "DONE") {
      document.getElementById("kuittaus")?.scrollIntoView({ behavior: "smooth", block: "center" });
      return;
    }
    void patch({ visitStatus });
    if (visitStatus === "ON_SITE" && !running) startTimer();
  };

  const startTimer = () => {
    const next = { projectId, startedAt: new Date().toISOString() };
    sessionStorage.setItem(TIMER_KEY, JSON.stringify(next));
    setTimer(next);
  };

  const stopTimer = () => save.run(async () => {
    const current = readTimer();
    if (!current || current.projectId !== projectId) return;
    const workTypeId = timerWorkType();
    const logged = elapsedHours(current.startedAt, new Date().toISOString());
    sessionStorage.removeItem(TIMER_KEY);
    setTimer(null);
    await request("POST", "/timesheets", {
      projectId,
      userId: technicianId,
      workTypeId,
      workDate: logged.workDate,
      startTime: logged.startTime,
      endTime: logged.endTime,
      breakMinutes: 0,
      description: "Työmaakirjaus",
      budgetLineId: hoursLine,
    }, {}, "Tunnit");
  });

  const addPhoto = async (file: File, kind: JobPhoto["kind"]) => {
    const dataUrl = await compressImage(file);
    const photos = [...(project?.photos ?? []), { id: `${kind}-${Date.now()}`, kind, dataUrl, createdAt: new Date().toISOString() }];
    await patch({ photos });
  };

  const toggleCheck = (item: ChecklistItem) => {
    const next = checklist.map((row) => row.id === item.id ? { ...row, done: !row.done } : row);
    void patch({ checklist: next });
  };

  const signOff = () => {
    const canvas = canvasRef.current;
    if (!canvas || !signatureName.trim() || !ink) return;
    void save.run(async () => {
      if (running) {
        const current = readTimer();
        if (current) {
          const workTypeId = timerWorkType();
          const logged = elapsedHours(current.startedAt, new Date().toISOString());
          sessionStorage.removeItem(TIMER_KEY);
          setTimer(null);
          await request("POST", "/timesheets", {
            projectId,
            userId: technicianId,
            workTypeId,
            workDate: logged.workDate,
            startTime: logged.startTime,
            endTime: logged.endTime,
            breakMinutes: 0,
            description: "Työmaakirjaus",
            budgetLineId: hoursLine,
          }, {}, "Tunnit");
        }
      }
      await request("PUT", `/projects/${projectId}/sheet`, {
        visitStatus: "DONE",
        status: "COMPLETED",
        progressPercent: 100,
        signatureName: signatureName.trim(),
        signatureData: canvas.toDataURL("image/png"),
        signedAt: new Date().toISOString(),
        fieldNotes: notes,
        checklist,
      }, {}, "Asiakkaan kuittaus");
    });
  };

  const point = (event: PointerEvent<HTMLCanvasElement>) => {
    const rect = event.currentTarget.getBoundingClientRect();
    return {
      x: (event.clientX - rect.left) * (event.currentTarget.width / rect.width),
      y: (event.clientY - rect.top) * (event.currentTarget.height / rect.height),
    };
  };

  return (
    <div className="page-content day-page">
      <button className="ghost-button" type="button" onClick={onBack}><ChevronLeft size={18} aria-hidden="true" /> {t("day.back")}</button>
      <StateMessage loading={projectQuery.loading} error={projectQuery.error} onRetry={() => void projectQuery.reload()} />
      {project && (
        <article className="sheet">
          <p className="section-kicker">{project.code} · {clock(project.scheduledStart)}–{clock(project.scheduledEnd)}</p>
          <h1>{project.name}</h1>
          <p className="subheading">{project.clientName}</p>
          <StatusBadge status={project.visitStatus || project.status} />
          <div className="visit-actions">
            {address && <a className="tap" href={mapsHref(address)} target="_blank" rel="noreferrer"><MapPin size={18} /> {address}</a>}
            {customer?.phone && <a className="tap" href={`tel:${customer.phone.replace(/\s/g, "")}`}><Phone size={18} /> {customer.phone}</a>}
          </div>
          <div className="status-flow" role="group" aria-label={t("day.status")}>
            {FLOW.map((step) => (
              <button className={project.visitStatus === step.id ? "tap active" : "tap"} type="button" key={step.id} onClick={() => setVisit(step.id)}>{t(step.label as MessageKey)}</button>
            ))}
          </div>
          <section className="panel">
            <h2>{t("sheet.time")}</h2>
            <p className="timer-readout">{running ? formatElapsed(now - new Date(timer!.startedAt).getTime()) : "00:00"}</p>
            {labourLines.length > 0 && (
              <label className="sheet-field">{t("sheet.bookTo")}
                <select value={hoursLine ?? ""} onChange={(event) => setLabourLine(event.target.value ? Number(event.target.value) : null)}>
                  <option value="">{t("sheet.noLine")}</option>
                  {labourLines.map((line) => <option key={line.id} value={line.id}>{line.code} {line.name}</option>)}
                </select>
              </label>
            )}
            {running ? <button className="tap" type="button" onClick={() => void stopTimer()}><Square size={18} aria-hidden="true" /> {t("sheet.stopTimer")}</button> : <button className="tap" type="button" onClick={startTimer}><Timer size={18} aria-hidden="true" /> {t("sheet.startTimer")}</button>}
            {(timesheets.data ?? []).map((entry) => <div className="kv" key={entry.id}><span>{fiDate(entry.workDate)} · {entry.description || "Tunnit"}{entry.budgetLineCode ? ` · ${entry.budgetLineCode}` : ""}</span><b>{fiNumber(entry.totalHours)} h</b></div>)}
          </section>
          <section className="panel">
            <h2>{t("sheet.materials")}</h2>
            {(materials.data ?? []).map((line) => <div className="kv" key={line.id}><span>{line.name} × {line.quantity}{line.budgetLineCode ? ` · ${line.budgetLineCode}` : ""}</span><b>{formatEuro(line.quantity * line.unitPrice)}</b></div>)}
            <form className="inline-form" onSubmit={(event) => {
              event.preventDefault();
              const form = event.currentTarget;
              const data = new FormData(form);
              void save.run(async () => {
                await request("POST", `/projects/${projectId}/materials`, { materialId: Number(data.get("materialId")), quantity: Number(data.get("quantity") || 1), budgetLineId: readBudgetLine(data), locationId: data.get("locationId") ? Number(data.get("locationId")) : null }, {}, "Materiaali");
                form.reset();
              });
            }}>
              <label>{t("sheet.product")}<select name="materialId">{(catalog.data ?? []).map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}</select></label>
              <label>{t("sheet.quantity")}<input name="quantity" type="number" min="0.1" step="0.1" defaultValue="1" /></label>
              <StockLocationSelect />
              {otherLines.length > 0 && <label>{t("sheet.budgetLine")}<BudgetLineSelect lines={otherLines} defaultValue={otherLines[0].id} /></label>}
              <button className="tap" type="submit">{t("sheet.addToJob")}</button>
            </form>
          </section>
          <section className="panel">
            <h2>{t("sheet.extraWorks")}</h2>
            <p className="subheading">{t("sheet.extraIntro")}</p>
            {(extraWorks.data ?? []).map((work) => (
              <div className="kv" key={work.id}><span>{work.title}{work.description ? ` · ${work.description}` : ""}</span><b>{work.status === "APPROVED" ? t("sheet.extraApproved") : work.status === "REJECTED" ? t("sheet.extraRejected") : t("sheet.extraWaiting")}</b></div>
            ))}
            <form className="inline-form" onSubmit={(event) => {
              event.preventDefault();
              const form = event.currentTarget;
              const data = new FormData(form);
              void save.run(async () => {
                await request("POST", `/projects/${projectId}/extra-works`, { title: data.get("title"), description: data.get("description") }, {}, "Lisätyö");
                form.reset();
                await extraWorks.reload();
              });
            }}>
              <label>{t("sheet.whatDone")}<input name="title" required placeholder="esim. Lattiakaivon vaihto" /></label>
              <label>{t("sheet.details")}<input name="description" placeholder={t("sheet.detailsHint")} /></label>
              <button className="tap" type="submit">{t("sheet.recordExtra")}</button>
            </form>
          </section>
          <section className="panel">
            <h2>{t("sheet.notes")}</h2>
            <textarea value={notes} onChange={(event) => setNotes(event.target.value)} onBlur={() => { if (notes !== (project.fieldNotes ?? "")) void patch({ fieldNotes: notes }); }} rows={4} placeholder={t("sheet.notesHint")} />
          </section>
          <section className="panel">
            <h2>{t("sheet.photos")}</h2>
            <div className="photo-actions">
              <label className="tap"><Camera size={18} aria-hidden="true" /> {t("photo.BEFORE")}<input type="file" accept="image/*" capture="environment" onChange={(event) => { const file = event.target.files?.[0]; if (file) void addPhoto(file, "BEFORE"); event.target.value = ""; }} /></label>
              <label className="tap"><Camera size={18} aria-hidden="true" /> {t("photo.AFTER")}<input type="file" accept="image/*" capture="environment" onChange={(event) => { const file = event.target.files?.[0]; if (file) void addPhoto(file, "AFTER"); event.target.value = ""; }} /></label>
            </div>
            <div className="photo-grid">
              {(project.photos ?? []).map((photo) => (
                <figure key={photo.id}>
                  {/* eslint-disable-next-line @next/next/no-img-element */}
                  <img src={photo.dataUrl} alt={t(`photo.${photo.kind}` as MessageKey)} />
                  <figcaption>{t(`photo.${photo.kind}` as MessageKey)}</figcaption>
                </figure>
              ))}
            </div>
          </section>
          <section className="panel">
            <h2>{t("sheet.checklist")}</h2>
            {checklist.map((item) => (
              <label className="check-row" key={item.id}><input type="checkbox" checked={item.done} onChange={() => toggleCheck(item)} />{item.label}</label>
            ))}
          </section>
          <section className="panel" id="kuittaus">
            <h2>{t("sheet.signature")}</h2>
            {project.signatureData ? (
              <figure className="sig-done">
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img src={project.signatureData} alt={t("sheet.signatureCanvas")} />
                <figcaption>{project.signatureName} · {project.signedAt?.slice(0, 16).replace("T", " ")}</figcaption>
              </figure>
            ) : (
              <>
                <canvas
                  ref={canvasRef}
                  className="sig-canvas"
                  width={600}
                  height={180}
                  aria-label={t("sheet.signatureCanvas")}
                  onPointerDown={(event) => {
                    const ctx = canvasRef.current?.getContext("2d");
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
                  }}
                  onPointerMove={(event) => {
                    if (!drawing.current) return;
                    const ctx = canvasRef.current?.getContext("2d");
                    if (!ctx) return;
                    const spot = point(event);
                    ctx.lineTo(spot.x, spot.y);
                    ctx.stroke();
                  }}
                  onPointerUp={() => { drawing.current = false; }}
                />
                <button className="ghost-button" type="button" onClick={() => {
                  const canvas = canvasRef.current;
                  const ctx = canvas?.getContext("2d");
                  if (!canvas || !ctx) return;
                  ctx.clearRect(0, 0, canvas.width, canvas.height);
                  setInk(false);
                }}>{t("sheet.clear")}</button>
                <label>{t("sheet.printedName")}<input value={signatureName} onChange={(event) => setSignatureName(event.target.value)} placeholder={t("sheet.customerName")} /></label>
              </>
            )}
          </section>
          {save.error && <p className="form-error">{save.error}</p>}
          {invoiceNote && <p className="subheading">{invoiceNote}</p>}
          <div className="sheet-dock">
            {project.visitStatus !== "DONE" && <button className="tap primary" type="button" disabled={save.saving || !ink || !signatureName.trim()} onClick={signOff}>{t("sheet.signOff")}</button>}
            {isAdmin && <button className="tap" type="button" disabled={save.saving || ((timesheets.data ?? []).length === 0 && (materials.data ?? []).length === 0)} onClick={() => void save.run(async () => { await request("POST", `/projects/${projectId}/invoices`); setInvoiceNote("Lasku luotu tunneista ja materiaaleista."); })}>{t("sheet.createInvoice")}</button>}
          </div>
        </article>
      )}
    </div>
  );
}

function clock(value: string | null | undefined) {
  if (!value) return "–";
  return value.split("T")[1]?.slice(0, 5) ?? "–";
}

function mapsHref(address: string) {
  return `https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(address)}`;
}

function readTimer(): RunningTimer | null {
  if (typeof window === "undefined") return null;
  try {
    const parsed = JSON.parse(sessionStorage.getItem(TIMER_KEY) || "null") as RunningTimer | null;
    return parsed?.projectId ? parsed : null;
  } catch {
    return null;
  }
}

function formatElapsed(ms: number) {
  const total = Math.max(0, Math.floor(ms / 1000));
  const minutes = Math.floor(total / 60);
  const seconds = total % 60;
  return `${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}`;
}

async function compressImage(file: File): Promise<string> {
  const bitmap = await createImageBitmap(file);
  const max = 960;
  const scale = Math.min(1, max / Math.max(bitmap.width, bitmap.height));
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(bitmap.width * scale));
  canvas.height = Math.max(1, Math.round(bitmap.height * scale));
  const ctx = canvas.getContext("2d");
  if (!ctx) return fileToDataUrl(file);
  ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  return canvas.toDataURL("image/jpeg", 0.7);
}

function fileToDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result));
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(file);
  });
}

/** "Tulossa": a text message to the customer with the estimated arrival time. */
function OnTheWay({ projectId }: { projectId: number }) {
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState("");
  async function send(minutes: number) {
    setBusy(true);
    setNote("");
    try {
      await request("POST", `/projects/${projectId}/sms/arrival`, { minutes });
      setNote(`Viesti lähetetty: saavut noin ${minutes} minuutissa.`);
      setOpen(false);
    } catch (e) {
      setNote(e instanceof Error ? e.message : "Viestiä ei voitu lähettää");
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="on-the-way">
      {!open && <button className="tap" type="button" onClick={() => setOpen(true)}><MessageSquare size={18} aria-hidden="true" /> Ilmoita tulosta</button>}
      {open && (
        <div className="eta-choices" role="group" aria-label="Arvioitu saapumisaika">
          {[10, 20, 30, 45].map((m) => <button key={m} className="tap" type="button" disabled={busy} onClick={() => void send(m)}>{m} min</button>)}
        </div>
      )}
      {note && <p className="hint" role="status">{note}</p>}
    </div>
  );
}
