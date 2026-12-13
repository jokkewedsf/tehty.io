"use client";

import { useState } from "react";
import { Star } from "lucide-react";
import { copyText } from "./ai";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";

type Survey = { id: number; sentTo: string | null; createdByName: string | null; createdAt: string; score: number | null; recommend: number | null;
  comment: string | null; answeredAt: string | null };

export function Stars({ value }: { value: number }) {
  return (
    <span className="stars" role="img" aria-label={`${value} / 5 tähteä`}>
      {[1, 2, 3, 4, 5].map((n) => <Star key={n} size={15} aria-hidden="true" className={n <= value ? "on" : ""} />)}
    </span>
  );
}

/** On a job: ask the customer for feedback (email or a link to copy) and see the answers. */
export function SurveyCard({ projectId, canSend }: { projectId: number; canSend: boolean }) {
  const surveys = useData<Survey[]>(`/projects/${projectId}/surveys`);
  const [link, setLink] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  async function create(send: boolean) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const created = await request<{ url: string; sentTo: string | null }>("POST", `/projects/${projectId}/surveys`, { send });
      setLink(created.url);
      if (created.sentTo) setNotice(`Kysely lähetetty osoitteeseen ${created.sentTo}.`);
      await surveys.reload();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Kyselyä ei voitu tehdä");
    } finally {
      setBusy(false);
    }
  }
  const answered = (surveys.data ?? []).filter((s) => s.answeredAt);
  const waiting = (surveys.data ?? []).filter((s) => !s.answeredAt).length;
  return (
    <section className="panel hub-card" aria-labelledby={`survey-${projectId}`}>
      <div className="hub-card-head"><h2 id={`survey-${projectId}`}>Asiakaspalaute</h2></div>
      {answered.map((s) => (
        <div key={s.id} className="survey-answer">
          <Stars value={s.score ?? 0} />
          {s.recommend != null && <small>Suosittelisi: {s.recommend}/10</small>}
          {s.comment && <p className="pre">“{s.comment}”</p>}
          <small>{new Date(s.answeredAt!).toLocaleDateString("fi-FI")}</small>
        </div>
      ))}
      {answered.length === 0 && <p className="hint">Kysy asiakkaalta, miten työ onnistui. Kysely vie asiakkaalta alle minuutin.{waiting > 0 ? ` Vastausta odottaa ${waiting} kyselyä.` : ""}</p>}
      {canSend && (
        <div className="hub-actions">
          <button type="button" className="primary-button" disabled={busy} onClick={() => void create(true)}>Lähetä kysely sähköpostilla</button>
          <button type="button" className="ghost-button" disabled={busy} onClick={() => void create(false)}>Tee kyselylinkki</button>
        </div>
      )}
      {link && (
        <div className="complaint-link">
          <label className="sr-only" htmlFor={`survey-link-${projectId}`}>Kyselylinkki</label>
          <input id={`survey-link-${projectId}`} readOnly value={link} onFocus={(event) => event.currentTarget.select()} />
          <button type="button" className="ghost-button" onClick={() => void copyText(link)}>Kopioi</button>
        </div>
      )}
      {notice && <p className="hint" role="status">{notice}</p>}
      {error && <p className="form-error" role="alert">{error}</p>}
    </section>
  );
}

type Summary = { sent: number; answered: number; averageScore: number | null; nps: number | null;
  latest: { projectId: number; jobCode: string | null; jobName: string | null; score: number; recommend: number | null; comment: string | null; answeredAt: string }[] };

/** Raportit: the company's customer satisfaction. */
export function SurveySummary({ onOpenJob }: { onOpenJob: (id: number) => void }) {
  const data = useData<Summary>("/surveys/summary");
  const s = data.data;
  if (!s || s.sent === 0) return null;
  return (
    <section className="panel" aria-labelledby="survey-summary">
      <div className="panel-heading"><div><p className="section-kicker">Asiakaspalaute</p><h2 id="survey-summary">Asiakastyytyväisyys</h2></div></div>
      <div className="summary-grid">
        <div className="summary-card"><span>Keskiarvo</span><strong>{s.averageScore != null ? `${String(s.averageScore).replace(".", ",")} / 5` : "–"}</strong><small>{s.answered} vastausta</small></div>
        <div className="summary-card"><span>Suositteluindeksi (NPS)</span><strong>{s.nps ?? "–"}</strong><small>−100…100</small></div>
        <div className="summary-card"><span>Vastausprosentti</span><strong>{Math.round((s.answered / s.sent) * 100)} %</strong><small>{s.sent} kyselyä</small></div>
      </div>
      <ul className="map-list">
        {s.latest.map((a, i) => (
          <li key={i}>
            <button type="button" className="link-button" onClick={() => onOpenJob(a.projectId)}>{a.jobCode} {a.jobName}</button>
            <span><Stars value={a.score} /> {a.comment ? `“${a.comment}”` : ""}</span>
          </li>
        ))}
      </ul>
    </section>
  );
}
