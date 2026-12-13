"use client";

import { Suspense, useEffect, useState } from "react";
import { publicRequest, publicUpload } from "@/lib/api";

type ComplaintPage = { company: string; jobName: string; siteAddress: string | null };

/** The customer's page for reporting a fault (reklamaatio) on a job, with photos. */
function ComplaintForm() {
  const [token, setToken] = useState("");
  const [page, setPage] = useState<ComplaintPage | null>(null);
  const [error, setError] = useState("");
  const [sent, setSent] = useState("");
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    const value = new URLSearchParams(window.location.search).get("t") || "";
    setToken(value);
    if (!value) {
      setError("Linkistä puuttuu tunniste.");
      return;
    }
    publicRequest<ComplaintPage>("GET", `/portal/complaints/${encodeURIComponent(value)}`)
      .then(setPage)
      .catch((reason: unknown) => setError(reason instanceof Error ? reason.message : "Linkki ei ole voimassa"));
  }, []);

  if (!page && !error) return <main className="portal"><p>Ladataan…</p></main>;
  if (!page) return <main className="portal"><p className="form-error">{error}</p></main>;
  return (
    <main className="portal">
      <header className="portal-brand"><div><strong>{page.company}</strong></div></header>
      <section className="portal-card">
        <p className="eyebrow">Reklamaatio · {page.jobName}</p>
        <h1>Ilmoita viasta</h1>
        {page.siteAddress && <p>{page.siteAddress}</p>}
        {sent ? (
          <p className="portal-result" role="status">{sent}</p>
        ) : (
          <form className="portal-form" onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            const photos = form.getAll("photos").filter((item) => item instanceof File && item.size > 0) as File[];
            if (photos.length > 5) { setError("Voit liittää enintään viisi kuvaa."); return; }
            const body = new FormData();
            for (const key of ["title", "description", "name", "contact"]) body.append(key, String(form.get(key) ?? ""));
            photos.forEach((photo) => body.append("photos", photo));
            setSaving(true);
            setError("");
            publicUpload<{ message: string }>(`/portal/complaints/${encodeURIComponent(token)}`, body)
              .then((result) => setSent(result.message))
              .catch((reason: unknown) => setError(reason instanceof Error ? reason.message : "Lähetys epäonnistui"))
              .finally(() => setSaving(false));
          }}>
            <label>Mikä on vialla?<input name="title" required maxLength={200} placeholder="esim. Hana vuotaa" /></label>
            <label>Kerro tarkemmin<textarea name="description" rows={4} maxLength={4000} placeholder="Missä, milloin huomasit, onko vika paheneva?" /></label>
            <label>Kuvat (enintään 5)<input name="photos" type="file" accept="image/*" multiple /></label>
            <label>Nimesi<input name="name" required maxLength={120} autoComplete="name" /></label>
            <label>Puhelin tai sähköposti<input name="contact" required maxLength={320} autoComplete="tel" /></label>
            {error && <p className="form-error" role="alert">{error}</p>}
            <div className="portal-actions">
              <button className="primary-button" type="submit" disabled={saving}>{saving ? "Lähetetään…" : "Lähetä reklamaatio"}</button>
            </div>
            <p className="credit-note">Tiedot menevät vain yritykselle {page.company}, joka ottaa sinuun yhteyttä.</p>
          </form>
        )}
      </section>
    </main>
  );
}

export default function Page() {
  return <Suspense><ComplaintForm /></Suspense>;
}
