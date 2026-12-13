"use client";

import { type ReactNode, useEffect, useRef, useState } from "react";
import { FileText, Mic, MicOff, Paperclip, Sparkles, X } from "lucide-react";
import { request, upload } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { Field, Modal } from "./ui";

/**
 * AI drafts in the app. Every feature works the same way: the person adds notes (typed or
 * dictated) and photos, the server asks the model, and the draft is shown with a clear
 * "luonnos" label. Nothing is saved until the person uses the draft and saves it themselves;
 * using or discarding a draft is reported back to the server's AI log.
 */

export type AiFeatureKey = "JOB_REPORT" | "FORM_FILL" | "CHECKLIST" | "WORK_DESCRIPTION" | "QUOTE_FROM_REQUEST" | "INVOICE_CHECK"
  | "JOB_INSIGHT" | "COMPLAINT_TRIAGE" | "SUPPLIER_INVOICE" | "IMPORT_MAPPING";

export type AiStatus = {
  available: boolean;
  reason: string | null;
  usedEur: number;
  limitEur: number;
  runsThisMonth: number;
  credits?: { included: number; used: number; packBalance: number; topupEnabled: boolean; topupCeilingEur: number | null; topupUsedEur: number; available: number };
  features: { key: AiFeatureKey; label: string; enabled: boolean }[];
};

export type AiDraft<T> = { runId: number; feature: string; draft: T; links: Record<string, unknown>; model: string; costEur: number };

/** Whether a feature can be offered to this user right now. */
export function useAi() {
  const status = useData<AiStatus>("/ai/status");
  const can = (feature: AiFeatureKey) => Boolean(status.data?.available && status.data.features.some((f) => f.key === feature && f.enabled));
  return { status: status.data, can, reload: status.reload };
}

export async function decideAi(runId: number, decision: "ACCEPTED" | "EDITED" | "REJECTED") {
  try {
    await request("POST", `/ai/runs/${runId}/decision`, { decision });
  } catch {
    // The decision is only for the log; a failure must not block the person's work.
  }
}

export function AiButton({ label, onClick, disabled }: { label: string; onClick: () => void; disabled?: boolean }) {
  return (
    <button type="button" className="ai-button" onClick={onClick} disabled={disabled}>
      <Sparkles size={15} aria-hidden="true" /> {label}
    </button>
  );
}

/** The banner on every draft. */
export function DraftNotice({ children }: { children?: ReactNode }) {
  return (
    <p className="ai-notice" role="note">
      <Sparkles size={14} aria-hidden="true" />
      <span><b>Tekoälyn luonnos.</b> Tarkista ja korjaa ennen tallennusta. {children}</span>
    </p>
  );
}

type SpeechRecognitionLike = {
  lang: string; continuous: boolean; interimResults: boolean;
  onresult: ((event: { resultIndex: number; results: ArrayLike<{ isFinal: boolean; 0: { transcript: string } }> }) => void) | null;
  onend: (() => void) | null; onerror: (() => void) | null; start: () => void; stop: () => void;
};

function speechRecognition(): (new () => SpeechRecognitionLike) | null {
  if (typeof window === "undefined") return null;
  const w = window as unknown as { SpeechRecognition?: new () => SpeechRecognitionLike; webkitSpeechRecognition?: new () => SpeechRecognitionLike };
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null;
}

/** Photos are shrunk to at most 1600 px JPEG before sending: faster on site and cheaper. PDFs go as they are. */
async function prepareFile(file: File): Promise<File> {
  if (!file.type.startsWith("image/") || file.type === "image/gif") return file;
  try {
    const bitmap = await createImageBitmap(file);
    const scale = Math.min(1, 1600 / Math.max(bitmap.width, bitmap.height));
    const canvas = document.createElement("canvas");
    canvas.width = Math.round(bitmap.width * scale);
    canvas.height = Math.round(bitmap.height * scale);
    canvas.getContext("2d")?.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
    const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, "image/jpeg", 0.85));
    return blob ? new File([blob], file.name.replace(/\.[^.]+$/, "") + ".jpg", { type: "image/jpeg" }) : file;
  } catch {
    return file;
  }
}

/**
 * Asks for input, runs the feature and shows the draft. {@code renderDraft} shows the draft and
 * the feature's own "use" buttons; call {@code finish} with ACCEPTED or EDITED when the draft is used.
 */
export function AiDialog<T>({ feature, title, intro, projectId, params, notesLabel = "Muistiinpanot", notesPlaceholder, files = "optional",
  acceptPdf = false, autoRun = false, renderDraft, onClose }: {
  feature: AiFeatureKey;
  title: string;
  intro: string;
  projectId?: number;
  params?: Record<string, unknown>;
  notesLabel?: string;
  notesPlaceholder?: string;
  files?: "none" | "optional" | "required";
  acceptPdf?: boolean;
  autoRun?: boolean;
  renderDraft: (draft: AiDraft<T>, finish: (decision: "ACCEPTED" | "EDITED") => void) => ReactNode;
  onClose: () => void;
}) {
  const [notes, setNotes] = useState("");
  const [attached, setAttached] = useState<File[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [draft, setDraft] = useState<AiDraft<T> | null>(null);
  const [listening, setListening] = useState(false);
  const recognition = useRef<SpeechRecognitionLike | null>(null);
  const started = useRef(false);
  const Speech = speechRecognition();

  async function run() {
    if (files === "required" && attached.length === 0) { setError("Liitä tiedosto."); return; }
    recognition.current?.stop();
    setBusy(true);
    setError("");
    try {
      const form = new FormData();
      if (projectId != null) form.append("projectId", String(projectId));
      if (notes.trim()) form.append("notes", notes.trim());
      if (params) form.append("params", JSON.stringify(params));
      for (const file of attached) form.append("files", await prepareFile(file));
      setDraft(await upload<AiDraft<T>>(`/ai/${feature.toLowerCase().replace(/_/g, "-")}`, form));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Luonnosta ei saatu tehtyä.");
    } finally {
      setBusy(false);
    }
  }

  useEffect(() => {
    if (autoRun && !started.current) { started.current = true; void run(); }
    return () => recognition.current?.stop();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  function toggleDictation() {
    if (!Speech) return;
    if (listening) { recognition.current?.stop(); return; }
    const r = new Speech();
    r.lang = "fi-FI";
    r.continuous = true;
    r.interimResults = false;
    r.onresult = (event) => {
      let text = "";
      for (let i = event.resultIndex; i < event.results.length; i++) if (event.results[i].isFinal) text += event.results[i][0].transcript;
      if (text) setNotes((current) => (current ? `${current} ${text}` : text).trim());
    };
    r.onend = () => setListening(false);
    r.onerror = () => setListening(false);
    recognition.current = r;
    r.start();
    setListening(true);
  }

  function close() {
    if (draft) void decideAi(draft.runId, "REJECTED");
    onClose();
  }

  function finish(decision: "ACCEPTED" | "EDITED") {
    if (draft) void decideAi(draft.runId, decision);
    onClose();
  }

  return (
    <Modal title={title} kicker="Tekoälyavustaja" onClose={close}>
      {!draft && (
        <div className="ai-form">
          <p className="hint">{intro}</p>
          {!autoRun && (
            <>
              <Field label={notesLabel}>
                <textarea rows={5} maxLength={20000} value={notes} placeholder={notesPlaceholder} onChange={(event) => setNotes(event.target.value)} />
              </Field>
              <div className="ai-inputs">
                {Speech && (
                  <button type="button" className={listening ? "ghost-button listening" : "ghost-button"} aria-pressed={listening} onClick={toggleDictation}>
                    {listening ? <MicOff size={16} aria-hidden="true" /> : <Mic size={16} aria-hidden="true" />} {listening ? "Lopeta sanelu" : "Sanele"}
                  </button>
                )}
                {files !== "none" && (
                  <label className="ghost-button file-pick">
                    <Paperclip size={16} aria-hidden="true" /> {acceptPdf ? "Liitä PDF tai kuva" : "Liitä kuvia"}
                    <input type="file" multiple accept={acceptPdf ? "image/*,application/pdf" : "image/*"} className="sr-only"
                      onChange={(event) => {
                        const picked = Array.from(event.target.files ?? []);
                        event.target.value = "";
                        setAttached((current) => [...current, ...picked].slice(0, 6));
                      }} />
                  </label>
                )}
              </div>
              {attached.length > 0 && (
                <ul className="ai-files">
                  {attached.map((file, index) => (
                    <li key={`${file.name}-${index}`}>
                      <FileText size={14} aria-hidden="true" /> {file.name}
                      <button type="button" className="icon-button small" aria-label={`Poista ${file.name}`}
                        onClick={() => setAttached((current) => current.filter((_, i) => i !== index))}><X size={13} aria-hidden="true" /></button>
                    </li>
                  ))}
                </ul>
              )}
            </>
          )}
          {busy && <p className="ai-working" role="status"><Sparkles size={15} aria-hidden="true" /> Tekoäly kirjoittaa luonnosta… tämä kestää yleensä 10–60 sekuntia.</p>}
          {error && <p className="form-error" role="alert">{error}</p>}
          <div className="modal-actions">
            <button type="button" className="ghost-button" onClick={close}>Peruuta</button>
            {(!autoRun || error) && (
              <button type="button" className="primary-button" disabled={busy} onClick={() => void run()}>
                <Sparkles size={15} aria-hidden="true" /> {busy ? "Odota…" : error && autoRun ? "Yritä uudelleen" : "Tee luonnos"}
              </button>
            )}
          </div>
        </div>
      )}
      {draft && (
        <div className="ai-draft">
          <DraftNotice />
          {renderDraft(draft, finish)}
        </div>
      )}
    </Modal>
  );
}

/** A list of short texts, or nothing. */
export function AiList({ title, items }: { title: string; items: string[] | undefined }) {
  if (!items || items.length === 0) return null;
  return (
    <div className="ai-section">
      <h3>{title}</h3>
      <ul>{items.map((item, index) => <li key={index}>{item}</li>)}</ul>
    </div>
  );
}

export async function copyText(text: string) {
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch {
    return false;
  }
}
