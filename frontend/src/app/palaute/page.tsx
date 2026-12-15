"use client";

import { Suspense, useEffect, useState } from "react";
import { Star } from "lucide-react";
import { publicRequest } from "@/lib/api";

type SurveyPage = { company: string; jobName: string; answered: boolean };

/** The customer's feedback page after a job: stars, would they recommend, a comment. */
function SurveyForm() {
  const [token, setToken] = useState("");
  const [page, setPage] = useState<SurveyPage | null>(null);
  const [score, setScore] = useState(0);
  const [recommend, setRecommend] = useState<number | null>(null);
  const [comment, setComment] = useState("");
  const [error, setError] = useState("");
  const [sent, setSent] = useState("");
  const [reviewUrl, setReviewUrl] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    const value = new URLSearchParams(window.location.search).get("t") || "";
    setToken(value);
    if (!value) { setError("Linkistä puuttuu tunniste."); return; }
    publicRequest<SurveyPage>("GET", `/portal/surveys/${encodeURIComponent(value)}`)
      .then(setPage)
      .catch((reason: unknown) => setError(reason instanceof Error ? reason.message : "Linkki ei ole voimassa"));
  }, []);

  if (!page && !error) return <main className="portal"><p>Ladataan…</p></main>;
  if (!page) return <main className="portal"><p className="form-error">{error}</p></main>;
  return (
    <main className="portal">
      <header className="portal-brand"><div><strong>{page.company}</strong></div></header>
      <section className="portal-card">
        <p className="eyebrow">Palaute · {page.jobName}</p>
        <h1>Miten onnistuimme?</h1>
        {page.answered || sent ? (
          <>
            <p className="portal-result" role="status">{sent || "Kiitos, vastauksesi on jo tallennettu."}</p>
            {reviewUrl && /^https:\/\//.test(reviewUrl) && (
              <a className="primary-button review-link" href={reviewUrl} target="_blank" rel="noopener noreferrer"><Star size={18} aria-hidden="true" /> Jätä arvio</a>
            )}
          </>
        ) : (
          <form className="portal-form" onSubmit={(event) => {
            event.preventDefault();
            if (!score) { setError("Valitse tähdet."); return; }
            setSaving(true);
            setError("");
            publicRequest<{ message: string; reviewUrl?: string }>("POST", `/portal/surveys/${encodeURIComponent(token)}`, { score, recommend, comment })
              .then((result) => { setSent(result.message); setReviewUrl(result.reviewUrl ?? null); })
              .catch((reason: unknown) => setError(reason instanceof Error ? reason.message : "Lähetys epäonnistui"))
              .finally(() => setSaving(false));
          }}>
            <fieldset className="star-pick">
              <legend>Kokonaisarvio</legend>
              {[1, 2, 3, 4, 5].map((n) => (
                <button key={n} type="button" aria-pressed={score === n} aria-label={`${n} tähteä`} className={n <= score ? "on" : ""} onClick={() => setScore(n)}>
                  <Star size={34} aria-hidden="true" />
                </button>
              ))}
            </fieldset>
            <fieldset className="scale-pick">
              <legend>Kuinka todennäköisesti suosittelisit meitä? (0 = en lainkaan, 10 = erittäin todennäköisesti)</legend>
              {Array.from({ length: 11 }, (_, n) => (
                <button key={n} type="button" aria-pressed={recommend === n} className={recommend === n ? "on" : ""} onClick={() => setRecommend(n)}>{n}</button>
              ))}
            </fieldset>
            <label>Terveiset tai parannusehdotus (valinnainen)<textarea rows={4} maxLength={2000} value={comment} onChange={(event) => setComment(event.target.value)} /></label>
            {error && <p className="form-error" role="alert">{error}</p>}
            <div className="portal-actions">
              <button className="primary-button" type="submit" disabled={saving}>{saving ? "Lähetetään…" : "Lähetä palaute"}</button>
            </div>
            <p className="credit-note">Vastauksesi näkyy vain yritykselle {page.company}.</p>
          </form>
        )}
      </section>
    </main>
  );
}

export default function Page() {
  return <Suspense><SurveyForm /></Suspense>;
}
